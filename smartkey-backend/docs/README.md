# SmartKey documentation index

The project overview is the [root README](../../README.md). This page lists the other documents, what each one is, and who it is for. Languages: most files are English; the MQTT contract, the performance report and the firmware and real-board test READMEs (`firmware/README.md`, `tests/hil/`) are in Romanian.

Where two documents disagree, the source code and the tests win.

## Start here

| Document | What it is | For |
|---|---|---|
| [../../README.md](../../README.md) | overview, features, architecture, hardware, how to run, tests, security, status and known limits | everyone |
| [running-locally.md](running-locally.md) | the full steps to run the database, backend, frontend, simulator, firmware and tests | developers |
| [architecture.md](architecture.md) | diagrams drawn from the code: system, data model, reservation states, key box mode, opening with a code, check-in and check-out, offline mode | everyone |
| [backend-modules.md](backend-modules.md) | how the backend works, module by module: boundaries, device channel rules, scheduled jobs, provisioning, production layout | developers |
| [uml/README.md](uml/README.md) | the UML design diagrams from the start of the project (Romanian), with a table of what still matches the code | everyone |
| [presentation/SmartKey_Prezentare.pdf](presentation/SmartKey_Prezentare.pdf) | the project presentation from the start of the semester (Romanian); design documentation that may differ from the current code | everyone |

## Contracts and reference

| Document | What it is | For |
|---|---|---|
| [mqtt-protocol.md](mqtt-protocol.md) | topics, message formats, delivery rules, `SYNC_CODES`, `TIME`, events (Romanian); the source of truth for the box and the backend | firmware and backend developers |
| [api.md](api.md) | REST API notes: OpenAPI exposure, endpoints, error format, the public website routes | frontend and backend developers |
| [messaging.md](messaging.md) | guest messages: outbox, scheduling, encryption, retries, limits | backend developers, operators |

## Firmware and hardware

| Document | What it is | For |
|---|---|---|
| [../../firmware/README.md](../../firmware/README.md) | firmware folder layout, build commands, serial configuration, design decisions (Romanian) | firmware developers |
| [firmware/FIRMWARE.md](firmware/FIRMWARE.md) | detailed firmware notes: tasks, state machine, serial console, offline codes and PBKDF2 speed, clock sources, limits | firmware developers |
| [firmware/BOARD_VERIFICATION.md](firmware/BOARD_VERIFICATION.md) | what was checked on the real board, what exists only in tests or with the simulator, what is not built | everyone |
| [../../firmware/POWER_CALIBRATION.md](../../firmware/POWER_CALIBRATION.md) | calibrating and checking the voltage measurement (Romanian) | whoever builds the box |
| [../../tests/hil/README.md](../../tests/hil/README.md) | tests that run on the real board with pytest, the separate test stack (Romanian) | developers with a board |
| [../../tests/hil/MANUAL_ROUND.md](../../tests/hil/MANUAL_ROUND.md) | the manual round for what no automated test can check (Romanian) | whoever tests the box |

The hardware summary (components, power chain) is in the root README, section "Hardware". The detailed hardware documentation is added after the final assembly.

## Operations

| Document | What it is | For |
|---|---|---|
| [runbook-production.md](runbook-production.md) | running the production stack: health, backups, restore, secret rotation | operators |
| [../deploy/README.md](../deploy/README.md) | installing the production stack (Compose, Caddy, broker, lab certificates) | operators |
| [../perf/README.md](../perf/README.md) | how to repeat the performance measurements | developers |
| [performance-report.md](performance-report.md) | measured results of the keyset pagination and load tests (Romanian) | reviewers |
| [../../SECURITY.md](../../SECURITY.md) | security model in short and how to report a problem | everyone |
| [assign-legacy-cabins.sql.example](assign-legacy-cabins.sql.example) | example SQL to assign old cabins to an owner; review before use | operators |

## Images

| Document | What it is | For |
|---|---|---|
| [images/README.md](images/README.md) | the screenshot gallery, how to regenerate the screenshots, and the hardware photos still to be added | the author |

## Not in this repository

Some documents used while building the project are the author's internal working documents and are not published here: the master plan, the functionality list with priorities, the detailed hardware notes (added after the final assembly) and the development journal (current state, roadmap, task lists, session notes). Some of them may still appear in the Git history, which was not rewritten. The facts that matter from them are in the root README, in this folder and in the firmware README.
