package brs.agents.routing;

import brs.common.Acl;
import brs.common.BaseAgent;
import brs.common.JsonObj;
import brs.common.Ontology;
import brs.common.Times;
import brs.model.ErrorCode;
import brs.model.Flight;
import brs.model.RouteOption;
import jade.core.behaviours.TickerBehaviour;
import jade.lang.acl.ACLMessage;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Routing Agent, i.e. the Flight/Routing Agent (Route Planning Role; goals G2.1, G2.3).
 * <ul>
 *   <li>C5 FindRoutes (fipa-request responder): computes and compares feasible routes,</li>
 *   <li>C9 RouteMonitoring (fipa-subscribe responder): watches the flights of a plan and sends
 *       one RouteInvalidated when a flight is cancelled before its departure.</li>
 * </ul>
 */
public class RoutingAgent extends BaseAgent {

    private FlightScheduleStore store;
    private RouteFinder finder;
    private final List<Monitor> monitors = new ArrayList<>();
    private final Set<String> knownCancellations = new HashSet<>();

    /** One active route-monitoring subscription. */
    static final class Monitor {
        final ACLMessage subscribe;
        final String caseId;
        final int planVersion;
        final List<String> flights;
        boolean invalidated;

        Monitor(ACLMessage subscribe, String caseId, int planVersion, List<String> flights) {
            this.subscribe = subscribe;
            this.caseId = caseId;
            this.planVersion = planVersion;
            this.flights = flights;
        }
    }

    @Override
    protected String serviceType() {
        return Ontology.SVC_ROUTING;
    }

    @Override
    protected void onSetup() {
        store = ctx.world();
        finder = new RouteFinder(store);
        addBehaviour(new FlightStatusMonitor());
    }

    @Override
    protected void dispatch(ACLMessage msg, JsonObj c) {
        int p = msg.getPerformative();
        String type = c.type();
        if (p == ACLMessage.REQUEST && type.equals(Ontology.FIND_ROUTES)) {
            handleFindRoutes(msg, c);
        } else if (p == ACLMessage.SUBSCRIBE && type.equals(Ontology.ROUTE_MONITORING_SUBSCRIPTION)) {
            handleMonitor(msg, c);
        } else if (p == ACLMessage.CANCEL) {
            handleCancel(msg);
        } else {
            unsupported(msg, c);
        }
    }

    // ------------------------------------------------------------ C5 FindRoutes

    private void handleFindRoutes(ACLMessage msg, JsonObj c) {
        String caseId = c.str("caseId");
        String origin = c.str("origin");
        String destination = c.str("destination");
        LocalDateTime availableFrom = c.time("availableFrom");
        Set<String> excluded = new HashSet<>(c.strList("excludedFlights"));
        int maxConnections = c.optInt("maxConnections", 2);
        int maxOptions = c.optInt("maxOptions", 5);

        List<RouteOption> options = finder.find(origin, destination, availableFrom, clock.now(),
                excluded, maxConnections, maxOptions);
        if (options.isEmpty()) {
            String reason = "No route " + origin + "->" + destination + " departing between "
                    + Times.fmt(availableFrom.plusMinutes(RouteFinder.MIN_HANDLING_MINUTES)) + " and "
                    + Times.fmt(availableFrom.plusHours(RouteFinder.SEARCH_WINDOW_HOURS))
                    + (excluded.isEmpty() ? "" : " (excluded: " + String.join(", ", excluded) + ")");
            replyError(msg, ACLMessage.FAILURE, ErrorCode.NO_FEASIBLE_ROUTE, reason, caseId);
            return;
        }
        List<JsonObj> opts = new ArrayList<>();
        for (RouteOption o : options) opts.add(o.toJson());
        log.event(getLocalName(), "found " + options.size() + " route(s) " + origin + "->" + destination
                + "; best: " + options.get(0).describe());
        transmit(Acl.reply(msg, ACLMessage.INFORM, JsonObj.of(Ontology.ROUTE_OPTIONS)
                .put("caseId", caseId)
                .put("origin", origin)
                .put("destination", destination)
                .put("availableFrom", availableFrom)
                .put("options", opts)));
    }

    // ------------------------------------------------------------ C9 RouteMonitoring

    private void handleMonitor(ACLMessage msg, JsonObj c) {
        String caseId = c.str("caseId");
        int version = c.intVal("planVersion");
        List<String> flights = c.strList("flights");
        for (String f : flights) {
            if (store.flight(f).isEmpty()) {
                replyError(msg, ACLMessage.REFUSE, ErrorCode.INVALID_ROUTE, "Unknown flight " + f, caseId);
                return;
            }
        }
        transmit(Acl.reply(msg, ACLMessage.AGREE, JsonObj.of(Ontology.SUBSCRIPTION_ACCEPTED)
                .put("caseId", caseId).put("planVersion", version).put("flights", flights)));
        Monitor m = new Monitor(msg, caseId, version, flights);
        monitors.add(m);
        log.event(getLocalName(), "monitoring " + String.join(", ", flights) + " for " + caseId + " plan v" + version);
        check(m, clock.now()); // a flight may already be cancelled
    }

    private void handleCancel(ACLMessage msg) {
        boolean removed = false;
        for (Iterator<Monitor> it = monitors.iterator(); it.hasNext(); ) {
            Monitor m = it.next();
            if (m.subscribe.getConversationId().equals(msg.getConversationId())
                    && m.subscribe.getSender().equals(msg.getSender())) {
                it.remove();
                removed = true;
            }
        }
        transmit(Acl.reply(msg, ACLMessage.INFORM, JsonObj.of(Ontology.SUBSCRIPTION_CLOSED)
                .put("conversationId", msg.getConversationId()).put("removed", removed)));
    }

    /** UC-RT3: a monitored flight cancelled before its departure invalidates the route (once per plan). */
    private void check(Monitor m, LocalDateTime now) {
        if (m.invalidated) return;
        for (String no : m.flights) {
            Flight f = store.flight(no).orElse(null);
            if (f == null || !f.isCancelledAt(now) || !f.cancelledAt().isBefore(f.departure())) continue;
            m.invalidated = true;
            log.event(getLocalName(), "route of " + m.caseId + " plan v" + m.planVersion + " invalidated by " + no);
            transmit(Acl.notification(m.subscribe, JsonObj.of(Ontology.ROUTE_INVALIDATED)
                    .put("caseId", m.caseId)
                    .put("planVersion", m.planVersion)
                    .put("flightNo", f.flightNo())
                    .put("origin", f.origin())
                    .put("destination", f.destination())
                    .put("departure", f.departure())
                    .put("reason", f.cancellationReason())
                    .put("knownAt", f.cancelledAt())));
            return;
        }
    }

    /** Observes the (simulated) flight status feed. */
    private final class FlightStatusMonitor extends TickerBehaviour {
        FlightStatusMonitor() {
            super(RoutingAgent.this, 100);
        }

        @Override
        protected void onTick() {
            if (!clock.isRunning()) return;
            LocalDateTime now = clock.now();
            for (Flight f : store.allFlights()) {
                if (f.isCancelledAt(now) && knownCancellations.add(f.flightNo())) {
                    log.event(getLocalName(), "flight status feed: " + f.flightNo() + " " + f.origin() + "->"
                            + f.destination() + " CANCELLED (" + f.cancellationReason() + ")");
                }
            }
            for (Monitor m : new ArrayList<>(monitors)) check(m, now);
        }
    }
}
