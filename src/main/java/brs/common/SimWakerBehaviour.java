package brs.common;

import brs.sim.SimClock;
import jade.core.Agent;
import jade.core.behaviours.TickerBehaviour;

import java.time.LocalDateTime;

/**
 * A WakerBehaviour on simulated time: fires once when the simulated clock reaches {@code at}.
 * (JADE's WakerBehaviour counts real milliseconds; the scenario times are simulated, and the
 * clock does not run until all agents are registered, so we poll the clock every 50 ms.)
 */
public abstract class SimWakerBehaviour extends TickerBehaviour {

    private final SimClock clock;
    private final LocalDateTime at;

    protected SimWakerBehaviour(Agent agent, SimClock clock, LocalDateTime at) {
        super(agent, 50);
        this.clock = clock;
        this.at = at;
    }

    @Override
    protected void onTick() {
        if (clock.isRunning() && !clock.now().isBefore(at)) {
            stop();
            onWake();
        }
    }

    protected abstract void onWake();
}
