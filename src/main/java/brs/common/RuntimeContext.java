package brs.common;

import brs.model.RecoveryPlan;
import brs.sim.Scenario;
import brs.sim.SimClock;
import brs.sim.SimulatedWorld;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Everything an agent receives from the launcher as its start-up argument: the simulated clock,
 * the simulated data sources, the message log and run settings. It also collects the outcome of
 * each passenger's recovery so that the launcher can check the scenario's expected result.
 */
public final class RuntimeContext {

    private final SimulatedWorld world;
    private final SimClock clock;
    private final MessageLog log;
    private final long timeoutMillis;
    private final Set<String> readyAgents = ConcurrentHashMap.newKeySet();
    private final Map<String, Outcome> outcomes = new ConcurrentHashMap<>();
    private volatile CountDownLatch passengersDone = new CountDownLatch(0);

    public RuntimeContext(SimulatedWorld world, SimClock clock, MessageLog log, long timeoutMillis) {
        this.world = world;
        this.clock = clock;
        this.log = log;
        this.timeoutMillis = timeoutMillis;
    }

    public SimulatedWorld world() { return world; }
    public SimClock clock() { return clock; }
    public MessageLog log() { return log; }

    /** Real-time reply timeout for every request (report Table 29: 4 s). */
    public long timeoutMillis() { return timeoutMillis; }

    // ------------------------------------------------------------ readiness

    public void agentReady(String localName) {
        readyAgents.add(localName);
    }

    public boolean allReady(List<String> names, long waitMillis) throws InterruptedException {
        long end = System.currentTimeMillis() + waitMillis;
        while (System.currentTimeMillis() < end) {
            if (readyAgents.containsAll(names)) return true;
            Thread.sleep(50);
        }
        return readyAgents.containsAll(names);
    }

    // ------------------------------------------------------------ outcomes

    public void expectPassengers(int n) {
        passengersDone = new CountDownLatch(n);
    }

    public Outcome outcome(Scenario s) {
        return outcomes.computeIfAbsent(s.id(), k -> new Outcome(s));
    }

    public List<Outcome> outcomes() {
        return new ArrayList<>(outcomes.values());
    }

    public void passengerFinished(Outcome o) {
        if (!o.finished) {
            o.finished = true;
            passengersDone.countDown();
        }
    }

    public boolean awaitPassengers(long millis) throws InterruptedException {
        return passengersDone.await(millis, TimeUnit.MILLISECONDS);
    }

    /** What one passenger experienced; filled in by the Passenger Agent. */
    public static final class Outcome {
        public final Scenario scenario;
        public volatile String caseId;
        public volatile String finalStatus;     // case status, or REFUSED / UNAVAILABLE
        public volatile String errorCode;
        public volatile LocalDateTime finishedAt;
        public final List<RecoveryPlan> plans = new CopyOnWriteArrayList<>();
        public final List<String> updates = new CopyOnWriteArrayList<>();
        volatile boolean finished;

        Outcome(Scenario scenario) {
            this.scenario = scenario;
        }

        public RecoveryPlan lastPlan() {
            return plans.isEmpty() ? null : plans.get(plans.size() - 1);
        }
    }
}
