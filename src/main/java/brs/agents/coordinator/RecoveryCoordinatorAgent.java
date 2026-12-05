package brs.agents.coordinator;

import brs.common.Acl;
import brs.common.BaseAgent;
import brs.common.ContentException;
import brs.common.JsonObj;
import brs.common.Ontology;
import brs.common.Times;
import brs.model.BagStatusCode;
import brs.model.BaggageStatus;
import brs.model.CaseStatus;
import brs.model.ErrorCode;
import brs.model.PassengerSelection;
import brs.model.RecoveryPlan;
import brs.model.RecoveryRequest;
import brs.model.RouteOption;
import brs.model.ScanEvent;
import brs.model.SelectionBasis;
import jade.core.AID;
import jade.core.behaviours.TickerBehaviour;
import jade.lang.acl.ACLMessage;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static brs.model.CaseStatus.*;

/**
 * Recovery Coordinator Agent (Recovery Management Role; goals G0, G2.2, G2.3, G3.3).
 * The only agent that talks to all others (star acquaintance model). It never blocks waiting for a
 * reply: every outgoing request is registered in {@link #pending} under its :reply-with with a
 * deadline, the reply is matched by :in-reply-to, and {@link TimeoutWatcher} applies the exception
 * paths when a deadline passes.
 * <ul>
 *   <li>responder of C1 SubmitRecoveryRequest, C2 FollowCase, C3 RequestCaseStatus,</li>
 *   <li>initiator of C4 LocateBaggage, C5 FindRoutes, C6 EvaluateOptions, C7 AssignRoute,
 *       C8 BaggageEvents and C9 RouteMonitoring.</li>
 * </ul>
 */
public class RecoveryCoordinatorAgent extends BaseAgent {

    /** Kind of an outstanding request (class diagram, Figure 9). */
    enum Kind { LOCATE, FIND_ROUTES, EVALUATE, ASSIGN, SUB_EVENTS, SUB_MONITOR, STATUS_LOOKUP, CANCEL }

    /** An outstanding request: case, kind, real-time deadline and a related message (e.g. a status query). */
    record Pending(String caseId, Kind kind, long deadline, ACLMessage related) { }

    /** Private bookkeeping per case. */
    static final class CaseCtx {
        final RecoveryCase rc;
        final ACLMessage originalRequest;
        ACLMessage passengerSubscription;   // SUBSCRIBE received from the passenger agent (C2)
        ACLMessage baggageEventsSubscribe;  // SUBSCRIBE we sent to the tracking agent (C8)
        ACLMessage routeMonitorSubscribe;   // SUBSCRIBE we sent to the routing agent (C9)
        RecoveryPlan proposedPlan;
        boolean resultSent;                 // C1 answered with INFORM RecoveryPlan or FAILURE
        int locateCount, routesCount, evaluateCount;

        CaseCtx(RecoveryCase rc, ACLMessage originalRequest) {
            this.rc = rc;
            this.originalRequest = originalRequest;
        }
    }

    private final Map<String, CaseCtx> cases = new LinkedHashMap<>();
    private final Map<String, Pending> pending = new HashMap<>();
    /** :reply-with of our own SUBSCRIBE messages -> case id (matches notifications). */
    private final Map<String, String> subscriptions = new HashMap<>();
    private int caseCounter;

    @Override
    protected String serviceType() {
        return Ontology.SVC_COORDINATOR;
    }

    @Override
    protected void onSetup() {
        addBehaviour(new TimeoutWatcher());
    }

    // ================================================================ message interpreter

