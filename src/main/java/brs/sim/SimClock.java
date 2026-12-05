package brs.sim;

import java.time.LocalDateTime;

/**
 * Accelerated simulated clock (report Sec. 4.6, design decision D11).
 * It stands still at the scenario start until {@link #start()} is called (after all agents
 * registered in the DF), then advances at {@code speed} simulated minutes per real second.
 */
public final class SimClock {

    private final LocalDateTime startTime;
    private final double speed; // simulated minutes per real second
    private volatile long startedAtMillis = -1;

    public SimClock(LocalDateTime startTime, double simMinutesPerRealSecond) {
        this.startTime = startTime;
        this.speed = simMinutesPerRealSecond;
    }

    public synchronized void start() {
        if (startedAtMillis < 0) startedAtMillis = System.currentTimeMillis();
    }

    public boolean isRunning() {
        return startedAtMillis >= 0;
    }

    public double speed() {
        return speed;
    }

    public LocalDateTime now() {
        if (startedAtMillis < 0) return startTime;
        long elapsedMs = System.currentTimeMillis() - startedAtMillis;
        long simSeconds = (long) (elapsedMs * speed * 60.0 / 1000.0);
        return startTime.plusSeconds(simSeconds);
    }

    /** Real milliseconds until the given simulated time (0 if it has passed). */
    public long realMillisUntil(LocalDateTime t) {
        long simSeconds = java.time.Duration.between(now(), t).getSeconds();
        if (simSeconds <= 0) return 0;
        return (long) (simSeconds * 1000.0 / (speed * 60.0));
    }
}
