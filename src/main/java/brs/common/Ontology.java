package brs.common;

/** Vocabulary of the baggage-recovery-ontology (report Table 24) and platform conventions (Table 27). */
public final class Ontology {

    private Ontology() { }

    public static final String NAME = "baggage-recovery-ontology";
    public static final String LANGUAGE = "JSON";
    public static final String PLATFORM = "BaggageRecoveryPlatform";

    // FIPA interaction protocols
    public static final String FIPA_REQUEST = "fipa-request";
    public static final String FIPA_QUERY = "fipa-query";
    public static final String FIPA_SUBSCRIBE = "fipa-subscribe";

    // DF service types (report Table 4)
    public static final String SVC_PASSENGER = "passenger-assistance";
    public static final String SVC_COORDINATOR = "recovery-coordination";
    public static final String SVC_TRACKING = "baggage-tracking";
    public static final String SVC_ROUTING = "route-planning";

    // Agent local names
    public static final String COORDINATOR_AGENT = "coordinator-agent";
    public static final String TRACKING_AGENT = "tracking-agent";
    public static final String ROUTING_AGENT = "routing-agent";
    public static final String PASSENGER_AGENT = "passenger-agent";

    // Agent actions (REQUEST)
    public static final String RECOVER_BAGGAGE = "RecoverBaggage";
    public static final String FIND_ROUTES = "FindRoutes";
    public static final String EVALUATE_OPTIONS = "EvaluateOptions";
    public static final String ASSIGN_ROUTE = "AssignRoute";

    // Queries (QUERY-REF)
    public static final String BAGGAGE_STATUS_QUERY = "BaggageStatusQuery";
    public static final String CASE_STATUS_QUERY = "CaseStatusQuery";

    // Subscriptions (SUBSCRIBE / CANCEL)
    public static final String CASE_UPDATES_SUBSCRIPTION = "CaseUpdatesSubscription";
    public static final String BAGGAGE_EVENTS_SUBSCRIPTION = "BaggageEventsSubscription";
    public static final String ROUTE_MONITORING_SUBSCRIPTION = "RouteMonitoringSubscription";

    // Concepts / predicates (AGREE, INFORM)
    public static final String CASE_ACCEPTED = "CaseAccepted";
    public static final String SUBSCRIPTION_ACCEPTED = "SubscriptionAccepted";
    public static final String RECOVERY_PLAN = "RecoveryPlan";
    public static final String BAGGAGE_STATUS = "BaggageStatus";
    public static final String ROUTE_OPTIONS = "RouteOptions";
    public static final String PASSENGER_SELECTION = "PassengerSelection";
    public static final String ROUTE_ASSIGNED = "RouteAssigned";
    public static final String CASE_UPDATE = "CaseUpdate";
    public static final String BAGGAGE_EVENT = "BaggageEvent";
    public static final String ROUTE_INVALIDATED = "RouteInvalidated";
    public static final String CASE_STATUS_REPORT = "CaseStatusReport";
    public static final String SUBSCRIPTION_CLOSED = "SubscriptionClosed";

    // Errors (REFUSE, FAILURE, NOT-UNDERSTOOD)
    public static final String ERROR = "Error";
}
