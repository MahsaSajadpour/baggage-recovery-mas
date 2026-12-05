package brs.common;

import brs.sim.SimClock;
import jade.core.AID;
import jade.lang.acl.ACLMessage;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Numbered transcript of every ACL message (format of report Sec. 5.7) plus agent events.
 * The console shows one header line per message (and the JSON content with --verbose);
 * the transcript file under logs/ always contains the full content.
 */
public final class MessageLog {

    private static final String RESET = "\u001B[0m";
    private static final String DIM = "\u001B[2m";
    private static final String BOLD = "\u001B[1m";

    private final SimClock clock;
    private final boolean verbose;
    private final boolean color;
    private final PrintWriter file;
    private final AtomicInteger counter = new AtomicInteger();

    public MessageLog(SimClock clock, boolean verbose, boolean color, Path transcript) throws IOException {
        this.clock = clock;
        this.verbose = verbose;
        this.color = color;
        if (transcript != null) {
            Files.createDirectories(transcript.getParent());
            this.file = new PrintWriter(Files.newBufferedWriter(transcript, StandardCharsets.UTF_8), true);
        } else {
            this.file = null;
        }
    }

    public int messageCount() {
        return counter.get();
    }

    /** Called by BaseAgent.transmit() for every message sent. */
    public synchronized void record(ACLMessage m) {
        int n = counter.incrementAndGet();
        String type = contentType(m.getContent());
        String receiver = firstReceiver(m);
        String sender = m.getSender() == null ? "?" : m.getSender().getLocalName();
        String perf = ACLMessage.getPerformative(m.getPerformative());
        String head = String.format("#%03d [%s] %-18s -> %-18s %-14s %-15s conv=%-28s %s",
                n, Times.fmt(clock.now()), sender, receiver, perf,
                nz(m.getProtocol()), nz(m.getConversationId()), type);
        String colored = color ? colorFor(sender) + head + RESET : head;
        if (isError(m.getPerformative()) && color) colored = "\u001B[31m" + head + RESET;
        System.out.println(colored);
        if (verbose) System.out.println(indent(pretty(m.getContent()), color));
        if (file != null) {
            file.println(head);
            file.println(indent(pretty(m.getContent()), false));
            file.println();
        }
    }

    /** An agent-internal event such as a case state transition. */
    public synchronized void event(String agent, String text) {
        String line = String.format("     [%s] %-18s %s", Times.fmt(clock.now()), agent, text);
        System.out.println(color ? DIM + line + RESET : line);
        if (file != null) file.println(line);
    }

    /** What the passenger sees (the Passenger Agent's user interface in this console version). */
    public synchronized void passenger(String name, String text) {
        String line = String.format("  >> [%s] PASSENGER %s: %s", Times.fmt(clock.now()), name, text);
        System.out.println(color ? BOLD + "\u001B[35m" + line + RESET : line);
        if (file != null) file.println(line);
    }

    public synchronized void banner(String text) {
        System.out.println(color ? BOLD + text + RESET : text);
        if (file != null) file.println(text);
    }

    public void close() {
        if (file != null) file.close();
    }

    // ------------------------------------------------------------ helpers

    private static boolean isError(int p) {
        return p == ACLMessage.FAILURE || p == ACLMessage.REFUSE || p == ACLMessage.NOT_UNDERSTOOD;
    }

    private static String colorFor(String agent) {
        if (agent.startsWith("passenger")) return "\u001B[34m";
        if (agent.startsWith("coordinator")) return "\u001B[36m";
        if (agent.startsWith("tracking")) return "\u001B[32m";
        if (agent.startsWith("routing")) return "\u001B[33m";
        return "";
    }

    private static String firstReceiver(ACLMessage m) {
        Iterator<?> it = m.getAllReceiver();
        return it.hasNext() ? ((AID) it.next()).getLocalName() : "?";
    }

    private static String contentType(String content) {
        try {
            return JsonObj.parse(content).type();
        } catch (RuntimeException e) {
            return "(unparsable content)";
        }
    }

    private static String pretty(String content) {
        try {
            return Json.pretty(Json.parse(content));
        } catch (RuntimeException e) {
            return String.valueOf(content);
        }
    }

    private static String indent(String s, boolean color) {
        String out = "        " + s.replace("\n", "\n        ");
        return color ? DIM + out + RESET : out;
    }

    private static String nz(String s) {
        return s == null ? "-" : s;
    }
}
