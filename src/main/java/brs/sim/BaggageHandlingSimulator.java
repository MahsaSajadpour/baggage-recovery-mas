package brs.sim;

import brs.model.BagStatusCode;
import brs.model.Flight;
import brs.model.RecoveryPlan;
import brs.model.RouteLeg;
import brs.model.ScanEvent;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Simulates the physical baggage handling system: the bag boards the legs it was rush-tagged
 * onto, arrives at transfer stations and at the destination, and is then handed to a courier
 * (90 min handling + 120 min courier, consistent with the plan's ETA). A cancelled flight is
 * never boarded. Scans carry the simulated time at which they happened.
 */
final class BaggageHandlingSimulator {

    List<ScanEvent> advance(BaggageRecord r, LocalDateTime now, Map<String, Flight> flights) {
        List<ScanEvent> out = new ArrayList<>();
        boolean progressed = true;
        while (progressed) {
            progressed = false;
            switch (r.status) {
                case IN_FLIGHT -> {
                    if (!now.isBefore(r.availableAt)) {
                        String flight = r.flightNo;
                        r.station = r.nextStation;
                        r.flightNo = null;
                        r.nextStation = null;
                        if (r.station.equals(r.finalDestination)) {
                            r.status = BagStatusCode.AT_DESTINATION;
                            out.add(r.scan(r.availableAt, BagStatusCode.AT_DESTINATION, flight,
                                    "Arrived at destination " + r.station + " on " + flight));
                            if (r.caseId != null) r.deliveryReadyAt = r.availableAt;
                        } else {
                            r.status = BagStatusCode.AT_TRANSFER_STATION;
                            out.add(r.scan(r.availableAt, BagStatusCode.AT_TRANSFER_STATION, flight,
                                    "Arrived at transfer station " + r.station + " on " + flight));
                        }
                        progressed = true;
                    }
                }
                case AT_DESTINATION -> {
                    if (r.deliveryReadyAt != null) {
                        LocalDateTime out4d = r.deliveryReadyAt.plusMinutes(RecoveryPlan.HANDLING_MINUTES);
                        if (!now.isBefore(out4d)) {
                            r.status = BagStatusCode.OUT_FOR_DELIVERY;
                            r.outForDeliveryAt = out4d;
                            r.availableAt = out4d;
                            out.add(r.scan(out4d, BagStatusCode.OUT_FOR_DELIVERY, null,
                                    "Handed to courier for delivery"));
                            progressed = true;
                        }
                    }
                }
                case OUT_FOR_DELIVERY -> {
                    LocalDateTime delivered = r.outForDeliveryAt.plusMinutes(RecoveryPlan.COURIER_MINUTES);
                    if (!now.isBefore(delivered)) {
                        r.status = BagStatusCode.DELIVERED;
                        r.availableAt = delivered;
                        out.add(r.scan(delivered, BagStatusCode.DELIVERED, null, "Delivered to passenger"));
                        progressed = true;
                    }
                }
                case DELIVERED -> { /* nothing left to do */ }
                default -> {   // on the ground: LEFT_BEHIND, MISROUTED, ON_HAND, RUSH_TAGGED, AT_TRANSFER_STATION
                    RouteLeg leg = r.pendingLeg();
                    if (leg != null && leg.origin().equals(r.station) && !now.isBefore(leg.departure())
                            && !leg.flightNo().equals(r.missedFlight)) {
                        Flight f = flights.get(leg.flightNo());
                        if (f != null && f.isCancelledAt(leg.departure())) {
                            r.missedFlight = leg.flightNo();   // never board a cancelled flight
                        } else {
                            r.status = BagStatusCode.IN_FLIGHT;
                            r.flightNo = leg.flightNo();
                            r.nextStation = leg.destination();
                            r.availableAt = leg.arrival();
                            r.nextLeg++;
                            out.add(r.scan(leg.departure(), BagStatusCode.IN_FLIGHT, leg.flightNo(),
                                    "Loaded on " + leg.flightNo() + " to " + leg.destination()));
                            progressed = true;
                        }
                    }
                }
            }
        }
        return out;
    }
}
