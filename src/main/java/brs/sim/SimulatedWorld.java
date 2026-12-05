package brs.sim;

import brs.agents.routing.FlightScheduleStore;
import brs.agents.tracking.BaggageRecordStore;
import brs.common.Json;
import brs.common.JsonObj;
import brs.common.Times;
import brs.model.BagStatusCode;
import brs.model.BaggageStatus;
import brs.model.Flight;
import brs.model.Passenger;
import brs.model.RouteLeg;
import brs.model.RouteOption;
import brs.model.ScanEvent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Simulated environment (report Sec. 4.6): flight schedule, baggage records and passenger
 * profiles loaded from JSON files. Each agent reaches only its own part through its
 * data-access interface: the tracking agent through {@link BaggageRecordStore}, the routing
 * agent through {@link FlightScheduleStore}, the passenger agent through {@link #passenger}.
 */
public final class SimulatedWorld implements BaggageRecordStore, FlightScheduleStore {

    private final Map<String, Flight> flights = new LinkedHashMap<>();
    private final Map<String, BaggageRecord> bags = new LinkedHashMap<>();
    private final Map<String, Passenger> passengers = new LinkedHashMap<>();
    private final BaggageHandlingSimulator simulator = new BaggageHandlingSimulator();

    public static SimulatedWorld load(Path dataDir) throws IOException {
        SimulatedWorld w = new SimulatedWorld();
        for (JsonObj f : readArray(dataDir.resolve("flight-schedule.json"), "flights")) {
            Flight flight = Flight.fromJson(f);
            w.flights.put(flight.flightNo(), flight);
        }
        for (JsonObj b : readArray(dataDir.resolve("baggage-records.json"), "bags")) {
            BaggageRecord r = BaggageRecord.fromJson(b);
            w.bags.put(r.bagTag, r);
        }
        for (JsonObj p : readArray(dataDir.resolve("passengers.json"), "passengers")) {
            Passenger passenger = Passenger.fromJson(p);
            w.passengers.put(passenger.passengerId(), passenger);
        }
        return w;
    }

    static List<JsonObj> readArray(Path file, String field) throws IOException {
        return JsonObj.parse(Files.readString(file, StandardCharsets.UTF_8)).objList(field);
    }

    /** A cancellation becomes visible to the agents at the simulated time {@code knownAt}. */
    public void scheduleCancellation(String flightNo, LocalDateTime knownAt, String reason) {
        Flight f = flights.get(flightNo);
        if (f == null) throw new IllegalArgumentException("Unknown flight " + flightNo + " in scenario");
        f.cancel(knownAt, reason);
    }

    public Optional<Passenger> passenger(String passengerId) {
        return Optional.ofNullable(passengers.get(passengerId));
    }

    public int flightCount() { return flights.size(); }

    public int bagCount() { return bags.size(); }

    public int passengerCount() { return passengers.size(); }

    // ------------------------------------------------------------ FlightScheduleStore

    @Override
    public List<Flight> allFlights() {
        return new ArrayList<>(flights.values());
    }

    @Override
    public Optional<Flight> flight(String flightNo) {
        return Optional.ofNullable(flights.get(flightNo));
    }

    // ------------------------------------------------------------ BaggageRecordStore

    @Override
    public synchronized Optional<BaggageStatus> findStatus(String bagTag) {
        BaggageRecord r = bags.get(bagTag);
        return r == null ? Optional.empty() : Optional.of(r.view());
    }

    @Override
    public synchronized List<ScanEvent> scanHistory(String bagTag) {
        BaggageRecord r = bags.get(bagTag);
        return r == null ? List.of() : List.copyOf(r.scanHistory);
    }

    @Override
    public synchronized BaggageStatus assignRoute(String bagTag, String caseId, RouteOption route, LocalDateTime now)
            throws InvalidRouteException {
        BaggageRecord r = bags.get(bagTag);
        if (r == null) throw new InvalidRouteException("No tracking record for bag tag " + bagTag);
        if (r.status == BagStatusCode.OUT_FOR_DELIVERY || r.status == BagStatusCode.DELIVERED) {
            throw new InvalidRouteException("Bag " + bagTag + " is already " + r.status);
        }
        if (route == null) {
            if (r.status != BagStatusCode.AT_DESTINATION) {
                throw new InvalidRouteException("Local delivery is only possible when the bag is AT_DESTINATION (bag is "
                        + r.status + " @" + r.station + ")");
            }
            r.caseId = caseId;
            r.assignedLegs = new ArrayList<>();
            r.nextLeg = 0;
            r.deliveryReadyAt = Times.max(now, r.availableAt);
            r.scan(now, BagStatusCode.AT_DESTINATION, null, "Local delivery assigned for " + caseId);
            return r.view();
        }
        String origin = r.view().routingOrigin();
        RouteLeg first = route.legs().get(0);
        if (!first.origin().equals(origin)) {
            throw new InvalidRouteException("Route starts at " + first.origin() + " but the bag's routing origin is " + origin);
        }
        if (first.departure().isBefore(r.availableAt)) {
            throw new InvalidRouteException("First leg " + first.flightNo() + " departs before the bag is available at "
                    + origin + " (" + Times.fmt(r.availableAt) + ")");
        }
        r.caseId = caseId;
        r.assignedLegs = new ArrayList<>(route.legs());
        r.nextLeg = 0;
        r.missedFlight = null;
        if (r.status != BagStatusCode.IN_FLIGHT) {
            r.status = BagStatusCode.RUSH_TAGGED;
            r.scan(now, BagStatusCode.RUSH_TAGGED, null,
                    "Rush tag " + String.join("+", route.flightNumbers()) + " for " + caseId);
        }
        return r.view();
    }

    @Override
    public synchronized List<BagScan> advance(LocalDateTime now) {
        List<BagScan> out = new ArrayList<>();
        for (BaggageRecord r : bags.values()) {
            for (ScanEvent e : simulator.advance(r, now, flights)) {
                out.add(new BagScan(r.bagTag, e, r.view()));
            }
        }
        return out;
    }

    /** For tests: JSON dump of a bag record. */
    public synchronized String debugBag(String tag) {
        BaggageRecord r = bags.get(tag);
        return r == null ? "null" : Json.write(r.view().toJson());
    }
}
