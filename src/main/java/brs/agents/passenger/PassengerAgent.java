package brs.agents.passenger;

import brs.common.Acl;
import brs.common.BaseAgent;
import brs.common.JsonObj;
import brs.common.Ontology;
import brs.common.RuntimeContext.Outcome;
import brs.common.SimWakerBehaviour;
import brs.common.Times;
import brs.model.ErrorCode;
import brs.model.Passenger;
import brs.model.PassengerSelection;
import brs.model.RecoveryPlan;
import brs.model.RouteOption;
import brs.sim.Scenario;
import jade.core.AID;
import jade.lang.acl.ACLMessage;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Passenger Agent (Passenger Assistance Role; goals G3.1, G3.2, G3.3). Acts for one passenger.
 * <ul>
 *   <li>C1 SubmitRecoveryRequest (initiator) at the time of the passenger's report,</li>
 *   <li>C2 FollowCase (initiator): subscribes to case updates after AGREE,</li>
 *   <li>C3 RequestCaseStatus (initiator) at the scenario's status-query times,</li>
 *   <li>C6 EvaluateOptions (responder): chooses among route options with the passenger's
 *       preferences, which never leave this agent (UC-PA5).</li>
 * </ul>
 */
public class PassengerAgent extends BaseAgent {

    private Scenario scenario;
    private Passenger passenger;
    private Outcome outcome;
    private final PreferenceEvaluator evaluator = new PreferenceEvaluator();

    private AID coordinator;
    private String caseId;
    private RecoveryPlan currentPlan;
    private String requestReplyWith;
    private String subscribeReplyWith;
    private int statusQueryCount;

    @Override
    protected String serviceType() {
        return Ontology.SVC_PASSENGER;
    }

    @Override
    protected void onSetup() {
        scenario = (Scenario) getArguments()[1];
        outcome = ctx.outcome(scenario);
        passenger = ctx.world().passenger(scenario.passengerId())
                .orElseThrow(() -> new IllegalStateException("Unknown passenger " + scenario.passengerId()));
        addBehaviour(new SimWakerBehaviour(this, clock, scenario.reportedAt()) {
            @Override
            protected void onWake() {
                submitRecoveryRequest();
            }
        });
        for (LocalDateTime t : scenario.statusQueries()) {
            addBehaviour(new SimWakerBehaviour(this, clock, t) {
                @Override
                protected void onWake() {
                    requestBaggageStatus();
                }
            });
        }
    }

    // ------------------------------------------------------------ C1 SubmitRecoveryRequest (UC-PA1)

    private void submitRecoveryRequest() {
        JsonObj report = scenario.report();
        tellPassenger("I report that my bag " + report.optStr("bagTag", "(no tag given)") + " did not arrive in "
                + report.optStr("finalDestination", "?") + ".");
        coordinator = findService(Ontology.SVC_COORDINATOR);
        if (coordinator == null) {
            tellPassenger("Sorry, the baggage recovery service is not available right now.");
            finish("UNAVAILABLE", ErrorCode.AGENT_UNAVAILABLE.name());
            return;
        }
        // merge the report with the profile (preferences are NOT sent)
        JsonObj request = JsonObj.of(Ontology.RECOVER_BAGGAGE)
                .put("passengerId", passenger.passengerId())
                .put("passengerName", passenger.name());
        if (report.has("bagTag")) request.put("bagTag", report.str("bagTag"));
        request.put("finalDestination", report.optStr("finalDestination", null))
                .put("itinerary", report.strList("itinerary"))
                .put("bagDescription", report.optStr("bagDescription", ""))
                .put("deliveryAddress", passenger.deliveryAddress())
                .put("reportedAt", report.optStr("reportedAt", Times.fmt(clock.now())));
        ACLMessage m = Acl.create(ACLMessage.REQUEST, coordinator, Ontology.FIPA_REQUEST,
                "REQ-" + passenger.passengerId() + "-1", request);
        requestReplyWith = transmitInitiating(m);
    }

    // ------------------------------------------------------------ C3 RequestCaseStatus (UC-PA3)

    private void requestBaggageStatus() {
        if (caseId == null || outcome.finalStatus != null) return;
        tellPassenger("Where is my bag?");
        ACLMessage q = Acl.create(ACLMessage.QUERY_REF, coordinator, Ontology.FIPA_QUERY,
                caseId + "/status-query" + (++statusQueryCount > 1 ? "-" + statusQueryCount : ""),
                JsonObj.of(Ontology.CASE_STATUS_QUERY).put("caseId", caseId));
        transmitInitiating(q);
    }

    // ------------------------------------------------------------ message interpreter

    @Override
    protected void dispatch(ACLMessage msg, JsonObj c) {
        String inReplyTo = msg.getInReplyTo();
        int p = msg.getPerformative();
        if (p == ACLMessage.REQUEST && c.type().equals(Ontology.EVALUATE_OPTIONS)) {
            handleEvaluate(msg, c);
        } else if (inReplyTo != null && inReplyTo.equals(requestReplyWith)) {
            handleRequestReply(msg, c);
        } else if (inReplyTo != null && inReplyTo.equals(subscribeReplyWith)) {
            if (p == ACLMessage.INFORM && c.type().equals(Ontology.CASE_UPDATE)) handleCaseUpdate(c);
            else if (p == ACLMessage.REFUSE) tellPassenger("Cannot follow the case: " + c.optStr("reason", ""));
        } else if (p == ACLMessage.INFORM && c.type().equals(Ontology.CASE_STATUS_REPORT)) {
            handleStatusReport(c);
        } else if (p == ACLMessage.FAILURE || p == ACLMessage.REFUSE || p == ACLMessage.NOT_UNDERSTOOD) {
            tellPassenger("Status request failed: " + c.optStr("reason", c.type()));
        } else {
            unsupported(msg, c);
        }
    }

