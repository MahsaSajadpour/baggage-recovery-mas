package brs.sim;

import brs.common.JsonObj;
import brs.model.BagStatusCode;
import brs.model.BaggageStatus;
import brs.model.RouteLeg;
import brs.model.ScanEvent;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Internal tracking record of one bag (report Table 18). Only the Baggage Tracking Agent's
 * data source holds it; other agents only receive the {@link BaggageStatus} view.
 */
public final class BaggageRecord {

    final String bagTag;
    final String passengerId;
    final String finalDestination;
    BagStatusCode status;
    String station;
    String flightNo;
    String nextStation;
    LocalDateTime availableAt;
    final List<ScanEvent> scanHistory = new ArrayList<>();

    // rush-tag information (record only, never shared)
    List<RouteLeg> assignedLegs = new ArrayList<>();
    int nextLeg;
    String caseId;
    LocalDateTime deliveryReadyAt;   // set when the bag is at the destination and a recovery is assigned
    LocalDateTime outForDeliveryAt;
    String missedFlight;             // a cancelled flight that was not boarded

    BaggageRecord(String bagTag, String passengerId, String finalDestination) {
        this.bagTag = bagTag;
        this.passengerId = passengerId;
        this.finalDestination = finalDestination;
    }

    static BaggageRecord fromJson(JsonObj j) {
        BaggageRecord r = new BaggageRecord(j.str("bagTag"), j.str("passengerId"), j.str("finalDestination"));
        r.status = BagStatusCode.valueOf(j.str("status"));
        r.station = j.str("station");
        r.flightNo = j.optStr("flightNo", null);
        r.nextStation = j.optStr("nextStation", null);
        r.availableAt = j.time("availableAt");
        for (JsonObj s : j.objList("scanHistory")) r.scanHistory.add(ScanEvent.fromJson(s));
        return r;
    }

    BaggageStatus view() {
        ScanEvent last = scanHistory.isEmpty() ? null : scanHistory.get(scanHistory.size() - 1);
        return new BaggageStatus(bagTag, passengerId, status, station, flightNo, nextStation, availableAt, last);
    }

    ScanEvent scan(LocalDateTime time, BagStatusCode event, String flight, String remark) {
        ScanEvent e = new ScanEvent(time, station, event, flight, remark);
        scanHistory.add(e);
        return e;
    }

    RouteLeg pendingLeg() {
        return nextLeg < assignedLegs.size() ? assignedLegs.get(nextLeg) : null;
    }
}
