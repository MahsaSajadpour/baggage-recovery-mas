package brs.sim;

import brs.common.JsonObj;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * A scenario script (scenarios/S*.json, report Table 25): which passenger reports which bag,
 * flight cancellations with the simulated time they become known, status-query times,
 * agents to omit (fault injection) and the expected outcome.
 */
public record Scenario(String id, String title, String description, LocalDateTime start, String passengerId,
                       JsonObj report, List<Cancellation> cancellations, List<LocalDateTime> statusQueries,
                       List<String> omitAgents, JsonObj expected) {

    public record Cancellation(String flightNo, LocalDateTime knownAt, String reason) { }

    public LocalDateTime reportedAt() {
        return report.time("reportedAt");
    }

    public static Scenario load(Path file) throws IOException {
        JsonObj j = JsonObj.parse(Files.readString(file, StandardCharsets.UTF_8));
        List<Cancellation> cancellations = new ArrayList<>();
        for (JsonObj c : j.objList("cancellations")) {
            cancellations.add(new Cancellation(c.str("flightNo"), c.time("knownAt"), c.optStr("reason", "Cancelled")));
        }
        List<LocalDateTime> queries = new ArrayList<>();
        for (String q : j.strList("statusQueries")) queries.add(brs.common.Times.parse(q, "statusQueries"));
        return new Scenario(j.str("id"), j.str("title"), j.optStr("description", ""), j.time("start"),
                j.str("passengerId"), j.obj("report"), cancellations, queries, j.strList("omitAgents"),
                j.has("expected") ? j.obj("expected") : new JsonObj());
    }
}
