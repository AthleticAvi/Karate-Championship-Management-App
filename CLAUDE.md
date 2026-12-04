# Karate Championship Management

The system of record for a Kumite bout: fighters, the clock, every point and foul, and the result,
with the rules of the sport encoded.

This file is a router. Pick up context before anything else, and make no assumptions.

**Start with `context/workflow/README.md`.** It covers how to classify work, modes, how to look
things up, and where knowledge belongs. Generic how-to lives there. Project facts live in the domain
READMEs below.

**Told to work a milestone or a parent issue autonomously?** You are the orchestrator: read
`context/workflow/delivery/agent-runs/orchestrated.md` and follow it.

## Technologies

These technology folders of the workflow apply. Technology folders not named here do not apply.

- `context/workflow/languages/java/`
- `context/workflow/web-frameworks/spring-boot/`
- `context/workflow/databases/mongodb/`

## Route by domain

| Need | Read |
|------|------|
| Package map, layers, frozen violations, what is not built | `src/main/java/com/management/README.md` |
| API, response contract, wire formats | `src/main/java/com/management/web/README.md` |
| Correlation IDs, request logging | `src/main/java/com/management/filters/README.md` |
| Errors and status codes | `[errors]` in `src/main/java/com/management/web/README.md` |
| Authentication, roles, the first Admin | `src/main/java/com/management/security/README.md` |
| Game rules: status matrix, warnings, the fold, the clock | `src/main/java/com/management/kumitegame/domain/README.md` |
| Scoring across aggregates, concurrency | `src/main/java/com/management/kumitegame/service/README.md` |
| Domain types, vocabulary, statuses, stored data | `src/main/java/com/management/kumitegame/domain/README.md` |
| Rule values and configuration | `src/main/java/com/management/config/README.md` |
| Domain type apart from its stored document, the pattern to follow | `src/main/java/com/management/referee/README.md` |
| Athletes, and refusing to delete one a game names | `src/main/java/com/management/athlete/README.md` |
| MongoDB setup | `src/main/java/com/management/kumitegame/data/README.md` |
| Test suites and layout | `src/test/java/com/management/README.md` |
| Quality gates, baselines, hooks, MCP | `config/README.md` |
| Contributor rules | `CONTRIBUTING.md` |
| Business rules and where they come from | `[source]` in `src/main/java/com/management/kumitegame/domain/README.md` |

Files use `## [tag] Title` sections and a generated `## Index`. Grep the tag and read that section:
`grep -n "^## \[" <file>`.

## Layers

One package per feature, `kumitegame`, `athlete`, `referee` and `account`, each split by layer.

| Responsibility | Packages |
|-----------|----------|
| Gateways | `<feature>.web`, shared `web`, `filters`, `security` |
| Business | `<feature>.service`, `<feature>.domain`, shared `service`, `domain` |
| Data | `<feature>.data`, shared `data` |
| Wiring | `config`, `KumiteGameStarter` |

`Controller -> Service -> Repository -> MongoDB`. Four aggregates, **KumiteGame**, **Athlete**,
**Referee** and **Account**. `kumitegame` may use `athlete` and `referee`; no other feature uses
another. Services depend one way: `KumiteGameService -> AthleteService, RefereeService`.
`ArchitectureTest` enforces this.

## Stack

Java **25** everywhere (`pom.xml`, `.java-version`, local JDK, CI). Enforcer fails any other JDK. Spring Boot **4.1.2**, Spring Security 7, Maven, embedded Tomcat.
Jackson 3, JUnit 6, Testcontainers 2, MongoDB driver 5.8. MongoDB 8.0 in Docker, a one-member replica set. springdoc
3.2 for the API description, which brings Jackson 2 beside Jackson 3. The frontend lives in its own
repo, `AthleticAvi/Karate-Championship-Management-UI`; this app serves its build: see `[ui]` in
`src/main/java/com/management/web/README.md`.
Node **24.2** or later, for the context checks only: below it they can exit 0 without checking.
`.node-version` holds the major for CI, which takes its latest release.

## Commands

MongoDB must be running in Docker to start the application. Docker must be running for `mvn verify`.

```
mvn spring-boot:run                  run the application
mvn verify                           GATE: every Java check and both test suites
mvn test                             fast suite only, no integration tests
mvn test -Dtest=ClassName#method     one unit or slice test
mvn verify -Dit.test=ClassName       one integration test, after the fast suite
mvn spotless:apply                   fix formatting
node context/tools/index.ts          regenerate indexes after editing docs
node context/tools/index.ts --check  GATE: fail on a stale index or a structure problem
node context/tools/terms.ts          GATE: fail on a project or stack term in the workflow
```

THE GATE is the three lines marked GATE: `mvn verify` plus the two context checks. CI runs each.
Where the workflow says one command is the gate, it means these three here.
Run the `node` commands from the repo root.

## Hard rules

1. **Reuse first, framework first.** If Spring Boot or the JDK already does it, use it. A
   hand-rolled equivalent is rejected regardless of quality. See `[reuse]` in
   `context/workflow/design/principles.md`.
2. **Every finding goes to the engineer**, not to a file and not to the tracker. Bugs, missing
   features, refactors, enhancements: surface them and stop. The engineer decides on an issue.
3. **No session artefacts.** No plan, handoff, next-session prompt or notes files. Anything that
   outlives a session is a GitHub issue. Markdown is for domain READMEs, `context/workflow/` and
   root docs only.
4. **Architecture and scope decisions are made by the engineer**, outside Claude Code. Implement
   the decision; do not make it.
5. **One thing at a time**, confirmed working and signed off before the next starts.
6. **Design deliberately.** Answer the design check in `context/workflow/delivery/planning.md`.
   SOLID, KISS, reuse and patterns are in `context/workflow/design/`.
7. **Gateways, business and data never mix.** See `context/workflow/design/layers.md`.
8. **`context/workflow/` stays generic:** project agnostic everywhere, and stack agnostic outside
   its technology folders. `context/tools/terms.ts` checks for known terms. Generic edits here
   are fine: run `index.ts` and keep `terms.ts` passing. The engineer runs harvest and sync from
   the library. Never hand-copy workflow files, and never edit `base` in `context/workflow.json`
   by hand.
9. **Record knowledge last.** Before every PR, ask what a future agent would not know.

**Exception for orchestrated runs** (`context/workflow/delivery/agent-runs/orchestrated.md`), granted
by the engineer, for that run only:

- Rule 2: findings go to the run issue, the engineer's review point for the run.
- Rule 5: the engineer's instruction to run is the sign-off to merge each PR that passes the merge
  gate, and to start the next issue.
- Rule 4 still holds. An agent never makes an architecture or scope decision. When the work needs
  one, it opens a draft PR with the options and its recommendation, and records it in the run
  issue. The orchestrator leaves that PR unmerged and carries on with issues that do not depend
  on it.

## Never

- Hardcode durations, point thresholds or rule values. All come from config.
- Expose domain models through the API. Always use DTOs.
- Put business logic in a controller.
- Reintroduce a service cycle, a `@Lazy` injection, or a second stored copy of a fighter.
- Start a new feature until the current one is built, tested and signed off.
