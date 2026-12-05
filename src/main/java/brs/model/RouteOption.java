package brs.model;

import brs.common.ContentException;
import brs.common.JsonObj;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** A feasible recovery route: 1..3 consecutive legs (report Table 20). */
public record RouteOption(String optionId, List<RouteLeg> legs, List<String> tags) {

    public RouteOption {
        if (legs == null || legs.isEmpty()) throw new ContentException("A route needs at least one leg");
        for (int i = 1; i < legs.size(); i++) {
            if (!legs.get(i - 1).destination().equals(legs.get(i).origin())) {
                throw new ContentException("Route legs are not consecutive at " + legs.get(i).flightNo());
            }
        }
        legs = List.copyOf(legs);
        tags = tags == null ? new ArrayList<>() : new ArrayList<>(tags);
    }

    public String origin() { return legs.get(0).origin(); }

    public String destination() { return legs.get(legs.size() - 1).destination(); }

    public LocalDateTime departure() { return legs.get(0).departure(); }

    public LocalDateTime arrival() { return legs.get(legs.size() - 1).arrival(); }

    public int connections() { return legs.size() - 1; }

    public long travelMinutes() { return Duration.between(departure(), arrival()).toMinutes(); }

    public List<String> flightNumbers() {
        return legs.stream().map(RouteLeg::flightNo).collect(Collectors.toList());
    }

    public String describe() {
        return optionId + " " + String.join(" + ", flightNumbers()) + " (" + origin() + "->" + destination()
                + ", " + connections() + " conn., arr " + brs.common.Times.shortFmt(arrival()) + ")";
    }

    public JsonObj toJson() {
        List<JsonObj> legJson = new ArrayList<>();
        for (RouteLeg l : legs) legJson.add(l.toJson());
        return new JsonObj()
                .put("optionId", optionId)
                .put("origin", origin())
                .put("destination", destination())
                .put("departure", departure())
                .put("arrival", arrival())
                .put("connections", connections())
                .put("travelMinutes", travelMinutes())
                .put("tags", new ArrayList<>(tags))
                .put("legs", legJson);
    }

    public static RouteOption fromJson(JsonObj j) {
        List<RouteLeg> legs = new ArrayList<>();
        for (JsonObj l : j.objList("legs")) legs.add(RouteLeg.fromJson(l));
        return new RouteOption(j.str("optionId"), legs, j.strList("tags"));
    }
}
