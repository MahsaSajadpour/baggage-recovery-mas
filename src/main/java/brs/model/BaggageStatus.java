package brs.model;

import brs.common.ContentException;
import brs.common.JsonObj;

import java.time.LocalDateTime;

/**
 * View of a bag record shared by the Baggage Tracking Agent (report Table 18).
 * Other agents never see the internal BaggageRecord, only this view.
 */
public record BaggageStatus(String bagTag, String passengerId, BagStatusCode status, String station,
                            String flightNo, String nextStation, LocalDateTime availableAt, ScanEvent lastScan) {

    /** Where a recovery route must start: the next station while the bag is in the air, else its station. */
    public String routingOrigin() {
        return status == BagStatusCode.IN_FLIGHT && nextStation != null ? nextStation : station;
    }

    public boolean inFlight() {
        return status == BagStatusCode.IN_FLIGHT;
    }

    public String describe() {
        StringBuilder b = new StringBuilder(status.name()).append(" @").append(station);
        if (inFlight()) b.append(" on ").append(flightNo).append(" to ").append(nextStation);
        return b.toString();
    }

    public JsonObj toJson() {
        return new JsonObj()
                .put("type", "BaggageStatus")
                .put("bagTag", bagTag)
                .put("passengerId", passengerId)
                .put("status", status)
                .put("station", station)
                .put("flightNo", flightNo)
                .put("nextStation", nextStation)
                .put("availableAt", availableAt)
                .put("lastScan", lastScan == null ? null : lastScan.toJson());
    }

    public static BaggageStatus fromJson(JsonObj j) {
        try {
            return new BaggageStatus(j.str("bagTag"), j.optStr("passengerId", null),
                    BagStatusCode.valueOf(j.str("status")), j.str("station"),
                    j.optStr("flightNo", null), j.optStr("nextStation", null),
                    j.time("availableAt"), j.has("lastScan") ? ScanEvent.fromJson(j.obj("lastScan")) : null);
        } catch (IllegalArgumentException e) {
            throw new ContentException("Unknown baggage status: " + j.optStr("status", "?"));
        }
    }
}