    @Override
    protected void dispatch(ACLMessage msg, JsonObj c) {
        int p = msg.getPerformative();
        String type = c.type();
        String inReplyTo = msg.getInReplyTo();
        if (p == ACLMessage.REQUEST && type.equals(Ontology.RECOVER_BAGGAGE)) {
            handleRecoveryRequest(msg, c);
        } else if (p == ACLMessage.SUBSCRIBE && type.equals(Ontology.CASE_UPDATES_SUBSCRIPTION)) {
            handlePassengerSubscribe(msg, c);
        } else if (p == ACLMessage.QUERY_REF && type.equals(Ontology.CASE_STATUS_QUERY)) {
            handleStatusQuery(msg, c);
        } else if (p == ACLMessage.CANCEL) {
            handlePassengerCancel(msg);
        } else if (inReplyTo != null && pending.containsKey(inReplyTo)) {
            handleReply(pending.remove(inReplyTo), msg, c);
        } else if (inReplyTo != null && subscriptions.containsKey(inReplyTo)) {
            handleNotification(subscriptions.get(inReplyTo), msg, c);
        } else if (inReplyTo != null) {
            log.event(getLocalName(), "late or unknown reply ignored: " + Acl.perf(msg) + " " + type);
        } else {
            unsupported(msg, c);
        }
    }

    // ================================================================ C1 responder (UC-RC1)

    private void handleRecoveryRequest(ACLMessage msg, JsonObj c) {
        RecoveryRequest req;
        try {
            req = RecoveryRequest.fromJson(c);
        } catch (ContentException e) {
            replyError(msg, ACLMessage.REFUSE, ErrorCode.INVALID_REQUEST, e.getMessage(), null);
            return;
        }
        for (CaseCtx other : cases.values()) {
            if (!other.rc.status().isTerminal() && other.rc.request().bagTag().equals(req.bagTag())) {
                replyError(msg, ACLMessage.REFUSE, ErrorCode.DUPLICATE_CASE,
                        "Bag " + req.bagTag() + " is already handled in " + other.rc.caseId(), other.rc.caseId());
                return;
            }
        }
        String caseId = String.format("CASE-%04d", ++caseCounter);
        CaseCtx cc = new CaseCtx(new RecoveryCase(caseId, req, clock.now()), msg);
        cases.put(caseId, cc);
        log.event(getLocalName(), caseId + " opened for bag " + req.bagTag() + " (" + req.passengerName() + ")");
        transmit(Acl.reply(msg, ACLMessage.AGREE, JsonObj.of(Ontology.CASE_ACCEPTED)
                .put("caseId", caseId).put("bagTag", req.bagTag()).put("status", RECEIVED)));
        moveTo(cc, LOCATING_BAGGAGE, "Locating the bag");
        locateBaggage(cc);
    }

    // ================================================================ C2 responder

    private void handlePassengerSubscribe(ACLMessage msg, JsonObj c) {
        CaseCtx cc = cases.get(c.str("caseId"));
        if (cc == null || !cc.originalRequest.getSender().equals(msg.getSender())) {
            replyError(msg, ACLMessage.REFUSE, ErrorCode.UNKNOWN_CASE, "Unknown case " + c.str("caseId"), c.str("caseId"));
            return;
        }
        cc.passengerSubscription = msg;
        transmit(Acl.reply(msg, ACLMessage.AGREE, JsonObj.of(Ontology.SUBSCRIPTION_ACCEPTED)
                .put("caseId", cc.rc.caseId())));
        notifyPassenger(cc, statusMessage(cc));   // the current status, immediately
    }

    private void handlePassengerCancel(ACLMessage msg) {
        boolean removed = false;
        for (CaseCtx cc : cases.values()) {
            if (cc.passengerSubscription != null
                    && cc.passengerSubscription.getConversationId().equals(msg.getConversationId())) {
                cc.passengerSubscription = null;
                removed = true;
            }
        }
        transmit(Acl.reply(msg, ACLMessage.INFORM, JsonObj.of(Ontology.SUBSCRIPTION_CLOSED)
                .put("conversationId", msg.getConversationId()).put("removed", removed)));
    }

    // ================================================================ C3 responder (UC-RC5)

