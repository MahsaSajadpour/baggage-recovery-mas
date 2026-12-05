package brs.model;

import brs.common.JsonObj;
import brs.common.Ontology;
import brs.common.Times;

import java.time.LocalDateTime;

/**
 * An immutable, versioned recovery plan (report Table 22). route == null means local delivery
 * (the bag is already at the destination). (caseId, version) is unique.
 */
public record RecoveryPlan(String caseId, int version, String bagTag, RouteOption route,
                           String deliveryMethod, String deliveryAddress, LocalDateTime estimatedDelivery,
                           SelectionBasis basis, String note, LocalDateTime createdAt) {

    /** Minutes of airport handling after the last arrival, then courier time (report UC-RC2 step 5). */
    public static final int HANDLING_MINUTES = 90;
    public static final int COURIER_MINUTES = 120;
    public static final String COURIER_TO_ADDRESS = "COURIER_TO_ADDRESS";

    public static LocalDateTime estimate(LocalDateTime readyAt) {
        return readyAt.plusMinutes(HANDLING_MINUTES + COURIER_MINUTES);
    }

    public String describe() {
        String r = route == null ? "local delivery from the destination airport"
                : String.join(" + ", route.flightNumbers()) + " " + route.origin() + "->" + route.destination();
        return "plan v" + version + ": " + r + ", ETA " + Times.shortFmt(estimatedDelivery) + " (" + basis + ")";
    }

    public JsonObj toJson() {
        return JsonObj.of(Ontology.RECOVERY_PLAN)
                .put("caseId", caseId)
                .put("version", version)
                .put("bagTag", bagTag)
                .put("route", route == null ? null : route.toJson())
                .put("deliveryMethod", deliveryMethod)
                .put("deliveryAddress", deliveryAddress)
                .put("estimatedDelivery", estimatedDelivery)
                .put("basis", basis)
                .put("note", note)
                .put("createdAt", createdAt);
    }

    public static RecoveryPlan fromJson(JsonObj j) {
        return new RecoveryPlan(j.str("caseId"), j.intVal("version"), j.str("bagTag"),
                j.has("route") ? RouteOption.fromJson(j.obj("route")) : null,
                j.optStr("deliveryMethod", COURIER_TO_ADDRESS), j.optStr("deliveryAddress", ""),
                j.time("estimatedDelivery"), SelectionBasis.valueOf(j.str("basis")),
                j.optStr("note", ""), j.optTime("createdAt"));
    }
}
