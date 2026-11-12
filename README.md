# Multi-Agent Baggage Recovery System – Part 2: Detailed Development Document

SENG 696 – Agent-Based Software Engineering · Mahsa Sajadpour · Fall 2026

This repository contains **Part 2** of the project: the detailed development document for a JADE
(FIPA-compliant) multi-agent system that coordinates the recovery of mishandled airline baggage.
The project code and the demo are Part 3 and will be added later.

## Start here

| What | Where |
|---|---|
| 📄 **Part 2 report** | [PDF](docs/Phase2_Report_Baggage_Recovery_MAS.pdf) · [Word](docs/Phase2_Report_Baggage_Recovery_MAS.docx) |
| 📓 **Design journal** | [DESIGN_JOURNAL.md](DESIGN_JOURNAL.md) |
| 🖼️ **Diagrams** (all report figures) | [`docs/diagrams/`](docs/diagrams/) |

## What the report covers

| Course requirement (Part 2) | Report section |
|---|---|
| Use case definitions for all participating agents | 3.1–3.4 |
| Detailed class diagram and message sequence chart for each agent | 3.1–3.4, 3.6, 5.6 |
| Interactions and protocols (FIPA-ACL: fipa-request, fipa-query, fipa-subscribe) | 2.4, 3.6, 5 |
| Data specification (E-R diagram, data definitions, information sharing) | 4 |
| Agent, services and acquaintance models; deployment (MaSE D1–D4) | 2, 3 |
| Journal of important design decisions (optional) | 7 and `DESIGN_JOURNAL.md` |

## The four agents

| Agent | Role (Phase 1) | Main services |
|---|---|---|
| Passenger Agent | Passenger Assistance | submit recovery request, follow case, request status, evaluate route options against passenger preferences |
| Recovery Coordinator Agent | Recovery Management | open case, locate bag, plan and assign route, monitor, re-plan on disruption, report status |
| Baggage Tracking Agent | Baggage Tracking | locate bag, rush-tag bag onto route, report scan events |
| Routing Agent (Flight/Routing Agent) | Route Planning | find and compare recovery routes, monitor the selected route, detect flight cancellations |

The agents interact in nine conversations (C1–C9) and find each other through the JADE Directory
Facilitator. All messages use `:language JSON` and `:ontology baggage-recovery-ontology`.
