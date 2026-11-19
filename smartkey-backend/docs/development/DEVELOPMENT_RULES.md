# SmartKey – development rules

Binding rules from the user. They apply to every task unless the user explicitly says otherwise for that task.

## 1. Absolute Git ban

- Claude must **never** execute any Git command. This includes read-only commands (`git status`, `git diff`, `git log`, `git show`, `git branch`, `git remote`, `git ls-files`) and every state-changing command (`add`, `commit`, `push`, `pull`, `fetch`, `checkout`, `switch`, `reset`, `revert`, `merge`, `rebase`, `stash`, `restore`, `clean`, …).
- No indirect Git use through scripts, IDE tasks or other tools.
- The user handles all Git operations. Claude may suggest a commit message or list files to include, nothing more.
- This ban overrides the older `AGENTS.md`, which allowed read-only Git on explicit request.

## 2. Files and data

- Inspect a file (read its current content) before editing it; the working tree contains the user's uncommitted work.
- Never delete, rename, move or overwrite project files without explicit permission. Do not revert other people's changes.
- Never edit a Flyway migration that may already be applied. Add a new migration (`V31__…` is the next number).
- Do not modify `.gitignore`, `docker-compose.yml`, `.env` files or local configuration unless the task requires it and the user agrees.
- Never put passwords, tokens, keys, PINs or other secrets in code, tests, logs, documentation or commits. Test-only values stay in test files and are clearly marked as such.
- Never use the persistent development databases (Docker Compose PostgreSQL on port 5433, manual database on port 5434) for tests. Keep `SMARTKEY_TEST_DB_URL` unset so `PostgresTestBase` starts an isolated PostgreSQL 16 Testcontainer.
- Do not stop or remove the user's containers (`smartkey-postgres`, `smartkey-manual-postgres`, `smartkey-mosquitto`). Throwaway containers created for a check must be removed afterwards.

## 3. Architecture and code quality

- Object-oriented design and SOLID where they genuinely help; no layers, interfaces, factories or patterns added only for show.
- Keep the modular monolith: respect package boundaries (`access`, `auth`, `cabin`, `calendar`, `device`, `ical`, `messaging`, `owner`, `payment`, `pricing`, `property`, `reservation`, `security`, `shared`, `simulator`, `demo`). Cross-module calls go through the existing gateway interfaces and Spring events.
- Simple, readable code a computer-engineering student can follow; descriptive names; focused methods; no premature optimisation.
- Comments: English, lowercase, no space after `//`, short and only when they add context. Example: `//validate device state`. The rule applies to comments only, not to identifiers or user-facing text.
- Follow the existing style of the surrounding code (JdbcTemplate or JPA as the module already does, `ProblemDetail` errors, constructor injection).
- Do not introduce new dependencies without a clear justification and the user's agreement.

## 4. Contracts

- Do not change public REST APIs, response shapes, MQTT topics or payloads without a justified requirement. Additive, backward-compatible changes still need tests and a note in the docs.
- The MQTT contract lives in `docs/mqtt-protocol.md`; a contract change is made there first.
- Security behaviour must never be weakened to make a test or build pass.

## 5. Workflow for every task

1. Understand the requirement and its priority.
2. Inspect the existing implementation and the related tests.
3. Identify affected modules, migrations, endpoints and dependencies.
4. Explain the approach before significant changes (the user may authorise implementation directly for a task).
5. Implement only what is needed; preserve existing behaviour.
6. Add or update meaningful tests (behaviour, negative cases, isolation, persistence) – never weaken or delete tests to get a green build.
7. Run the relevant tests, then the wider suite when the change is broad.
8. Report modified files, commands, exact results, what was not verified, and remaining limitations.
9. Update the documents in `docs/development/` as described in `AI_CONTEXT.md`.

## 6. Builds and verification

- Run one Maven build at a time; never start Docker builds in parallel; check for a running process before starting another.
- If a build seems stuck, inspect its log and process first; do not kill a process that is still progressing.
- Distinguish environment problems (Docker unavailable, host sleep, frozen JVM) from code defects, with evidence.
- Never claim success without having run the check. A local run is not a GitHub Actions run.
- Status words used in reports: IMPLEMENTED, TESTED LOCALLY, VERIFIED END-TO-END, PARTIALLY IMPLEMENTED, NOT VERIFIED, BLOCKED, PLANNED.

## 7. Scope

- Do not add features or refactor beyond the task. Note unrelated problems for `NEXT_TASKS.md` instead of fixing them silently.
- When documentation, code and an earlier AI patch disagree, present the difference and let the user decide.
