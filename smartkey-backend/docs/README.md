# SmartKey documentation index

The project overview is the [root README](../../README.md). This page lists the other documents, what each one is, and who it is for. Languages: most files are English; the master plan, the MQTT contract, the performance report and the firmware and real-board test READMEs (`firmware/README.md`, `tests/hil/`) are in Romanian.

Where two documents disagree, the source code and the tests win. The master plan and the functionality list (`SmartKey_Lista_functionalitati_v4.docx`) win over older notes.

## Start here

| Document | What it is | For |
|---|---|---|
| [../../README.md](../../README.md) | overview, architecture, how to run, tests, security, known limits, status | everyone |
| [SMARTKEY_MASTER_PLAN.md](SMARTKEY_MASTER_PLAN.md) | the plan: flow, rules that must hold, stack, modules, firmware requirements, MQTT contract (Romanian) | developers, reviewers |
| [SmartKey_Lista_functionalitati_v4.docx](SmartKey_Lista_functionalitati_v4.docx) | the original list of functionalities with codes and priorities (P0, P1, P1*, P2) | reviewers, the author |

## Contracts and reference

| Document | What it is | For |
|---|---|---|
| [mqtt-protocol.md](mqtt-protocol.md) | topics, message formats, delivery rules, `SYNC_CODES`, `TIME`, events (Romanian); the source of truth for the box and the backend | firmware and backend developers |
| [api.md](api.md) | REST API notes: OpenAPI exposure, endpoints, error format | frontend and backend developers |
| [messaging.md](messaging.md) | guest messages D1–D9: outbox, scheduling, encryption, retries, limits | backend developers, operators |
| [public-website.md](public-website.md) | the public guest website and its API, local setup, boundaries | frontend developers |

## Firmware and hardware

| Document | What it is | For |
|---|---|---|
| [firmware/FIRMWARE.md](firmware/FIRMWARE.md) | firmware design by stage, offline codes, journal, power monitoring, status and known limits | firmware developers |
| [../../firmware/README.md](../../firmware/README.md) | firmware folder layout, build commands, serial configuration, design decisions | firmware developers |
| [../../firmware/POWER_CALIBRATION.md](../../firmware/POWER_CALIBRATION.md) | calibrating and checking the voltage measurement | whoever builds the box |
| [hardware/HARDWARE.md](hardware/HARDWARE.md) | pin map, lock and relay measurements, voltage measurement steps | whoever builds the box |
| [hardware/WIRING.md](hardware/WIRING.md) | full wiring of the prototype and safety rules | whoever builds the box |
| [../../tests/hil/README.md](../../tests/hil/README.md) | tests that run on the real board with pytest, the separate test stack | developers with a board |
| [../../tests/hil/MANUAL_ROUND.md](../../tests/hil/MANUAL_ROUND.md) | the manual round for what no automated test can check | the project owner |

## Operations

| Document | What it is | For |
|---|---|---|
| [runbook-production.md](runbook-production.md) | running the production stack: health, backups, restore, secret rotation | operators |
| [../deploy/README.md](../deploy/README.md) | installing the production stack (Compose, Caddy, broker, lab certificates) | operators |
| [../perf/README.md](../perf/README.md) | how to repeat the performance measurements | developers |
| [performance-report.md](performance-report.md) | measured results of the keyset pagination and load tests (Romanian) | reviewers |
| [SECURITY.md](SECURITY.md) | security model in short and how to report a problem | everyone |
| [assign-legacy-cabins.sql.example](assign-legacy-cabins.sql.example) | example SQL to assign old cabins to an owner; review before use | operators |

## Development notes (`development/`)

These files are working notes kept while the project was built. They are detailed, long and dated, so read the date at the top of each one.

| Document | What it is | For |
|---|---|---|
| [development/AI_CONTEXT.md](development/AI_CONTEXT.md) | entry point for an AI assistant: reading order and rules | AI assistants |
| [development/PROJECT_CONTEXT.md](development/PROJECT_CONTEXT.md) | short project context | new developers |
| [development/ARCHITECTURE.md](development/ARCHITECTURE.md) | how the current system works, module by module | developers |
| [development/CURRENT_STATE.md](development/CURRENT_STATE.md) | status of every area with a status legend (dated snapshot) | developers, reviewers |
| [development/FEATURE_AUDIT.md](development/FEATURE_AUDIT.md) | requirement-by-requirement audit against the functionality list (19 Nov 2026) | reviewers |
| [development/MASTER_ROADMAP.md](development/MASTER_ROADMAP.md) | long-term plan, phases, decisions | developers |
| [development/NEXT_TASKS.md](development/NEXT_TASKS.md) | short list of remaining work | developers |
| [development/IMPLEMENTATION_LOG.md](development/IMPLEMENTATION_LOG.md) | decisions and results per step | developers |
| [development/SESSION_HANDOFF.md](development/SESSION_HANDOFF.md) | summary of the latest work sessions (dated entries) | developers |
| [development/DEVELOPMENT_RULES.md](development/DEVELOPMENT_RULES.md) | working rules of the project (Git, tests, secrets, statuses) | contributors |
| [development/README_OWNER_NOTES.md](development/README_OWNER_NOTES.md) | README sections the owner should rewrite and open questions | the project owner |

## Outdated or overlapping documents

- [../CODEX_HANDOFF_SMARTKEY.md](../CODEX_HANDOFF_SMARTKEY.md) is a transfer note from 12 November 2026, marked as superseded in its first lines. Kept as history.
- `development/CURRENT_STATE.md`, `SESSION_HANDOFF.md`, `NEXT_TASKS.md` and `IMPLEMENTATION_LOG.md` overlap on purpose (state, latest work, open tasks, decisions). When they differ, the newest dated entry and the code are right.
- `hardware/HARDWARE.md` has a status table that is older than `firmware/FIRMWARE.md`; for what was checked on the board, read the status table in `firmware/FIRMWARE.md`.
- `../AGENTS.md` and `../frontend/AGENTS.md` are instructions for AI coding assistants, not project documentation.
