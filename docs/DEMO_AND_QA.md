# Demo script and Q&A preparation (Part 3)

10-minute presentation + 5 minutes of questions. Slides: the "Baggage Recovery MAS – Demo" deck (speaker notes on every slide).

## Before the session (15 minutes before)

1. `./build.sh` and `./run-all.sh` once: every line must say PASS.
2. Terminal: large font (at least 18 pt), dark background, window wide enough for one message per line (about 170 columns). Use `--no-color` only if the colors are hard to read on the projector.
3. Close other JADE programs (port 1099). If the port is taken, add `--port 1200` to every command.
4. Keep the slides and the terminal side by side, or practise switching between them with one shortcut.
5. Fallback if nothing runs on the day: the transcripts in `logs/` (open `logs/S1-transcript.log`) and backup slide 17.

## Timing (10:00): one story, mostly code and demo

| Time | Slides | Content |
|---|---|---|
| 0:00 | 1 Cover | who you are; "one story: a lost suitcase" |
| 0:20 | 2 The story | Alex's bag is still in Frankfurt; goals G1–G3 |
| 0:55 | 3 Who helps Alex | four agents, their private knowledge, why agents |
| 1:35 | 4 How they talk | star, C1–C9, FIPA protocols, DF |
| 2:05 | 5–10 Code tour | code map, then 5 steps: report (C1) → BaseAgent → coordinator, pending and timeouts → state machine → passenger's choice (C6) |
| 5:20 | 11 Live demo S1 | `S1 --gui` with the Sniffer (about 2:00) |
| 7:20 | 12 Live demo S2 | cancellation mid-air, re-plan (about 1:15) |
| 8:35 | 13 Live demo S8 | missing agent, escalation (about 0:25) |
| 9:00 | 14 Results | 8/8 scenarios, self-test |
| 9:30 | 15 What's next | limits, extensions, thank you |
| 9:45 | 16 Questions | |

Slides 17–21 are backup: S1 sequence (if the live run fails), state machine, an ACL message, the passenger's scoring, error handling.
The speaker notes of each slide are written as a script you can read aloud for the video.

## Live demo, step by step

**S1, main recovery (about 1:30).** `./run.sh S1`

Say while it runs (about 10 seconds; scroll back afterwards):
- `#001 REQUEST RecoverBaggage`: the passenger agent reports the bag (C1).
- `#002 AGREE CaseAccepted`: the coordinator opens CASE-0001 and immediately asks the tracking agent where the bag is (`#004 QUERY-REF`).
- `#009 RouteOptions`: the routing agent found 5 routes FRA→YYC.
- `#010 REQUEST EvaluateOptions` → passenger line "I choose OPT-4 XA846 … score 110": the preferences never left the passenger agent.
- `#012 AssignRoute` → `#013 RouteAssigned` → `#014 RecoveryPlan`: the plan is confirmed only after the bag is rush-tagged.
- `#015–#018`: two subscriptions, bag scans (C8) and route monitoring (C9).
- IN_TRANSIT, the status query at 01:00 (C3 with a fresh C4 inside), AT_DESTINATION, OUT_FOR_DELIVERY, DELIVERED at 11:45 = the ETA.
- `#031–#034`: subscriptions cancelled. Summary: 34 messages, PASS.

**S2, disruption (about 1:00).** `./run.sh S2`
- Plan v1 is XA850 + XA1205 via YVR (this passenger prefers FASTEST).
- `routing-agent flight status feed: XA1205 … CANCELLED` at 23:00, then `RouteInvalidated`.
- The coordinator cancels the old monitoring, tells the passenger REPLANNING, and asks the tracking agent again (`locate-2`): the bag is IN_FLIGHT to YVR, available at 03:30.
- `FindRoutes` from YVR with XA1205 excluded → XA1207, plan v2, delivered.

**S8, fault (about 0:30).** `./run.sh S8`
- "Fault injection: routing-agent is not started".
- The coordinator searches the DF for `route-planning`, finds nobody, and escalates: FAILURE AGENT_UNAVAILABLE to the passenger and a final CaseUpdate ESCALATED.

**Optional, if there is time or the TA asks:** `./run.sh S1 --gui`. In the RMA window choose Tools › Start Sniffer, add the five agents, then press ENTER in the terminal. The Sniffer draws the message arrows live.

## Likely questions and short answers

**Why do you need agents? Couldn't one program do this?**
Each role has its own goal and its own private knowledge: the passenger's preferences, the bag records, the flight schedule, the cases. The agents act on their own (the tracking agent pushes scans, the routing agent detects cancellations by itself, the passenger agent decides) and cooperate only through messages. One program would mix private passenger data with airline data and would have to poll every source.

