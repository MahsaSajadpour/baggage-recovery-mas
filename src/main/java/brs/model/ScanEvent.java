package brs.model;

import brs.common.JsonObj;

import java.time.LocalDateTime;

/** One scan in the baggage handling system (report Table 19). */
public record ScanEvent(LocalDateTime time, String station, BagStatusCode event, String flightNo, String remark) {

    public JsonObj toJson() {
        return new JsonObj()
                .put("time", time)
                .put("station", station)
                .put("event", event)
                .put("flightNo", flightNo)
                .put("remark", remark);
    }

    public static ScanEvent fromJson(JsonObj j) {
        return new ScanEvent(j.time("time"), j.str("station"), BagStatusCode.valueOf(j.str("event")),
                j.optStr("flightNo", null), j.optStr("remark", ""));
    }
}