    private void handleStatusQuery(ACLMessage msg, JsonObj c) {
        String caseId = c.str("caseId");
        CaseCtx cc = cases.get(caseId);
        if (cc == null) {
            replyError(msg, ACLMessage.FAILURE, ErrorCode.UNKNOWN_CASE, "Unknown case " + caseId, caseId);
            return;
        }
        if (!cc.originalRequest.getSender().equals(msg.getSender())) {
            replyError(msg, ACLMessage.REFUSE, ErrorCode.UNKNOWN_CASE, "Case " + caseId + " belongs to another passenger", caseId);
            return;
        }
        AID tracking = cc.rc.status().isTerminal() ? null : findService(Ontology.SVC_TRACKING);
        if (tracking == null) {
            transmit(Acl.reply(msg, ACLMessage.INFORM, statusReport(cc)));
            return;
        }
        // refresh the bag status before answering (C3 nested with C4)
        sendRequest(cc, Kind.STATUS_LOOKUP, msg, Acl.create(ACLMessage.QUERY_REF, tracking, Ontology.FIPA_QUERY,
                caseId + "/locate-" + (++cc.locateCount), JsonObj.of(Ontology.BAGGAGE_STATUS_QUERY)
                        .put("caseId", caseId).put("bagTag", cc.rc.request().bagTag())));
    }

    private JsonObj statusReport(CaseCtx cc) {
        RecoveryCase rc = cc.rc;
        return JsonObj.of(Ontology.CASE_STATUS_REPORT)
                .put("caseId", rc.caseId())
                .put("status", rc.status())
                .put("baggage", rc.baggage() == null ? null : rc.baggage().toJson())
                .put("plan", rc.plan() == null ? null : rc.plan().toJson())
                .put("replanCount", rc.replanCount())
                .put("history", rc.historyJson().map().get("history"));
    }

    // ================================================================ replies to our requests

    private void handleReply(Pending pd, ACLMessage msg, JsonObj c) {
        CaseCtx cc = cases.get(pd.caseId());
        if (cc == null) return;
        int p = msg.getPerformative();
        if (pd.kind() == Kind.STATUS_LOOKUP) {
            if (p == ACLMessage.INFORM) cc.rc.baggage(BaggageStatus.fromJson(c));
            transmit(Acl.reply(pd.related(), ACLMessage.INFORM, statusReport(cc)));
            return;
        }
        if (pd.kind() == Kind.CANCEL || cc.rc.status().isTerminal()) return;
        boolean ok = p == ACLMessage.INFORM || p == ACLMessage.AGREE;
        ErrorCode code = ok ? null : ErrorCode.parse(c.optStr("code", "UNSUPPORTED"));
        String reason = c.optStr("reason", Acl.perf(msg) + " from " + msg.getSender().getLocalName());
        switch (pd.kind()) {
            case LOCATE -> {
                if (ok) onBaggageLocated(cc, BaggageStatus.fromJson(c));
                else if (code == ErrorCode.BAGGAGE_NOT_FOUND) fail(cc, code, reason);
                else escalate(cc, code, reason);
            }
            case FIND_ROUTES -> {
                if (ok) {
                    List<RouteOption> options = new ArrayList<>();
                    for (JsonObj o : c.objList("options")) options.add(RouteOption.fromJson(o));
                    onRoutesFound(cc, options);
                } else {
                    escalate(cc, code, reason);
                }
            }
            case EVALUATE -> {
                if (p == ACLMessage.INFORM) onSelection(cc, PassengerSelection.fromJson(c));
                else onFallbackSelection(cc, code + ": " + reason);
            }
            case ASSIGN -> {
                if (p == ACLMessage.INFORM) onRouteAssigned(cc, c);
                else escalate(cc, code, reason);
            }
            case SUB_EVENTS, SUB_MONITOR -> {
                if (p != ACLMessage.AGREE && p != ACLMessage.INFORM) {
                    subscriptions.remove(msg.getInReplyTo());
                    escalate(cc, code, reason);
                }
            }
            default -> { }
        }
    }

    // ================================================================ planning (UC-RC2)

