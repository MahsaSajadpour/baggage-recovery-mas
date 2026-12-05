package brs.common;

import brs.model.ErrorCode;
import brs.sim.SimClock;
import jade.core.AID;
import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.domain.DFService;
import jade.domain.FIPAAgentManagement.DFAgentDescription;
import jade.domain.FIPAAgentManagement.ServiceDescription;
import jade.domain.FIPAException;
import jade.lang.acl.ACLMessage;

/**
 * Common part of all four agents: the Communication Handler and Message Interpreter of the
 * Phase 1 internal architecture (report Figure 4).
 * <ul>
 *   <li>registers the agent's service type in the JADE Directory Facilitator (yellow pages),</li>
 *   <li>finds collaborators by service type ({@link #findService}),</li>
 *   <li>receives every message in one {@link Dispatcher} (CyclicBehaviour), checks language,
 *       ontology and JSON content and answers NOT-UNDERSTOOD when they are wrong,</li>
 *   <li>sends every message through {@link #transmit}, which sets :reply-with and logs it.</li>
 * </ul>
 */
public abstract class BaseAgent extends Agent {

    protected RuntimeContext ctx;
    protected SimClock clock;
    protected MessageLog log;
    private int sequence;

    /** DF service type of this agent (report Table 4). */
    protected abstract String serviceType();

    /** Agent-specific initialisation; called before the agent registers in the DF. */
    protected abstract void onSetup();

    /** Message interpreter: called for every valid incoming message with its parsed content. */
    protected abstract void dispatch(ACLMessage msg, JsonObj content);

    @Override
    protected final void setup() {
        Object[] args = getArguments();
        if (args == null || args.length == 0 || !(args[0] instanceof RuntimeContext)) {
            System.err.println(getLocalName() + ": started without a RuntimeContext; use brs.Main to launch the system.");
            doDelete();
            return;
        }
        ctx = (RuntimeContext) args[0];
        clock = ctx.clock();
        log = ctx.log();
        onSetup();
        register();
        addBehaviour(new Dispatcher());
        ctx.agentReady(getLocalName());
    }

    @Override
    protected void takeDown() {
        try {
            DFService.deregister(this);
        } catch (FIPAException | RuntimeException ignored) {
            // platform is shutting down
        }
    }

    // ------------------------------------------------------------ DF (yellow pages)

    private void register() {
        DFAgentDescription dfd = new DFAgentDescription();
        dfd.setName(getAID());
        ServiceDescription sd = new ServiceDescription();
        sd.setType(serviceType());
        sd.setName(getLocalName());
        sd.addLanguages(Ontology.LANGUAGE);
        sd.addOntologies(Ontology.NAME);
        dfd.addServices(sd);
        dfd.addLanguages(Ontology.LANGUAGE);
        dfd.addOntologies(Ontology.NAME);
        try {
            DFService.register(this, dfd);
            log.event(getLocalName(), "registered in DF as '" + serviceType() + "'");
        } catch (FIPAException e) {
            log.event(getLocalName(), "DF registration failed: " + e.getMessage());
        }
    }

    /** Looks up a collaborator in the DF by service type; returns null if none is registered. */
    protected AID findService(String type) {
        DFAgentDescription template = new DFAgentDescription();
        ServiceDescription sd = new ServiceDescription();
        sd.setType(type);
        template.addServices(sd);
        try {
            DFAgentDescription[] result = DFService.search(this, template);
            return result != null && result.length > 0 ? result[0].getName() : null;
        } catch (FIPAException e) {
            log.event(getLocalName(), "DF search for '" + type + "' failed: " + e.getMessage());
            return null;
        }
    }

    // ------------------------------------------------------------ sending

    /** Sends a message: sets the sender, a fresh :reply-with on initiating messages, and logs it. */
    protected void transmit(ACLMessage m) {
        m.setSender(getAID());
        if (m.getInReplyTo() == null && m.getReplyWith() == null) {
            m.setReplyWith(getLocalName() + "-" + (++sequence));
        }
        log.record(m);
        send(m);
    }

    /** Sends a request-like message and returns its :reply-with, used to correlate the reply. */
    protected String transmitInitiating(ACLMessage m) {
        m.setSender(getAID());
        m.setReplyWith(getLocalName() + "-" + (++sequence));
        log.record(m);
        send(m);
        return m.getReplyWith();
    }

    protected void replyError(ACLMessage msg, int performative, ErrorCode code, String reason, String caseId) {
        transmit(Acl.reply(msg, performative, Acl.error(code, reason, caseId)));
    }

    // ------------------------------------------------------------ communication handler

    /** Receives every message and hands valid ones to {@link #dispatch}. */
    private final class Dispatcher extends CyclicBehaviour {
        @Override
        public void action() {
            ACLMessage msg = myAgent.receive();
            if (msg == null) {
                block();
                return;
            }
            interpret(msg);
        }
    }

    private void interpret(ACLMessage msg) {
        AID sender = msg.getSender();
        if (sender != null && ("ams".equals(sender.getLocalName()) || "df".equals(sender.getLocalName()))) {
            return; // platform messages (e.g. delivery failures) are not part of the ontology
        }
        if (!Ontology.LANGUAGE.equals(msg.getLanguage()) || !Ontology.NAME.equals(msg.getOntology())) {
            if (Acl.expectsReply(msg)) {
                replyError(msg, ACLMessage.NOT_UNDERSTOOD, ErrorCode.UNSUPPORTED,
                        "Expected :language JSON and :ontology " + Ontology.NAME, null);
            }
            return;
        }
        JsonObj content;
        try {
            content = JsonObj.parse(msg.getContent());
            content.str("type");
        } catch (ContentException e) {
            if (Acl.expectsReply(msg)) {
                replyError(msg, ACLMessage.NOT_UNDERSTOOD, ErrorCode.INVALID_REQUEST, e.getMessage(), null);
            }
            return;
        }
        try {
            dispatch(msg, content);
        } catch (ContentException e) {
            if (Acl.expectsReply(msg)) {
                replyError(msg, ACLMessage.NOT_UNDERSTOOD, ErrorCode.INVALID_REQUEST, e.getMessage(),
                        content.optStr("caseId", null));
            } else {
                log.event(getLocalName(), "ignored malformed " + Acl.perf(msg) + " " + content.type() + ": " + e.getMessage());
            }
        }
    }

    /** Standard reaction to a content type this agent does not handle with this performative. */
    protected void unsupported(ACLMessage msg, JsonObj content) {
        if (Acl.expectsReply(msg)) {
            replyError(msg, ACLMessage.NOT_UNDERSTOOD, ErrorCode.UNSUPPORTED,
                    "Unsupported " + Acl.perf(msg) + " " + content.type(), content.optStr("caseId", null));
        } else {
            log.event(getLocalName(), "ignored unexpected " + Acl.perf(msg) + " " + content.type());
        }
    }
}
