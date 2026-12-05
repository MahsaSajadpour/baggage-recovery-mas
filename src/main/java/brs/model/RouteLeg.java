package brs.model;

import brs.common.JsonObj;

import java.time.LocalDateTime;

/** One flight segment of a recovery route (report Table 20). */
public record RouteLeg(String flightNo, String origin, String destination,
                       LocalDateTime departure, LocalDateTime arrival) {

    public JsonObj toJson() {
        return new JsonObj()
                .put("flightNo", flightNo)
                .put("origin", origin)
                .put("destination", destination)
                .put("departure", departure)
                .put("arrival", arrival);
    }

    public static RouteLeg fromJson(JsonObj j) {
        return new RouteLeg(j.str("flightNo"), j.str("origin"), j.str("destination"),
                j.time("departure"), j.time("arrival"));
    }

    @Override
    public String toString() {
        return flightNo + " " + origin + "->" + destination;
    }
}
