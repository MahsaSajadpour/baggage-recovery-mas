package brs;

import brs.agents.coordinator.RecoveryCoordinatorAgent;
import brs.agents.passenger.PassengerAgent;
import brs.agents.routing.RoutingAgent;
import brs.agents.tracking.BaggageTrackingAgent;
import brs.common.JsonObj;
import brs.common.MessageLog;
import brs.common.Ontology;
import brs.common.RuntimeContext;
import brs.common.RuntimeContext.Outcome;
import brs.common.Times;
import brs.model.RecoveryPlan;
import brs.sim.Scenario;
import brs.sim.SimClock;
import brs.sim.SimulatedWorld;
import jade.core.Profile;
import jade.core.ProfileImpl;
import jade.core.Runtime;
import jade.wrapper.AgentContainer;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Scanner;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Launcher (ScenarioRunner): starts one JADE main container "BaggageRecoveryPlatform", the three
 * service agents and one Passenger Agent per scenario, starts the simulated clock once every agent
 * is registered in the DF, waits until each passenger's case has ended and checks the scenario's
 * expected outcome.
 *
 * <pre>
 * java -cp lib/jade.jar:out brs.Main S1 [S2 ...] [--gui] [--verbose] [--speed 120] [--timeout 4000]
 * </pre>
 */
public final class Main {

    private Main() { }

    public static void main(String[] args) throws Exception {
        Options o = Options.parse(args);
        if (o.scenarios.isEmpty()) {
            Options.usage();
            System.exit(2);
        }
        if (!o.jadeLog) Logger.getLogger("").setLevel(Level.SEVERE);
        System.exit(run(o));
    }

    static int run(Options o) throws Exception {
        // ---- simulated environment
        SimulatedWorld world = SimulatedWorld.load(o.dataDir);
        List<Scenario> scenarios = new ArrayList<>();
        for (String id : o.scenarios) scenarios.add(Scenario.load(resolveScenario(o.scenarioDir, id)));
        LocalDateTime start = scenarios.stream().map(Scenario::start).min(Comparator.naturalOrder()).get();
        for (Scenario s : scenarios) {
            for (Scenario.Cancellation c : s.cancellations()) world.scheduleCancellation(c.flightNo(), c.knownAt(), c.reason());
        }
        SimClock clock = new SimClock(start, o.speed);
        String runName = String.join("+", o.scenarios.stream().map(Main::shortId).toList());
        MessageLog log = new MessageLog(clock, o.verbose, o.color, Path.of("logs", runName + "-transcript.log"));
        RuntimeContext ctx = new RuntimeContext(world, clock, log, o.timeoutMillis);

        log.banner("=== Multi-Agent Baggage Recovery System (JADE) ===");
        for (Scenario s : scenarios) log.banner(s.id() + " - " + s.title() + (s.description().isEmpty() ? "" : ": " + s.description()));
        log.banner(String.format("Data: %d flights, %d bags, %d passengers. Simulated start %s, speed %.0f sim-min per real second.",
                world.flightCount(), world.bagCount(), world.passengerCount(), Times.fmt(start), o.speed));

        // ---- JADE platform
        Runtime rt = Runtime.instance();
        rt.setCloseVM(false);
        Profile p = new ProfileImpl();
        p.setParameter(Profile.PLATFORM_ID, Ontology.PLATFORM);
        p.setParameter(Profile.MAIN_HOST, "localhost");
        p.setParameter(Profile.LOCAL_HOST, "localhost");
        p.setParameter(Profile.LOCAL_PORT, String.valueOf(o.port));
        p.setParameter(Profile.GUI, String.valueOf(o.gui));
        p.setParameter("nomtp", "true");
        AgentContainer main = rt.createMainContainer(p);
        if (main == null) {
            System.err.println("Could not start the JADE main container (is port " + o.port + " in use? try --port 1200)");
            return 3;
        }

        List<String> omitted = new ArrayList<>();
        scenarios.forEach(s -> omitted.addAll(s.omitAgents()));
        List<String> services = new ArrayList<>();
        startAgent(main, Ontology.TRACKING_AGENT, BaggageTrackingAgent.class, omitted, services, ctx);
        startAgent(main, Ontology.ROUTING_AGENT, RoutingAgent.class, omitted, services, ctx);
        startAgent(main, Ontology.COORDINATOR_AGENT, RecoveryCoordinatorAgent.class, omitted, services, ctx);
        for (String a : omitted) log.banner("Fault injection: " + a + " is not started.");
        if (!ctx.allReady(services, 15000)) {
            System.err.println("Agents did not register in time: " + services);
            return 3;
        }

        ctx.expectPassengers(scenarios.size());
        List<String> passengerNames = new ArrayList<>();
        for (int i = 0; i < scenarios.size(); i++) {
            Scenario s = scenarios.get(i);
            ctx.outcome(s);
            String name = scenarios.size() == 1 ? Ontology.PASSENGER_AGENT : Ontology.PASSENGER_AGENT + "-" + (i + 1);
            main.createNewAgent(name, PassengerAgent.class.getName(), new Object[]{ctx, s}).start();
            passengerNames.add(name);
        }
        ctx.allReady(passengerNames, 15000);

        if (o.gui) {
            System.out.println();
            System.out.println("Platform is ready. In the JADE RMA window: Tools > Start Sniffer, add the agents,");
            System.out.println("then press ENTER here to start the simulated clock.");
            new Scanner(System.in).nextLine();
        }
        log.banner("--- simulated clock started ---");
        clock.start();

        boolean done = ctx.awaitPassengers(o.maxWaitMillis);
        Thread.sleep(1200); // let the closing CANCEL / SubscriptionClosed messages through
        int failures = summary(ctx, scenarios, done, log);
        log.close();

        if (o.gui) {
            System.out.println("Press ENTER to shut the platform down.");
            new Scanner(System.in).nextLine();
        }
        try {
            main.kill();
        } catch (Exception ignored) {
            // already down
        }
        rt.shutDown();
        return failures == 0 ? 0 : 1;
    }