    /** C4: ask the tracking agent where the bag is. */
    private void locateBaggage(CaseCtx cc) {
        AID tracking = findService(Ontology.SVC_TRACKING);
        if (tracking == null) {
            escalate(cc, ErrorCode.AGENT_UNAVAILABLE, "No agent offers '" + Ontology.SVC_TRACKING + "' in the DF");
            return;
        }
        RecoveryCase rc = cc.rc;
        sendRequest(cc, Kind.LOCATE, null, Acl.create(ACLMessage.QUERY_REF, tracking, Ontology.FIPA_QUERY,
                rc.caseId() + "/locate-" + (++cc.locateCount), JsonObj.of(Ontology.BAGGAGE_STATUS_QUERY)
                        .put("caseId", rc.caseId()).put("bagTag", rc.request().bagTag())));
    }

    private void onBaggageLocated(CaseCtx cc, BaggageStatus bag) {
        RecoveryCase rc = cc.rc;
        rc.baggage(bag);
        boolean atDestination = !bag.inFlight() && bag.station().equals(rc.request().finalDestination())
                && bag.status() != BagStatusCode.OUT_FOR_DELIVERY && bag.status() != BagStatusCode.DELIVERED;
        if (atDestination) {
            // UC-RC2 step 2: no routing needed, local courier delivery
            moveTo(cc, ASSIGNING_ROUTE, "Bag already at " + bag.station() + ": no routing needed");
            LocalDateTime ready = Times.max(clock.now(), bag.availableAt());
            RecoveryPlan plan = new RecoveryPlan(rc.caseId(), rc.nextPlanVersion(), rc.request().bagTag(), null,
                    RecoveryPlan.COURIER_TO_ADDRESS, rc.request().deliveryAddress(), RecoveryPlan.estimate(ready),
                    SelectionBasis.NO_ROUTING_NEEDED,
                    "Bag is already at " + bag.station() + "; local courier delivery", clock.now());
            assignRoute(cc, plan);
            return;
        }
        requestRoutes(cc, bag);
    }

    /** C5: ask the routing agent for routes from the bag's current or next station. */
    private void requestRoutes(CaseCtx cc, BaggageStatus bag) {
        RecoveryCase rc = cc.rc;
        moveTo(cc, PLANNING_ROUTE, "Bag " + bag.describe() + "; requesting routes from " + bag.routingOrigin());
        AID routing = findService(Ontology.SVC_ROUTING);
        if (routing == null) {
            escalate(cc, ErrorCode.AGENT_UNAVAILABLE, "No agent offers '" + Ontology.SVC_ROUTING + "' in the DF");
            return;
        }
        LocalDateTime availableFrom = Times.max(clock.now(), bag.availableAt()).withSecond(0).withNano(0);
        sendRequest(cc, Kind.FIND_ROUTES, null, Acl.create(ACLMessage.REQUEST, routing, Ontology.FIPA_REQUEST,
                rc.caseId() + "/routes-" + (++cc.routesCount), JsonObj.of(Ontology.FIND_ROUTES)
                        .put("caseId", rc.caseId())
                        .put("origin", bag.routingOrigin())
                        .put("destination", rc.request().finalDestination())
                        .put("availableFrom", availableFrom)
                        .put("excludedFlights", new ArrayList<>(rc.excludedFlights()))
                        .put("maxConnections", 2)
                        .put("maxOptions", 5)));
    }

    /** C6: let the passenger agent choose according to the passenger's preferences. */
    private void onRoutesFound(CaseCtx cc, List<RouteOption> options) {
        RecoveryCase rc = cc.rc;
        rc.options(options);
        moveTo(cc, AWAITING_PASSENGER_EVALUATION, options.size() + " option(s) sent to the passenger agent");
        List<JsonObj> opts = new ArrayList<>();
        for (RouteOption o : options) opts.add(o.toJson());
        sendRequest(cc, Kind.EVALUATE, null, Acl.create(ACLMessage.REQUEST, cc.originalRequest.getSender(),
                Ontology.FIPA_REQUEST, rc.caseId() + "/evaluate-" + (++cc.evaluateCount),
                JsonObj.of(Ontology.EVALUATE_OPTIONS)
                        .put("caseId", rc.caseId())
                        .put("bagTag", rc.request().bagTag())
                        .put("options", opts)));
    }

