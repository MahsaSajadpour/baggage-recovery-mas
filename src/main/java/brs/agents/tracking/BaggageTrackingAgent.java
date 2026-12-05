package brs.agents.tracking;

import brs.agents.tracking.BaggageRecordStore.BagScan;
import brs.agents.tracking.BaggageRecordStore.InvalidRouteException;
import brs.common.Acl;
import brs.common.BaseAgent;
import brs.common.JsonObj;
import brs.common.Ontology;
import brs.model.BaggageStatus;
import brs.model.ErrorCode;
import brs.model.RouteOption;
import jade.core.behaviours.TickerBehaviour;
import jade.lang.acl.ACLMessage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Baggage Tracking Agent (Baggage Tracking Role; goals G1.1, G1.2).
 * <ul>
 *   <li>C4 LocateBaggage (fipa-query responder): current or last known location and status,</li>
 *   <li>C7 AssignRoute (fipa-request responder): rush-tags the bag onto the recovery route after
 *       checking that the route starts where the bag is or will be,</li>
 *   <li>C8 BaggageEvents (fipa-subscribe responder): reports every scan to the subscribers.</li>
 * </ul>
 */
public class BaggageTrackingAgent extends BaseAgent {

    private BaggageRecordStore store;
    /** bagTag -> subscriptions (the SUBSCRIBE message and its case id). */
    private final Map<String, List<Subscription>> subscriptions = new HashMap<>();

    private record Subscription(ACLMessage subscribe, String caseId) { }

    @Override
    protected String serviceType() {
        return Ontology.SVC_TRACKING;
    }

    @Override
    protected void onSetup() {
        store = ctx.world();
        addBehaviour(new ScanMonitor());
    }

    @Override
    protected void dispatch(ACLMessage msg, JsonObj c) {
        int p = msg.getPerformative();
        String type = c.type();
        if (p == ACLMessage.QUERY_REF && type.equals(Ontology.BAGGAGE_STATUS_QUERY)) {
            handleLocate(msg, c);
        } else if (p == ACLMessage.REQUEST && type.equals(Ontology.ASSIGN_ROUTE)) {
            handleAssign(msg, c);
        } else if (p == ACLMessage.SUBSCRIBE && type.equals(Ontology.BAGGAGE_EVENTS_SUBSCRIPTION)) {
            handleSubscribe(msg, c);
        } else if (p == ACLMessage.CANCEL) {
            handleCancel(msg);
        } else {
            unsupported(msg, c);
        }
    }

    // ------------------------------------------------------------ C4 LocateBaggage (UC-BT1)

    private void handleLocate(ACLMessage msg, JsonObj c) {
        String bagTag = c.str("bagTag");
        String caseId = c.optStr("caseId", null);
        Optional<BaggageStatus> status = store.findStatus(bagTag);
        if (status.isEmpty()) {
            replyError(msg, ACLMessage.FAILURE, ErrorCode.BAGGAGE_NOT_FOUND, "No tracking record for bag tag " + bagTag, caseId);
            return;
        }
        JsonObj content = status.get().toJson()
                .put("caseId", caseId)
                .put("scanCount", store.scanHistory(bagTag).size());
        transmit(Acl.reply(msg, ACLMessage.INFORM, content));
    }

    // ------------------------------------------------------------ C7 AssignRoute (UC-BT2)

    private void handleAssign(ACLMessage msg, JsonObj c) {
        String caseId = c.str("caseId");
        String bagTag = c.str("bagTag");
        int version = c.intVal("planVersion");
        RouteOption route = c.has("route") ? RouteOption.fromJson(c.obj("route")) : null;
        if (store.findStatus(bagTag).isEmpty()) {
            replyError(msg, ACLMessage.FAILURE, ErrorCode.BAGGAGE_NOT_FOUND, "No tracking record for bag tag " + bagTag, caseId);
            return;
        }
        try {
            BaggageStatus after = store.assignRoute(bagTag, caseId, route, clock.now());
            log.event(getLocalName(), "rush-tagged " + bagTag + " for " + caseId + " plan v" + version + ": "
                    + (route == null ? "local delivery" : String.join(" + ", route.flightNumbers())));
            transmit(Acl.reply(msg, ACLMessage.INFORM, JsonObj.of(Ontology.ROUTE_ASSIGNED)
                    .put("caseId", caseId)
                    .put("bagTag", bagTag)
                    .put("planVersion", version)
                    .put("baggage", after.toJson())));
        } catch (InvalidRouteException e) {
            replyError(msg, ACLMessage.FAILURE, ErrorCode.INVALID_ROUTE, e.getMessage(), caseId);
        }
    }

    // ------------------------------------------------------------ C8 BaggageEvents (UC-BT3)

    private void handleSubscribe(ACLMessage msg, JsonObj c) {
        String caseId = c.str("caseId");
        String bagTag = c.str("bagTag");
        if (store.findStatus(bagTag).isEmpty()) {
            replyError(msg, ACLMessage.REFUSE, ErrorCode.BAGGAGE_NOT_FOUND, "No tracking record for bag tag " + bagTag, caseId);
            return;
        }
        subscriptions.computeIfAbsent(bagTag, k -> new ArrayList<>()).add(new Subscription(msg, caseId));
        transmit(Acl.reply(msg, ACLMessage.AGREE, JsonObj.of(Ontology.SUBSCRIPTION_ACCEPTED)
                .put("caseId", caseId).put("bagTag", bagTag)));
    }

    private void handleCancel(ACLMessage msg) {
        boolean removed = false;
        for (List<Subscription> subs : subscriptions.values()) {
            for (Iterator<Subscription> it = subs.iterator(); it.hasNext(); ) {
                ACLMessage s = it.next().subscribe();
                if (s.getConversationId().equals(msg.getConversationId()) && s.getSender().equals(msg.getSender())) {
                    it.remove();
                    removed = true;
                }
            }
        }
        transmit(Acl.reply(msg, ACLMessage.INFORM, JsonObj.of(Ontology.SUBSCRIPTION_CLOSED)
                .put("conversationId", msg.getConversationId()).put("removed", removed)));
    }

    /** Advances the baggage handling simulation and pushes every new scan to the bag's subscribers. */
    private final class ScanMonitor extends TickerBehaviour {
        ScanMonitor() {
            super(BaggageTrackingAgent.this, 100);
        }

        @Override
        protected void onTick() {
            if (!clock.isRunning()) return;
            for (BagScan s : store.advance(clock.now())) {
                log.event(getLocalName(), "scan " + s.bagTag() + ": " + s.scan().event() + " @" + s.scan().station()
                        + " - " + s.scan().remark());
                for (Subscription sub : subscriptions.getOrDefault(s.bagTag(), List.of())) {
                    transmit(Acl.notification(sub.subscribe(), JsonObj.of(Ontology.BAGGAGE_EVENT)
                            .put("caseId", sub.caseId())
                            .put("bagTag", s.bagTag())
                            .put("scan", s.scan().toJson())
                            .put("baggage", s.status().toJson())));
                }
            }
        }
    }
}
