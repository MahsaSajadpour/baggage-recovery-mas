package brs.agents.coordinator;

import brs.common.JsonObj;
import brs.model.BaggageStatus;
import brs.model.CaseStatus;
import brs.model.ErrorCode;
import brs.model.RecoveryPlan;
import brs.model.RecoveryRequest;
import brs.model.RouteOption;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static brs.model.CaseStatus.*;

/**
 * A recovery case: local knowledge of the Recovery Coordinator Agent and the reasoning core of the
 * system. {@link #transition} enforces exactly the transitions of the case state machine
 * (report Figure 17) and rejects any other.
 */
public final class RecoveryCase {

    public static final int MAX_REPLANS = 3;

    private static final Map<CaseStatus, Set<CaseStatus>> ALLOWED = new EnumMap<>(CaseStatus.class);

    static {
        ALLOWED.put(RECEIVED, EnumSet.of(LOCATING_BAGGAGE));
        ALLOWED.put(LOCATING_BAGGAGE, EnumSet.of(PLANNING_ROUTE, ASSIGNING_ROUTE, FAILED));
        ALLOWED.put(REPLANNING, EnumSet.of(PLANNING_ROUTE, ASSIGNING_ROUTE, FAILED));
        ALLOWED.put(PLANNING_ROUTE, EnumSet.of(AWAITING_PASSENGER_EVALUATION));
        ALLOWED.put(AWAITING_PASSENGER_EVALUATION, EnumSet.of(ASSIGNING_ROUTE));
        ALLOWED.put(ASSIGNING_ROUTE, EnumSet.of(PLAN_CONFIRMED));
        ALLOWED.put(PLAN_CONFIRMED, EnumSet.of(IN_TRANSIT, REPLANNING, AT_DESTINATION, OUT_FOR_DELIVERY));
        ALLOWED.put(IN_TRANSIT, EnumSet.of(AT_DESTINATION, REPLANNING));
        ALLOWED.put(AT_DESTINATION, EnumSet.of(OUT_FOR_DELIVERY));
        ALLOWED.put(OUT_FOR_DELIVERY, EnumSet.of(DELIVERED));
        ALLOWED.put(DELIVERED, EnumSet.noneOf(CaseStatus.class));
        ALLOWED.put(FAILED, EnumSet.noneOf(CaseStatus.class));
        ALLOWED.put(ESCALATED, EnumSet.noneOf(CaseStatus.class));
        // ESCALATED is reachable from any non-terminal state
        for (CaseStatus s : CaseStatus.values()) {
            if (!s.isTerminal()) ALLOWED.get(s).add(ESCALATED);
        }
    }

    public record HistoryEntry(LocalDateTime time, CaseStatus status, String note) {
        JsonObj toJson() {
            return new JsonObj().put("time", time).put("status", status).put("note", note);
        }
    }

    private final String caseId;
    private final RecoveryRequest request;
    private CaseStatus status = RECEIVED;
    private BaggageStatus baggage;
    private List<RouteOption> options = new ArrayList<>();
    private RecoveryPlan plan;
    private final List<RecoveryPlan> planHistory = new ArrayList<>();
    private final Set<String> excludedFlights = new LinkedHashSet<>();
    private int replanCount;
    private ErrorCode errorCode;
    private final List<HistoryEntry> history = new ArrayList<>();

    public RecoveryCase(String caseId, RecoveryRequest request, LocalDateTime now) {
        this.caseId = caseId;
        this.request = request;
        history.add(new HistoryEntry(now, RECEIVED, "Recovery request for bag " + request.bagTag()));
    }

    public static boolean allowed(CaseStatus from, CaseStatus to) {
        return ALLOWED.get(from).contains(to);
    }

    /** Moves the case to {@code to}; throws IllegalStateException for a transition not in Figure 17. */
    public void transition(CaseStatus to, LocalDateTime now, String note) {
        if (!allowed(status, to)) {
            throw new IllegalStateException(caseId + ": illegal transition " + status + " -> " + to);
        }
        status = to;
        history.add(new HistoryEntry(now, to, note));
    }

    /** Adds a cancelled flight to the excluded set and returns the new number of re-plans. */
    public int registerDisruption(String flightNo) {
        excludedFlights.add(flightNo);
        return ++replanCount;
    }

    public void adoptPlan(RecoveryPlan p) {
        plan = p;
        planHistory.add(p);
    }

    public int nextPlanVersion() {
        return planHistory.size() + 1;
    }

    public JsonObj historyJson() {
        List<JsonObj> h = new ArrayList<>();
        for (HistoryEntry e : history) h.add(e.toJson());
        return new JsonObj().put("history", h);
    }

    public String caseId() { return caseId; }
    public RecoveryRequest request() { return request; }
    public CaseStatus status() { return status; }
    public BaggageStatus baggage() { return baggage; }
    public void baggage(BaggageStatus b) { baggage = b; }
    public List<RouteOption> options() { return options; }
    public void options(List<RouteOption> o) { options = o; }
    public RecoveryPlan plan() { return plan; }
    public List<RecoveryPlan> planHistory() { return Collections.unmodifiableList(planHistory); }
    public Set<String> excludedFlights() { return Collections.unmodifiableSet(excludedFlights); }
    public int replanCount() { return replanCount; }
    public ErrorCode errorCode() { return errorCode; }
    public void errorCode(ErrorCode e) { errorCode = e; }
    public List<HistoryEntry> history() { return Collections.unmodifiableList(history); }
}