    private void handleRequestReply(ACLMessage msg, JsonObj c) {
        switch (msg.getPerformative()) {
            case ACLMessage.AGREE -> {
                caseId = c.str("caseId");
                outcome.caseId = caseId;
                tellPassenger("My report was accepted as case " + caseId + ".");
                followCase();
            }
            case ACLMessage.INFORM -> {
                RecoveryPlan plan = RecoveryPlan.fromJson(c);
                acceptPlan(plan);
            }
            case ACLMessage.REFUSE, ACLMessage.NOT_UNDERSTOOD -> {
                tellPassenger("My report was rejected: " + c.optStr("reason", "") + " [" + c.optStr("code", "?") + "]");
                finish("REFUSED", c.optStr("code", null));
            }
            case ACLMessage.FAILURE -> {
                outcome.errorCode = c.optStr("code", null);
                tellPassenger("The recovery could not be planned: " + c.optStr("reason", "") + " [" + outcome.errorCode + "]");
                // the final status arrives through the case-update subscription (C2)
            }
            default -> unsupported(msg, c);
        }
    }

    // ------------------------------------------------------------ C2 FollowCase (UC-PA2)

    private void followCase() {
        ACLMessage s = Acl.create(ACLMessage.SUBSCRIBE, coordinator, Ontology.FIPA_SUBSCRIBE, caseId + "/updates",
                JsonObj.of(Ontology.CASE_UPDATES_SUBSCRIPTION).put("caseId", caseId));
        subscribeReplyWith = transmitInitiating(s);
    }

    private void handleCaseUpdate(JsonObj c) {
        String status = c.str("status");
        outcome.updates.add(status);
        if (c.has("plan")) {
            RecoveryPlan plan = RecoveryPlan.fromJson(c.obj("plan"));
            if (currentPlan == null || plan.version() > currentPlan.version()) {
                currentPlan = plan;          // a re-plan: the update message below describes it
                outcome.plans.add(plan);
            }
        }
        tellPassenger("[" + status + "] " + c.optStr("message", ""));
        if (c.optBool("final", false)) {
            if (c.has("errorCode")) outcome.errorCode = c.str("errorCode");
            finish(status, outcome.errorCode);
        }
    }

    private void acceptPlan(RecoveryPlan plan) {
        currentPlan = plan;
        outcome.plans.add(plan);
        tellPassenger("Recovery " + plan.describe() + (plan.note().isEmpty() ? "" : " - " + plan.note()));
    }

    private void handleStatusReport(JsonObj c) {
        JsonObj bag = c.optObj("baggage");
        String where = bag == null ? "unknown" : bag.optStr("status", "?") + " @" + bag.optStr("station", "?")
                + (bag.has("flightNo") ? " on " + bag.str("flightNo") + " to " + bag.optStr("nextStation", "?") : "");
        tellPassenger("Status of " + c.str("caseId") + ": " + c.str("status") + ", bag " + where
                + ", re-plans " + c.optInt("replanCount", 0));
    }

    // ------------------------------------------------------------ C6 EvaluateOptions (UC-PA4)

    private void handleEvaluate(ACLMessage msg, JsonObj c) {
        String requestedCase = c.str("caseId");
        if (!requestedCase.equals(caseId)) {
            replyError(msg, ACLMessage.REFUSE, ErrorCode.UNKNOWN_CASE, "Case " + requestedCase + " is not mine", requestedCase);
            return;
        }
        List<RouteOption> options = new ArrayList<>();
        for (JsonObj o : c.objList("options")) options.add(RouteOption.fromJson(o));
        Optional<PassengerSelection> choice = evaluator.evaluate(caseId, options, passenger.preferences());
        if (choice.isEmpty()) {
            tellPassenger("None of the " + options.size() + " option(s) meets my limit of "
                    + passenger.preferences().maxConnections() + " connection(s).");
            replyError(msg, ACLMessage.FAILURE, ErrorCode.NO_ACCEPTABLE_OPTION,
                    "No option with at most " + passenger.preferences().maxConnections() + " connection(s)", caseId);
            return;
        }
        PassengerSelection sel = choice.get();
        RouteOption chosen = options.stream().filter(o -> o.optionId().equals(sel.selectedOptionId())).findFirst().get();
        tellPassenger("I choose " + chosen.describe() + " (" + sel.rationale() + ")");
        transmit(Acl.reply(msg, ACLMessage.INFORM, sel.toJson()));
    }

    // ------------------------------------------------------------ user interface

    private void tellPassenger(String text) {
        log.passenger(passenger.name(), text);
    }

    private void finish(String finalStatus, String errorCode) {
        outcome.finalStatus = finalStatus;
        outcome.errorCode = errorCode;
        outcome.finishedAt = clock.now();
        ctx.passengerFinished(outcome);
    }
}