    private void onSelection(CaseCtx cc, PassengerSelection sel) {
        RouteOption chosen = cc.rc.options().stream()
                .filter(o -> o.optionId().equals(sel.selectedOptionId())).findFirst().orElse(null);
        if (chosen == null) {
            onFallbackSelection(cc, "passenger selected unknown option " + sel.selectedOptionId());
            return;
        }
        assignRoute(cc, buildPlan(cc, chosen, SelectionBasis.PASSENGER_PREFERENCE,
                "Selected by passenger agent (" + sel.rationale() + ")"));
    }

    /** D12: no acceptable option, refusal or no answer -> earliest arrival. */
    private void onFallbackSelection(CaseCtx cc, String why) {
        RouteOption earliest = cc.rc.options().stream().min(Comparator.comparing(RouteOption::arrival)).orElse(null);
        if (earliest == null) {
            escalate(cc, ErrorCode.NO_FEASIBLE_ROUTE, "No route options to fall back on");
            return;
        }
        log.event(getLocalName(), cc.rc.caseId() + " fallback to earliest arrival " + earliest.optionId() + " (" + why + ")");
        assignRoute(cc, buildPlan(cc, earliest, SelectionBasis.COORDINATOR_FALLBACK,
                "Passenger agent gave no usable choice (" + why + "); earliest arrival chosen"));
    }

    private RecoveryPlan buildPlan(CaseCtx cc, RouteOption route, SelectionBasis basis, String note) {
        RecoveryCase rc = cc.rc;
        return new RecoveryPlan(rc.caseId(), rc.nextPlanVersion(), rc.request().bagTag(), route,
                RecoveryPlan.COURIER_TO_ADDRESS, rc.request().deliveryAddress(), RecoveryPlan.estimate(route.arrival()),
                basis, note, clock.now());
    }

    /** C7: make the plan physically effective (rush tag). The plan is confirmed only after INFORM. */
    private void assignRoute(CaseCtx cc, RecoveryPlan plan) {
        RecoveryCase rc = cc.rc;
        if (rc.status() != ASSIGNING_ROUTE) moveTo(cc, ASSIGNING_ROUTE, "Assigning " + plan.describe());
        cc.proposedPlan = plan;
        AID tracking = findService(Ontology.SVC_TRACKING);
        if (tracking == null) {
            escalate(cc, ErrorCode.AGENT_UNAVAILABLE, "No agent offers '" + Ontology.SVC_TRACKING + "' in the DF");
            return;
        }
        sendRequest(cc, Kind.ASSIGN, null, Acl.create(ACLMessage.REQUEST, tracking, Ontology.FIPA_REQUEST,
                rc.caseId() + "/assign-v" + plan.version(), JsonObj.of(Ontology.ASSIGN_ROUTE)
                        .put("caseId", rc.caseId())
                        .put("bagTag", rc.request().bagTag())
                        .put("planVersion", plan.version())
                        .put("route", plan.route() == null ? null : plan.route().toJson())));
    }

