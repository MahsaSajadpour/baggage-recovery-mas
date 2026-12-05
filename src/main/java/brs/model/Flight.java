package brs.model;

import brs.common.ContentException;
import brs.common.JsonObj;

import java.time.LocalDateTime;

/**
 * A scheduled flight of the simulated carrier XA (report Table 20), owned by the Routing Agent's
 * data source. A cancellation becomes visible only from {@code cancelledAt} on (Phase 1 assumption 7).
 */
public final class Flight {

    private final String flightNo;
    private final String origin;
    private final String destination;
    private final LocalDateTime departure;
    private final LocalDateTime arrival;
    private volatile LocalDateTime cancelledAt;
    private volatile String cancellationReason;

    public Flight(String flightNo, String origin, String destination, LocalDateTime departure, LocalDateTime arrival) {
        if (!arrival.isAfter(departure)) throw new ContentException("Flight " + flightNo + ": arrival must be after departure");
        this.flightNo = flightNo;
        this.origin = origin;
        this.destination = destination;
        this.departure = departure;
        this.arrival = arrival;
    }

    public static Flight fromJson(JsonObj j) {
        return new Flight(j.str("flightNo"), j.str("origin"), j.str("destination"), j.time("departure"), j.time("arrival"));
    }

    public void cancel(LocalDateTime knownAt, String reason) {
        this.cancelledAt = knownAt;
        this.cancellationReason = reason;
    }

    /** True if the cancellation is already known at the given simulated time. */
    public boolean isCancelledAt(LocalDateTime now) {
        LocalDateTime c = cancelledAt;
        return c != null && !now.isBefore(c);
    }

    public RouteLeg toLeg() {
        return new RouteLeg(flightNo, origin, destination, departure, arrival);
    }

    public String flightNo() { return flightNo; }
    public String origin() { return origin; }
    public String destination() { return destination; }
    public LocalDateTime departure() { return departure; }
    public LocalDateTime arrival() { return arrival; }
    public LocalDateTime cancelledAt() { return cancelledAt; }
    public String cancellationReason() { return cancellationReason; }

    @Override
    public String toString() {
        return flightNo + " " + origin + "->" + destination;
    }
}