**Why MaSE?**
It goes from goals and roles down to conversations with state diagrams and a deployment, which maps directly to JADE behaviours and FIPA protocols. Its conversation diagrams forced us to design every error state, which is where most of the code is.

**Isn't the coordinator a bottleneck or a single point of failure?**
It is the single decision point on purpose, so a case is never decided by two agents. One recovery needs only a few dozen short messages and the coordinator never blocks, so one coordinator handles many cases (the S1 S2 S5 S6 S7 run has five passengers). To scale, several coordinators can register in the DF with cases split by case id. Crash recovery of the coordinator would need persistent cases, which is in future work.

**Why can't the tracking and routing agents talk directly?**
The coordinator must know every fact that changes a case. Direct links would split the decision between agents. The star keeps each case's logic in one place, and the cost is one extra hop.

**How do you match replies to requests?**
Every initiating message gets a unique `:reply-with`. The coordinator stores it in a `pending` table with the case id, the kind of request and a 4-second deadline. The reply carries the same value in `:in-reply-to`. Subscription notifications are matched the same way against the SUBSCRIBE's `:reply-with`. A reply after the deadline finds no entry and is ignored.

**What happens if an agent crashes in the middle of a case?**
The coordinator's TimeoutWatcher expires the request after 4 seconds. If the passenger agent does not answer EvaluateOptions, the coordinator falls back to the earliest arrival. If any other agent is missing, the case is ESCALATED with AGENT_UNAVAILABLE. S8 shows the DF variant.

**Why fipa-subscribe and not polling?**
Scans and cancellations happen at unknown times. With a subscription the tracking and routing agents push only real changes, as soon as they happen. Polling would cost messages and still be late.

**Why not Contract-Net?**
There is only one routing provider, so there is nothing to bid on. It would make sense with several couriers or carriers competing for the delivery; that is on the future-work slide.

**Why JSON and not FIPA-SL or JADE ontology classes?**
JSON is readable in the transcripts and the Sniffer, easy to validate, and enough for 4 agents. We still have our own ontology: the `type` field names a term, and `:ontology baggage-recovery-ontology` is checked on every message. A wrong language or ontology gets NOT-UNDERSTOOD.

**How does the passenger agent choose?**
It scores each acceptable option (lower is better): FASTEST = delay + connections; FEWEST_CONNECTIONS = 1000 × connections + delay; BALANCED = delay + 180 × connections. Delay is the number of minutes after the earliest arrival. Options above the passenger's connection limit are removed; if none is left it answers FAILURE NO_ACCEPTABLE_OPTION and the coordinator takes the earliest arrival (S6). Backup slide 20 has the numbers.

**Where does a re-plan start?**
The coordinator re-locates the bag first. If the bag is in the air, the tracking agent reports the next station and the time the bag will be available there, so routes start from there (YVR at 03:30 in S2), never from the original airport. The tracking agent also refuses a route that doesn't start where the bag is.

**Why at most 3 re-plans?**
So that repeated disruptions cannot loop forever. A fourth disruption means something unusual is going on, and a human takes over (ESCALATED, TOO_MANY_REPLANS).

**How is time handled?**
A simulated clock (SimClock) that stands still until every agent is registered in the DF, then runs at 120 simulated minutes per real second. Cancellations have a time from which they are known, so before that time no agent can see them. This makes every run repeatable.

**How did you test it?**
`./run-all.sh` runs SelfTest (route search, preference scores, state machine, request validation, baggage simulation) and all 8 scenarios, each on a fresh JADE platform. Every scenario file contains the expected outcome, and the launcher prints PASS or FAIL. Transcripts with full message contents are in `logs/`.

**What is the internal architecture of an agent? Is it BDI?**
No, it is the five-component architecture from Phase 1: communication handler, message interpreter, processing and decision, local knowledge, response generator. The first two are shared in BaseAgent. Behaviour is reactive (the cyclic Dispatcher) plus timed behaviours, and the coordinator's reasoning is the explicit case state machine.

**What changed from the design during implementation?**
Five new journal entries, D16–D20. The main one is D17: the passenger gets updates at milestones only, not for the coordinator's internal planning states, which gives exactly the 34 messages of the S1 sequence in the report. Others: our own small JSON parser so JADE is the only dependency, a simulated-time waker, and the scenario runner with expected outcomes.

**How would you connect real airline systems?**
Implement `BaggageRecordStore` and `FlightScheduleStore` against the real services. The agents use only these interfaces, so no agent code changes.

**Can agents run on different machines?**
Yes. They find each other only through the DF and communicate only by ACL, so they can be started in other containers. We run them in one main container for the demo.