    private void onRouteAssigned(CaseCtx cc, JsonObj c) {
        RecoveryCase rc = cc.rc;
        RecoveryPlan plan = cc.proposedPlan;
        rc.adoptPlan(plan);
        if (c.has("baggage")) rc.baggage(BaggageStatus.fromJson(c.obj("baggage")));
        moveTo(cc, PLAN_CONFIRMED, "Confirmed " + plan.describe());
        if (!cc.resultSent) {
            cc.resultSent = true;   // result of C1
            transmit(Acl.reply(cc.originalRequest, ACLMessage.INFORM, plan.toJson()));
        } else {
            notifyPassenger(cc, "New recovery " + plan.describe());
        }
        // monitoring: scan events once per case (C8), route validity per plan version (C9)
        if (cc.baggageEventsSubscribe == null) {
            AID tracking = findService(Ontology.SVC_TRACKING);
            if (tracking == null) {
                escalate(cc, ErrorCode.AGENT_UNAVAILABLE, "Baggage Tracking Agent left the DF");
                return;
            }
            cc.baggageEventsSubscribe = Acl.create(ACLMessage.SUBSCRIBE, tracking, Ontology.FIPA_SUBSCRIBE,
                    rc.caseId() + "/baggage-events", JsonObj.of(Ontology.BAGGAGE_EVENTS_SUBSCRIPTION)
                            .put("caseId", rc.caseId()).put("bagTag", rc.request().bagTag()));
            subscriptions.put(sendRequest(cc, Kind.SUB_EVENTS, null, cc.baggageEventsSubscribe), rc.caseId());
        }
        if (plan.route() != null) {
            AID routing = findService(Ontology.SVC_ROUTING);
            if (routing == null) {
                escalate(cc, ErrorCode.AGENT_UNAVAILABLE, "Routing Agent left the DF");
                return;
            }
            cc.routeMonitorSubscribe = Acl.create(ACLMessage.SUBSCRIBE, routing, Ontology.FIPA_SUBSCRIBE,
                    rc.caseId() + "/route-monitor-v" + plan.version(), JsonObj.of(Ontology.ROUTE_MONITORING_SUBSCRIPTION)
                            .put("caseId", rc.caseId())
                            .put("planVersion", plan.version())
                            .put("flights", plan.route().flightNumbers()));
            subscriptions.put(sendRequest(cc, Kind.SUB_MONITOR, null, cc.routeMonitorSubscribe), rc.caseId());
        }
    }

    // ================================================================ monitoring (UC-RC3, UC-RC4)

    private void handleNotification(String caseId, ACLMessage msg, JsonObj c) {
        CaseCtx cc = cases.get(caseId);
        if (cc == null || cc.rc.status().isTerminal()) return;
        switch (c.type()) {
            case Ontology.BAGGAGE_EVENT -> applyScan(cc, ScanEvent.fromJson(c.obj("scan")),
                    BaggageStatus.fromJson(c.obj("baggage")));
            case Ontology.ROUTE_INVALIDATED -> onRouteInvalidated(cc, c);
            default -> log.event(getLocalName(), "ignored notification " + c.type());
        }
    }

    /** Maps scan events to case states (UC-RC3) and keeps the passenger informed. */
    private void applyScan(CaseCtx cc, ScanEvent scan, BaggageStatus bag) {
        RecoveryCase rc = cc.rc;
        rc.baggage(bag);
        CaseStatus s = rc.status();
        switch (scan.event()) {
            case IN_FLIGHT -> {
                String text = "Your bag is on flight " + scan.flightNo() + " from " + scan.station()
                        + " to " + bag.nextStation() + ".";
                if (s == PLAN_CONFIRMED) {
                    moveTo(cc, IN_TRANSIT, "Loaded on " + scan.flightNo());
                    notifyPassenger(cc, text);
                } else if (s == IN_TRANSIT) {
                    notifyPassenger(cc, text);
                }
            }
            case AT_TRANSFER_STATION -> {
                if (s == PLAN_CONFIRMED || s == IN_TRANSIT) {
                    notifyPassenger(cc, "Your bag arrived at transfer station " + scan.station() + ".");
                }
            }
            case AT_DESTINATION -> {
                if (s == PLAN_CONFIRMED || s == IN_TRANSIT) {
                    moveTo(cc, AT_DESTINATION, scan.remark());
                    notifyPassenger(cc, "Your bag arrived in " + scan.station() + " and is being prepared for delivery.");
                }
            }
            case OUT_FOR_DELIVERY -> {
                if (s == AT_DESTINATION || s == PLAN_CONFIRMED) {
                    moveTo(cc, OUT_FOR_DELIVERY, scan.remark());
                    notifyPassenger(cc, "Your bag is out for delivery to " + rc.request().deliveryAddress() + ".");
                }
            }
            case DELIVERED -> {
                if (s == OUT_FOR_DELIVERY) {
                    moveTo(cc, DELIVERED, "Delivered at " + Times.fmt(scan.time()));
                    notifyPassenger(cc, "Your bag was delivered at " + Times.fmt(scan.time()) + ".");
                    closeCase(cc);
                }
            }
            default -> { }
        }
    }

