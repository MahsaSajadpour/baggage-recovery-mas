package brs.model;

import brs.common.JsonObj;
import brs.common.Ontology;

import java.util.ArrayList;
import java.util.List;

/** Result of C6 EvaluateOptions: the chosen option and the complete ranking (report Table 28). */
public record PassengerSelection(String caseId, String selectedOptionId, List<Rank> ranking, String rationale) {

    public record Rank(String optionId, long score, boolean acceptable) {
        JsonObj toJson() {
            return new JsonObj().put("optionId", optionId).put("score", score).put("acceptable", acceptable);
        }
    }

    public JsonObj toJson() {
        List<JsonObj> r = new ArrayList<>();
        for (Rank k : ranking) r.add(k.toJson());
        return JsonObj.of(Ontology.PASSENGER_SELECTION)
                .put("caseId", caseId)
                .put("selectedOptionId", selectedOptionId)
                .put("rationale", rationale)
                .put("ranking", r);
    }

    public static PassengerSelection fromJson(JsonObj j) {
        List<Rank> ranking = new ArrayList<>();
        for (JsonObj k : j.objList("ranking")) {
            ranking.add(new Rank(k.str("optionId"), k.intVal("score"), k.optBool("acceptable", true)));
        }
        return new PassengerSelection(j.str("caseId"), j.str("selectedOptionId"), ranking, j.optStr("rationale", ""));
    }
}