    private static void startAgent(AgentContainer main, String name, Class<?> cls, List<String> omitted,
                                   List<String> started, RuntimeContext ctx) throws Exception {
        if (omitted.contains(name)) return;
        main.createNewAgent(name, cls.getName(), new Object[]{ctx}).start();
        started.add(name);
    }

    // ------------------------------------------------------------ result check

    private static int summary(RuntimeContext ctx, List<Scenario> scenarios, boolean allDone, MessageLog log) {
        log.banner("");
        log.banner("=== Summary (" + ctx.log().messageCount() + " ACL messages) ===");
        int failures = 0;
        for (Scenario s : scenarios) {
            Outcome o = ctx.outcome(s);
            RecoveryPlan plan = o.lastPlan();
            List<String> problems = check(s.expected(), o);
            if (!allDone && o.finalStatus == null) problems.add("did not finish in time");
            if (!problems.isEmpty()) failures++;
            log.banner(String.format("%-3s %-34s case=%-9s final=%-11s plans=%d basis=%-21s %s",
                    s.id(), s.title(), o.caseId == null ? "-" : o.caseId, o.finalStatus, o.plans.size(),
                    plan == null ? "-" : plan.basis(), o.errorCode == null ? "" : "error=" + o.errorCode));
            if (plan != null) {
                log.banner("    last " + plan.describe() + (o.finishedAt == null ? "" : "; case ended " + Times.fmt(o.finishedAt)));
            }
            log.banner("    expected " + s.expected() + " -> " + (problems.isEmpty() ? "PASS" : "FAIL " + problems));
        }
        return failures;
    }