    /** UC-RC4: a flight of the current plan was cancelled -> re-plan from the bag's current position. */
    private void onRouteInvalidated(CaseCtx cc, JsonObj c) {
        RecoveryCase rc = cc.rc;
        int version = c.intVal("planVersion");
        if (rc.plan() == null || version != rc.plan().version()
                || (rc.status() != PLAN_CONFIRMED && rc.status() != IN_TRANSIT)) {
            log.event(getLocalName(), rc.caseId() + " stale RouteInvalidated for plan v" + version + " ignored");
            return;
        }
        String flight = c.str("flightNo");
        cancelSubscription(cc, cc.routeMonitorSubscribe);
        cc.routeMonitorSubscribe = null;
        int replans = rc.registerDisruption(flight);
        if (replans > RecoveryCase.MAX_REPLANS) {
            escalate(cc, ErrorCode.TOO_MANY_REPLANS, "More than " + RecoveryCase.MAX_REPLANS + " disruptions");
            return;
        }
        moveTo(cc, REPLANNING, "Flight " + flight + " cancelled: " + c.optStr("reason", ""));
        notifyPassenger(cc, "Flight " + flight + " " + c.optStr("origin", "") + "->" + c.optStr("destination", "")
                + " was cancelled (" + c.optStr("reason", "") + "). Re-planning from your bag's current position.");
        locateBaggage(cc);
    }

    // ================================================================ end of a case

    private void escalate(CaseCtx cc, ErrorCode code, String reason) {
        endCase(cc, ESCALATED, code, reason);
    }

    private void fail(CaseCtx cc, ErrorCode code, String reason) {
        endCase(cc, FAILED, code, reason);
    }

    private void endCase(CaseCtx cc, CaseStatus to, ErrorCode code, String reason) {
        RecoveryCase rc = cc.rc;
        if (rc.status().isTerminal()) return;
        rc.errorCode(code);
        moveTo(cc, to, code + ": " + reason);
        if (!cc.resultSent) {
            cc.resultSent = true;
            transmit(Acl.reply(cc.originalRequest, ACLMessage.FAILURE, Acl.error(code, reason, rc.caseId())));
        }
        notifyPassenger(cc, (to == FAILED ? "Recovery failed: " : "Your case was handed to a human agent: ") + reason);
        closeCase(cc);
    }

    /** Cancels both monitoring subscriptions and drops outstanding requests of the case. */
    private void closeCase(CaseCtx cc) {
        cancelSubscription(cc, cc.routeMonitorSubscribe);
        cancelSubscription(cc, cc.baggageEventsSubscribe);
        cc.routeMonitorSubscribe = null;
        cc.baggageEventsSubscribe = null;
        pending.values().removeIf(p -> p.caseId().equals(cc.rc.caseId())
                && p.kind() != Kind.CANCEL && p.kind() != Kind.STATUS_LOOKUP);
        log.event(getLocalName(), cc.rc.caseId() + " closed with status " + cc.rc.status());
    }

    private void cancelSubscription(CaseCtx cc, ACLMessage subscribe) {
        if (subscribe == null) return;
        subscriptions.remove(subscribe.getReplyWith());
        pending.remove(subscribe.getReplyWith());
        AID receiver = (AID) subscribe.getAllReceiver().next();
        JsonObj sub = JsonObj.parse(subscribe.getContent());
        ACLMessage cancel = Acl.create(ACLMessage.CANCEL, receiver, Ontology.FIPA_SUBSCRIBE,
                subscribe.getConversationId(), JsonObj.of(sub.type()).put("conversationId", subscribe.getConversationId()));
        sendRequest(cc, Kind.CANCEL, null, cancel);
    }

