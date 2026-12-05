package brs.common;

import brs.model.ErrorCode;
import jade.core.AID;
import jade.lang.acl.ACLMessage;

/**
 * Response generator (Phase 1 internal architecture): builds ACL messages that follow the
 * conventions of report Table 27 (JSON language, ontology, protocol, conversation-id, reply-with).
 */
public final class Acl {

    private Acl() { }

    /** A new initiating message. The caller sets :reply-with through BaseAgent.transmit(). */
    public static ACLMessage create(int performative, AID receiver, String protocol,
                                    String conversationId, JsonObj content) {
        ACLMessage m = new ACLMessage(performative);
        m.addReceiver(receiver);
        m.setProtocol(protocol);
        m.setConversationId(conversationId);
        m.setLanguage(Ontology.LANGUAGE);
        m.setOntology(Ontology.NAME);
        m.setContent(content.toString());
        return m;
    }

    /** A reply: JADE copies conversation-id, protocol, language and ontology and sets :in-reply-to. */
    public static ACLMessage reply(ACLMessage request, int performative, JsonObj content) {
        ACLMessage r = request.createReply();
        r.setPerformative(performative);
        r.setLanguage(Ontology.LANGUAGE);
        r.setOntology(Ontology.NAME);
        r.setContent(content.toString());
        return r;
    }

    /**
     * A notification inside a subscription (INFORM). It is a reply to the SUBSCRIBE message,
     * so its :in-reply-to equals the SUBSCRIBE's :reply-with.
     */
    public static ACLMessage notification(ACLMessage subscribe, JsonObj content) {
        return reply(subscribe, ACLMessage.INFORM, content);
    }

    public static JsonObj error(ErrorCode code, String reason, String caseId) {
        return JsonObj.of(Ontology.ERROR)
                .put("code", code)
                .put("reason", reason)
                .put("caseId", caseId);
    }

    public static String perf(ACLMessage m) {
        return ACLMessage.getPerformative(m.getPerformative());
    }

    /** True for performatives that open an interaction and therefore expect an answer. */
    public static boolean expectsReply(ACLMessage m) {
        int p = m.getPerformative();
        return p == ACLMessage.REQUEST || p == ACLMessage.QUERY_REF
                || p == ACLMessage.SUBSCRIBE || p == ACLMessage.CANCEL;
    }
}