    static List<String> check(JsonObj exp, Outcome o) {
        List<String> p = new ArrayList<>();
        RecoveryPlan plan = o.lastPlan();
        if (exp.has("finalStatus") && !exp.str("finalStatus").equals(o.finalStatus)) {
            p.add("finalStatus " + o.finalStatus + " != " + exp.str("finalStatus"));
        }
        if (exp.has("errorCode") && !exp.str("errorCode").equals(o.errorCode)) {
            p.add("errorCode " + o.errorCode + " != " + exp.str("errorCode"));
        }
        if (exp.has("planVersions") && exp.intVal("planVersions") != o.plans.size()) {
            p.add("plans " + o.plans.size() + " != " + exp.intVal("planVersions"));
        }
        if (exp.has("basis") && (plan == null || !exp.str("basis").equals(plan.basis().name()))) {
            p.add("basis " + (plan == null ? null : plan.basis()) + " != " + exp.str("basis"));
        }
        if (exp.has("flights")) {
            List<String> got = plan == null || plan.route() == null ? List.of() : plan.route().flightNumbers();
            if (!got.equals(exp.strList("flights"))) p.add("flights " + got + " != " + exp.strList("flights"));
        }
        return p;
    }

    // ------------------------------------------------------------ arguments

    private static String shortId(String id) {
        String f = Path.of(id).getFileName().toString();
        int dash = f.indexOf('-');
        return (dash > 0 ? f.substring(0, dash) : f).replace(".json", "");
    }

    static Path resolveScenario(Path dir, String id) throws IOException {
        Path direct = Path.of(id);
        if (Files.isRegularFile(direct)) return direct;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, id + "-*.json")) {
            for (Path f : ds) return f;
        }
        Path exact = dir.resolve(id + ".json");
        if (Files.isRegularFile(exact)) return exact;
        throw new IOException("Scenario " + id + " not found in " + dir.toAbsolutePath());
    }

    static final class Options {
        final List<String> scenarios = new ArrayList<>();
        Path dataDir = Path.of("data");
        Path scenarioDir = Path.of("scenarios");
        double speed = 120;
        long timeoutMillis = 4000;
        long maxWaitMillis = 180_000;
        int port = 1099;
        boolean gui;
        boolean verbose;
        boolean color = System.console() != null;
        boolean jadeLog;

        static Options parse(String[] args) {
            Options o = new Options();
            for (int i = 0; i < args.length; i++) {
                String a = args[i];
                switch (a) {
                    case "--gui" -> o.gui = true;
                    case "--verbose", "-v" -> o.verbose = true;
                    case "--color" -> o.color = true;
                    case "--no-color" -> o.color = false;
                    case "--jade-log" -> o.jadeLog = true;
                    case "--speed" -> o.speed = Double.parseDouble(args[++i]);
                    case "--timeout" -> o.timeoutMillis = Long.parseLong(args[++i]);
                    case "--max-wait" -> o.maxWaitMillis = Long.parseLong(args[++i]) * 1000;
                    case "--port" -> o.port = Integer.parseInt(args[++i]);
                    case "--data" -> o.dataDir = Path.of(args[++i]);
                    case "--scenarios" -> o.scenarioDir = Path.of(args[++i]);
                    case "--help", "-h" -> { usage(); System.exit(0); }
                    default -> {
                        if (a.startsWith("--")) {
                            System.err.println("Unknown option " + a);
                            usage();
                            System.exit(2);
                        }
                        o.scenarios.add(a);
                    }
                }
            }
            return o;
        }

        static void usage() {
            System.out.println("""
                    Usage: run.sh <scenario> [<scenario> ...] [options]
                      scenarios: S1 .. S8 (files in scenarios/), several run together on one platform
                      --gui            start the JADE RMA (use its Sniffer) and wait for ENTER before starting
                      --verbose        print the JSON content of every message
                      --speed N        simulated minutes per real second (default 120)
                      --timeout MS     reply timeout of the coordinator in real ms (default 4000)
                      --port N         JADE main container port (default 1099)
                      --no-color       plain console output
                    """);
        }
    }
}
