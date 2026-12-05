# Multi-Agent Baggage Recovery System

SENG 696 – Agent-Based Software Engineering · Mahsa Sajadpour · Fall 2026

A JADE (FIPA-compliant) multi-agent system that coordinates the recovery of mishandled airline
baggage. Four agents locate a bag, find recovery routes, let the passenger's agent choose by the
passenger's preferences, rush-tag the bag onto the route, follow it to delivery and re-plan when a
flight is cancelled.

| Part | What | Where |
|---|---|---|
| 1 | System specification and MaSE analysis/design | Phase 1 report |
| 2 | Detailed development document | [PDF](docs/Phase2_Report_Baggage_Recovery_MAS.pdf) · [Word](docs/Phase2_Report_Baggage_Recovery_MAS.docx) · [diagrams](docs/diagrams/) |
| 3 | **Code and demo** | this repository: `src/`, `data/`, `scenarios/` |
| opt. | Design journal | [DESIGN_JOURNAL.md](DESIGN_JOURNAL.md) |
| demo | Demo script and Q&A preparation | [docs/DEMO_AND_QA.md](docs/DEMO_AND_QA.md) |

## Install and run

**Requirements:** Java 17 or newer (`java -version`). Nothing else: JADE (`lib/jade.jar`, LGPL) is
included in this package, and there is no other dependency.

**macOS / Linux** (in a terminal, inside this folder):

```bash
chmod +x build.sh run.sh run-all.sh   # only needed once, if the scripts are not executable
./build.sh                            # compiles src/ into out/ (a few seconds)
./run.sh S1                           # main scenario: report -> plan -> flight -> delivery (about 10 s)
./run.sh S1 --gui                     # the same with the JADE RMA: Tools > Start Sniffer, add the agents, press ENTER
./run-all.sh                          # self-test + all 8 scenarios, each checked against its expected outcome
```

**Windows:** `build.bat`, then `run.bat S1` (same options as `run.sh`).

**IntelliJ IDEA:** File › Open › this folder (it is a Maven project that uses `lib/jade.jar`, so
nothing is downloaded). Create an *Application* run configuration: main class `brs.Main`,
program arguments `S1` (or `S1 --gui`), working directory = this folder.

**Without the scripts** (any OS; use `;` instead of `:` on Windows):

```bash
javac --release 17 -encoding UTF-8 -cp lib/jade.jar -d out $(find src/main/java -name '*.java')
java -cp lib/jade.jar:out brs.Main S1
```

What you should see: one numbered line per ACL message, `>> PASSENGER ...` lines with what the
passenger sees, and at the end a summary with `-> PASS`. `run-all.sh` ends with
"All scenarios passed".

If `lib/jade.jar` is missing, `build.sh` tries to download JADE 4.6.0; if that fails, copy
`jade.jar` (any JADE 4.x, folder `lib/` of the JADE distribution) to `lib/jade.jar`.

### Options

```
./run.sh S2 --verbose        print the JSON content of every message
./run.sh S1 --gui            start the JADE RMA; open Tools > Start Sniffer, add the agents, press ENTER
./run.sh S1 S2 S5            several passengers on one platform at the same time
./run.sh S1 --speed 60       slower simulated clock (default 120 simulated minutes per real second)
./run.sh S1 --port 1200      other JADE port if 1099 is taken
```

Every run writes the full transcript with message contents to `logs/<scenario>-transcript.log`.

## Scenarios