    // ================================================================ helpers

    /** Sends an initiating message and registers it as pending with a deadline. */
    private String sendRequest(CaseCtx cc, Kind kind, ACLMessage related, ACLMessage m) {
        String replyWith = transmitInitiating(m);
        pending.put(replyWith, new Pending(cc.rc.caseId(), kind, System.currentTimeMillis() + ctx.timeoutMillis(), related));
        return replyWith;
    }

    private void moveTo(CaseCtx cc, CaseStatus to, String note) {
        CaseStatus from = cc.rc.status();
        cc.rc.transition(to, clock.now(), note);
        log.event(getLocalName(), cc.rc.caseId() + " " + from + " -> " + to + "  (" + note + ")");
    }

    /** C2: one CaseUpdate to the subscribed passenger agent. */
    private void notifyPassenger(CaseCtx cc, String message) {
        if (cc.passengerSubscription == null) return;
        RecoveryCase rc = cc.rc;
        JsonObj u = JsonObj.of(Ontology.CASE_UPDATE)
                .put("caseId", rc.caseId())
                .put("status", rc.status())
                .put("time", clock.now())
                .put("message", message)
                .put("final", rc.status().isTerminal())
                .put("plan", rc.plan() == null ? null : rc.plan().toJson())
                .put("baggage", rc.baggage() == null ? null : rc.baggage().toJson());
        if (rc.errorCode() != null) u.put("errorCode", rc.errorCode());
        transmit(Acl.notification(cc.passengerSubscription, u));
    }

    private String statusMessage(CaseCtx cc) {
        RecoveryCase rc = cc.rc;
        return switch (rc.status()) {
            case DELIVERED -> "Your bag was delivered.";
            case FAILED, ESCALATED -> "Case " + rc.caseId() + " ended: " + rc.status()
                    + (rc.errorCode() == null ? "" : " (" + rc.errorCode() + ")");
            default -> "Case " + rc.caseId() + " is " + rc.status() + ".";
        };
    }

    /** Fault tolerance: expires outstanding requests and applies the exception paths (D13). */
    private final class TimeoutWatcher extends TickerBehaviour {
        TimeoutWatcher() {
            super(RecoveryCoordinatorAgent.this, 200);
        }

        @Override
        protected void onTick() {
            long now = System.currentTimeMillis();
            List<Map.Entry<String, Pending>> expired = new ArrayList<>();
            for (Iterator<Map.Entry<String, Pending>> it = pending.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<String, Pending> e = it.next();
                if (e.getValue().deadline() < now) {
                    expired.add(e);
                    it.remove();
                }
            }
            for (Map.Entry<String, Pending> e : expired) onTimeout(e.getKey(), e.getValue());
        }
    }

    private void onTimeout(String replyWith, Pending pd) {
        CaseCtx cc = cases.get(pd.caseId());
        if (cc == null) return;
        long secs = ctx.timeoutMillis() / 1000;
        log.event(getLocalName(), pd.caseId() + " timeout waiting for " + pd.kind() + " (" + replyWith + ")");
        switch (pd.kind()) {
            case STATUS_LOOKUP -> transmit(Acl.reply(pd.related(), ACLMessage.INFORM, statusReport(cc))); // cached values
            case EVALUATE -> {
                if (!cc.rc.status().isTerminal()) onFallbackSelection(cc, "no answer within " + secs + " s");
            }
            case CANCEL -> { }
            default -> {
                subscriptions.remove(replyWith);
                escalate(cc, ErrorCode.AGENT_UNAVAILABLE, pd.kind() + ": no answer within " + secs + " s");
            }
        }
    }
}
