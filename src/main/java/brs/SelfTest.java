package brs;

import brs.agents.coordinator.RecoveryCase;
import brs.agents.passenger.PreferenceEvaluator;
import brs.agents.routing.RouteFinder;
import brs.agents.tracking.BaggageRecordStore.BagScan;
import brs.agents.tracking.BaggageRecordStore.InvalidRouteException;
import brs.common.ContentException;
import brs.common.JsonObj;
import brs.common.Times;
import brs.model.BagStatusCode;
import brs.model.CaseStatus;
import brs.model.Passenger.RecoveryPreferences;
import brs.model.PassengerSelection;
import brs.model.Priority;
import brs.model.RecoveryRequest;
import brs.model.RouteOption;
import brs.sim.SimulatedWorld;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * Self-contained checks of the decision components (no JADE platform needed):
 * java -cp out brs.SelfTest
 */
public final class SelfTest {

    private static int passed;
    private static int failed;

    private SelfTest() { }

    public static void main(String[] args) throws Exception {
        SimulatedWorld world = SimulatedWorld.load(Path.of("data"));
        RouteFinder finder = new RouteFinder(world);
        LocalDateTime t1613 = t("2026-11-10T16:13");

        // --- RouteFinder: S1 options FRA -> YYC (report Sec. 5.7)
        List<RouteOption> opts = finder.find("FRA", "YYC", t1613, t1613, Set.of(), 2, 5);
        check("5 options FRA->YYC", opts.size() == 5);
        check("OPT-1 is XA850+XA1205", opts.get(0).flightNumbers().equals(List.of("XA850", "XA1205")));
        check("OPT-1 travel 775 min", opts.get(0).travelMinutes() == 775);
        check("OPT-1 tagged EARLIEST_ARRIVAL", opts.get(0).tags().contains("EARLIEST_ARRIVAL"));
        check("OPT-4 is non-stop XA846", opts.get(3).flightNumbers().equals(List.of("XA846")));
        check("OPT-4 tagged FEWEST_CONNECTIONS+SHORTEST_TRAVEL",
                opts.get(3).tags().containsAll(List.of("FEWEST_CONNECTIONS", "SHORTEST_TRAVEL")));
        check("sorted by arrival", isSorted(opts));

        // --- PreferenceEvaluator: scores of the report example (110, 1000, 1020, 1090, 1165)
        PreferenceEvaluator ev = new PreferenceEvaluator();
        PassengerSelection sel = ev.evaluate("CASE-0001", opts,
                new RecoveryPreferences(Priority.FEWEST_CONNECTIONS, -1)).orElseThrow();
        check("FEWEST_CONNECTIONS selects OPT-4", sel.selectedOptionId().equals("OPT-4"));
        check("ranking scores 110,1000,1020,1090,1165",
                sel.ranking().stream().map(PassengerSelection.Rank::score).toList().equals(List.of(110L, 1000L, 1020L, 1090L, 1165L)));
        check("FASTEST selects OPT-1", ev.evaluate("C", opts, new RecoveryPreferences(Priority.FASTEST, -1))
                .orElseThrow().selectedOptionId().equals("OPT-1"));
        check("BALANCED selects OPT-4 (110 < 180)", ev.evaluate("C", opts, new RecoveryPreferences(Priority.BALANCED, -1))
                .orElseThrow().selectedOptionId().equals("OPT-4"));
        List<RouteOption> lhr = finder.find("LHR", "YYC", t("2026-11-10T22:15"), t("2026-11-10T22:15"), Set.of(), 2, 5);
        check("LHR has only a 1-connection route", lhr.size() == 1 && lhr.get(0).connections() == 1);
        check("maxConnections 0 -> no acceptable option",
                ev.evaluate("C", lhr, new RecoveryPreferences(Priority.BALANCED, 0)).isEmpty());

        // --- RouteFinder: exclusions, cancellations, no route
        List<RouteOption> yvr = finder.find("YVR", "YYC", t("2026-11-11T03:30"), t("2026-11-10T23:01"), Set.of("XA1205"), 2, 5);
        check("re-plan from YVR excluding XA1205 -> XA1207, XA1209",
                yvr.stream().map(o -> o.flightNumbers().get(0)).toList().equals(List.of("XA1207", "XA1209")));
        world.scheduleCancellation("XA1205", t("2026-11-10T23:00"), "test");
        check("cancelled flight skipped once known", finder.find("YVR", "YYC", t("2026-11-11T03:30"),
                t("2026-11-10T23:00"), Set.of(), 2, 5).get(0).flightNumbers().equals(List.of("XA1207")));
        check("cancelled flight still offered before it is known", finder.find("YVR", "YYC", t("2026-11-11T03:30"),
                t("2026-11-10T22:59"), Set.of(), 2, 5).get(0).flightNumbers().equals(List.of("XA1205")));
        check("no route from KEF after 02:00", finder.find("KEF", "YYC", t("2026-11-11T02:05"),
                t("2026-11-11T02:05"), Set.of(), 2, 5).isEmpty());

        // --- Case state machine (Figure 17)
        RecoveryCase rc = new RecoveryCase("CASE-T", new RecoveryRequest("P", "N", "0XA100001", "YYC", List.of(),
                "", "addr", t1613), t1613);
        check("RECEIVED -> LOCATING_BAGGAGE allowed", tryMove(rc, CaseStatus.LOCATING_BAGGAGE));
        check("LOCATING_BAGGAGE -> DELIVERED rejected", !tryMove(rc, CaseStatus.DELIVERED));
        check("any non-terminal -> ESCALATED allowed", RecoveryCase.allowed(CaseStatus.IN_TRANSIT, CaseStatus.ESCALATED));
        check("terminal state has no exit", !RecoveryCase.allowed(CaseStatus.DELIVERED, CaseStatus.ESCALATED));
        check("IN_TRANSIT -> REPLANNING allowed", RecoveryCase.allowed(CaseStatus.IN_TRANSIT, CaseStatus.REPLANNING));
        check("re-plan counter", rc.registerDisruption("XA1") == 1 && rc.excludedFlights().contains("XA1"));

        // --- Request validation
        check("missing bagTag rejected", throwsContent(() -> RecoveryRequest.fromJson(JsonObj.parse(
                "{\"type\":\"RecoverBaggage\",\"passengerId\":\"P\",\"finalDestination\":\"YYC\",\"deliveryAddress\":\"a\",\"reportedAt\":\"2026-11-10T16:00\"}"))));
        check("malformed JSON rejected", throwsContent(() -> JsonObj.parse("{\"type\": ")));

        // --- Baggage handling simulation (rush tag, boarding, delivery)
        SimulatedWorld w2 = SimulatedWorld.load(Path.of("data"));
        try {
            w2.assignRoute("0XA100001", "CASE-T", new RouteOption("x", List.of(
                    w2.flight("XA850").orElseThrow().toLeg()), List.of()), t1613);
            check("assign route FRA ok", true);
        } catch (InvalidRouteException e) {
            check("assign route FRA ok: " + e.getMessage(), false);
        }
        try {
            w2.assignRoute("0XA100001", "CASE-T", new RouteOption("x", List.of(
                    w2.flight("XA1207").orElseThrow().toLeg()), List.of()), t1613);
            check("route not starting at the bag is rejected", false);
        } catch (InvalidRouteException e) {
            check("route not starting at the bag is rejected", true);
        }
        List<BagScan> scans = w2.advance(t("2026-11-10T18:00"));
        check("bag boards XA850 at 17:30", scans.stream().anyMatch(s -> s.bagTag().equals("0XA100001")
                && s.scan().event() == BagStatusCode.IN_FLIGHT && s.scan().time().equals(t("2026-11-10T17:30"))));
        check("in flight: routing origin is YVR", w2.findStatus("0XA100001").orElseThrow().routingOrigin().equals("YVR"));

        System.out.printf("%nSelfTest: %d passed, %d failed%n", passed, failed);
        System.exit(failed == 0 ? 0 : 1);
    }

    private static LocalDateTime t(String s) {
        return Times.parse(s, "test");
    }

    private static boolean isSorted(List<RouteOption> o) {
        for (int i = 1; i < o.size(); i++) if (o.get(i).arrival().isBefore(o.get(i - 1).arrival())) return false;
        return true;
    }

    private static boolean tryMove(RecoveryCase rc, CaseStatus to) {
        try {
            rc.transition(to, LocalDateTime.now(), "test");
            return true;
        } catch (IllegalStateException e) {
            return false;
        }
    }

    private static boolean throwsContent(Runnable r) {
        try {
            r.run();
            return false;
        } catch (ContentException e) {
            return true;
        }
    }

    private static void check(String name, boolean ok) {
        if (ok) passed++;
        else failed++;
        System.out.println((ok ? "  PASS  " : "  FAIL  ") + name);
    }
}