| Id | Scenario | What it shows | Expected result |
|---|---|---|---|
| S1 | Main recovery (UC 8.1) | C1–C9; passenger prefers fewest connections and picks the non-stop XA846; status query in flight | DELIVERED, 34 messages as in report Fig. 23 |
| S2 | Disruption (UC 8.2) | plan XA850+XA1205 via YVR; XA1205 cancelled at 23:00 while the bag is airborne; re-plan from YVR | DELIVERED with plan v2 (XA1207) |
| S3 | Unknown bag | tracking agent has no record | FAILED, BAGGAGE_NOT_FOUND |
| S4 | No feasible route | bag in KEF after the last departure | ESCALATED, NO_FEASIBLE_ROUTE |
| S5 | Already at destination | bag is in YYC | DELIVERED, local delivery (NO_ROUTING_NEEDED) |
| S6 | Passenger constraint unmet | passenger accepts only non-stop routes, none exists | DELIVERED, COORDINATOR_FALLBACK |
| S7 | Invalid request | report without bag tag | REFUSE, INVALID_REQUEST |
| S8 | Routing Agent missing | fault injection: agent not started, DF search empty | ESCALATED, AGENT_UNAVAILABLE |

## Architecture (design → code)

| Design element (Phase 2 report) | Code |
|---|---|
| BaseAgent: communication handler + message interpreter (Fig. 4) | `brs.common.BaseAgent` (DF register/search, `Dispatcher` CyclicBehaviour, NOT-UNDERSTOOD) |
| Response generator, ACL conventions (Table 27) | `brs.common.Acl`, `brs.common.Ontology` |
| Passenger Agent (Fig. 6) | `brs.agents.passenger.PassengerAgent`, `PreferenceEvaluator` |
| Recovery Coordinator Agent (Fig. 9) | `brs.agents.coordinator.RecoveryCoordinatorAgent` (`pending`, `subscriptions`, `TimeoutWatcher`) |
| Case state machine (Fig. 17) | `brs.agents.coordinator.RecoveryCase.transition()` |
| Baggage Tracking Agent (Fig. 12) | `brs.agents.tracking.BaggageTrackingAgent` (`ScanMonitor`), `BaggageRecordStore` |
| Routing Agent (Fig. 15) | `brs.agents.routing.RoutingAgent` (`FlightStatusMonitor`), `RouteFinder`, `FlightScheduleStore` |
| Data definitions (Tables 18–22) | `brs.model.*` (Java records, JSON encoding) |
| Simulated data sources and clock (Sec. 4.6) | `brs.sim.SimulatedWorld`, `BaggageHandlingSimulator`, `SimClock`, `data/*.json` |
| Scenario scripts (Table 25) | `scenarios/S*.json`, `brs.Main` (ScenarioRunner) |

```
src/main/java/brs/
├── Main.java                  launcher: JADE main container, agents, clock, result check
├── SelfTest.java              checks of route finding, preference scoring, state machine
├── common/                    BaseAgent, Acl, Ontology, Json/JsonObj, MessageLog, SimWakerBehaviour
├── model/                     ontology concepts (BaggageStatus, RouteOption, RecoveryPlan, ...)
├── sim/                       SimulatedWorld, BaggageHandlingSimulator, SimClock, Scenario
└── agents/
    ├── passenger/             PassengerAgent, PreferenceEvaluator
    ├── coordinator/           RecoveryCoordinatorAgent, RecoveryCase
    ├── tracking/              BaggageTrackingAgent, BaggageRecordStore
    └── routing/               RoutingAgent, RouteFinder, FlightScheduleStore
```

## The four agents

| Agent | DF service | Conversations | Main behaviours |
|---|---|---|---|
| Passenger Agent | passenger-assistance | C1, C2, C3 initiator; C6 responder | Dispatcher; SimWaker (report, status queries) |
| Recovery Coordinator Agent | recovery-coordination | C1, C2, C3 responder; C4–C9 initiator | Dispatcher; TimeoutWatcher |
| Baggage Tracking Agent | baggage-tracking | C4, C7, C8 responder | Dispatcher; ScanMonitor |
| Routing Agent | route-planning | C5, C9 responder | Dispatcher; FlightStatusMonitor |

All messages use `:language JSON`, `:ontology baggage-recovery-ontology` and the FIPA protocols
fipa-request (C1, C5, C6, C7), fipa-query (C3, C4) and fipa-subscribe (C2, C8, C9).
