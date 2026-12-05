package brs.model;

import brs.common.ContentException;
import brs.common.JsonObj;
import brs.common.Ontology;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Content of REQUEST RecoverBaggage (C1). bagTag, passengerId, finalDestination, deliveryAddress
 * and reportedAt are mandatory (report Table 22).
 */
public record RecoveryRequest(String passengerId, String passengerName, String bagTag, String finalDestination,
                              List<String> itinerary, String bagDescription, String deliveryAddress,
                              LocalDateTime reportedAt) {

    public static final String[] REQUIRED = {"passengerId", "bagTag", "finalDestination", "deliveryAddress", "reportedAt"};

    public JsonObj toJson() {
        JsonObj j = JsonObj.of(Ontology.RECOVER_BAGGAGE)
                .put("passengerId", passengerId)
                .put("passengerName", passengerName);
        if (bagTag != null) j.put("bagTag", bagTag);
        return j.put("finalDestination", finalDestination)
                .put("itinerary", itinerary)
                .put("bagDescription", bagDescription)
                .put("deliveryAddress", deliveryAddress)
                .put("reportedAt", reportedAt);
    }

    /** Validates and reads the request; throws ContentException naming the first missing field. */
    public static RecoveryRequest fromJson(JsonObj j) {
        for (String f : REQUIRED) {
            if (!j.has(f) || (j.map().get(f) instanceof String s && s.isBlank())) {
                throw new ContentException("Missing required field '" + f + "'");
            }
        }
        String tag = j.str("bagTag");
        if (!tag.matches("[0-9A-Z]{2,3}[0-9]{6}")) throw new ContentException("Invalid bag tag '" + tag + "'");
        String dest = j.str("finalDestination");
        if (!dest.matches("[A-Z]{3}")) throw new ContentException("finalDestination must be an IATA code");
        return new RecoveryRequest(j.str("passengerId"), j.optStr("passengerName", ""), tag, dest,
                j.strList("itinerary"), j.optStr("bagDescription", ""), j.str("deliveryAddress"),
                j.time("reportedAt"));
    }
}
