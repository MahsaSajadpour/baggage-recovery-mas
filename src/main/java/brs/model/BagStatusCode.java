package brs.model;

/** Status of a bag in the (simulated) baggage handling system (report Table 18). */
public enum BagStatusCode {
    LEFT_BEHIND,
    MISROUTED,
    ON_HAND,
    RUSH_TAGGED,
    IN_FLIGHT,
    AT_TRANSFER_STATION,
    AT_DESTINATION,
    OUT_FOR_DELIVERY,
    DELIVERED
}
