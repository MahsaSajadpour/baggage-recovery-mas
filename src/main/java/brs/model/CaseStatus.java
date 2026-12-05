package brs.model;

/** The 13 states of a recovery case (report Figure 17). */
public enum CaseStatus {
    RECEIVED,
    LOCATING_BAGGAGE,
    PLANNING_ROUTE,
    AWAITING_PASSENGER_EVALUATION,
    ASSIGNING_ROUTE,
    PLAN_CONFIRMED,
    IN_TRANSIT,
    REPLANNING,
    AT_DESTINATION,
    OUT_FOR_DELIVERY,
    DELIVERED,
    FAILED,
    ESCALATED;

    public boolean isTerminal() {
        return this == DELIVERED || this == FAILED || this == ESCALATED;
    }
}
