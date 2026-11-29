# Application

## Index

- [purpose] Purpose
- [layers] Layers
- [aggregates] Aggregates
- [boundaries] Layer boundaries
- [not-built] Not built yet

## [purpose] Purpose

The system of record for a Kumite game: athletes, the clock, every score and penalty, and the
result. This README maps the packages. Each shared package has its own README, and each layer has
one in `kumitegame` that covers that layer in every feature.

## [layers] Layers

The code is grouped by feature, `kumitegame`, `athlete`, `referee` and `account`, and each feature is
split by layer. Shared code sits in its own top-level packages.

| Responsibility | Packages | Job |
|---|---|---|
| Gateways | `<feature>.web`, `web`, `filters`, `security` | HTTP in and out. Translate, then delegate |
| Business | `<feature>.service`, `<feature>.rules`, `<feature>.domain` | Orchestration, the suggested result, rules, domain types |
| Data | `<feature>.data` | MongoDB access, the stored documents and their mappers |
| Wiring | `config`, `KumiteGameStarter` | Typed settings and application start |

| Package | Holds | README |
|---|---|---|
| `<feature>.web` | The feature's controller, request and response records, and mapper | `web/README.md` |
| `web` | What every feature's API shares: version prefix, role table, CORS, API description, `GlobalExceptionHandler` | `web/README.md` |
| `<feature>.service` | Services, the reads they compose, and the exception types that carry those reads | `kumitegame/service/README.md` |
| `<feature>.rules` | The suggested-result chain, Spring beans behind a port the domain owns | `kumitegame/rules/README.md` |
| `<feature>.domain` | Domain types, the vocabulary, the game's rules, and the exception types that carry them | `kumitegame/domain/README.md` |
| `<feature>.data` | Repositories, stored documents and their mappers | `kumitegame/data/README.md` |
| `athlete` | The athlete aggregate | `athlete/README.md` |
| `referee` | The referee aggregate, and the domain, document and mapper split every feature follows | `referee/README.md` |
| `service`, `domain`, `data` | What every named identity shares, such as an athlete or a referee: the service steps, the exceptions, the stored base and repository | `service/README.md`, `domain/README.md`, `data/README.md` |
| `filters`, `security`, `config` | Shared, each with its own README | |

The game's rules sit in `kumitegame.domain`: the aggregate refuses what is impossible, and a
rule class per warning reads the game's settings. The suggested result is a chain of beans in
`kumitegame.rules`, so adding a step adds a class. The domain owns the question, `ResultRules`, and
each game is built with the bean, so its fold includes the suggestion and the domain never depends
on the rules.

`[package-layout]` in `context/workflow/web-frameworks/spring-boot/standards/standards.md` names
`web`, `domain` and `data` only. `service` is kept as a layer of its own, because the Spring Boot
layer contract does not let domain code call persistence, and the services do. `rules` is kept too:
its steps are beans, and the domain holds no Spring type.

Flow: `Filter -> Security -> Controller -> Service -> Repository -> MongoDB`. There are no outbound
gateways yet.

`KumiteGameStarter` sits at the root of the package tree. Component scanning, repository discovery
and test slice configuration all derive from its location, so no `scanBasePackages` or
`@EnableMongoRepositories` arguments are needed.

## [aggregates] Aggregates

Four aggregate roots, one per feature: **KumiteGame** in `kumitegame`, **Athlete** in `athlete`,
**Referee** in `referee`, **Account** in `account`. Each has a controller, service and repository.
Nothing ties an account to a game, except the name of the account that recorded each entry.

A game holds athlete and referee **ids**, in its assignment entries. Names are looked up when the
game is read, never copied: one fact, one owner. Scores and penalties live on the game alone, so
every action is one write to one document.

`kumitegame` may use `athlete` and `referee`; no other feature uses another, and `ArchitectureTest`
enforces it. Refusing to delete an athlete or referee a game names needs the games, so the athlete
and referee services each own an interface, `AthleteReferences` and `RefereeReferences`, and
`kumitegame.service.GameReferences` implements both: the dependency is inverted, not reversed.

## [boundaries] Layer boundaries

`src/test/java/com/management/architecture/ArchitectureTest.java` enforces the layers inside
`mvn verify`. Every rule is strict: no rule is frozen and `config/archunit/frozen` holds no
violation. A rule the code cannot yet pass may be frozen there, its known violations tolerated and
new ones failing the build.

Every feature's `domain` holds no Spring Data type: each feature stores a document of its own,
mapped in its `data` package. See `[pattern]` in `referee/README.md`.

The store only changes on purpose. A fixed violation fails the build until you run
`mvn test -Dtest=ArchitectureTest -Darchunit.freeze.store.default.allowStoreUpdate=true` and commit
the store.

Documentation types from the API description library appear only in a web package, and there only
in a controller, a record or a bean, never in a mapper, a validator or a helper: a strict rule,
`documentationTypes_stayInTheGateways`. Spring Security types stay in `security`, the
controllers and the shared `web` the same way.

The cycle rule gives each layer of each feature a slice, such as `kumitegame.domain`, and each shared
package one. No cycle is accepted. A feature is any top-level package split into layers, so a new
one falls under the feature rule without editing the test.

An exception type sits in its feature, beside the types it carries. That is `domain`, unless it
carries a read the service composes, in which case it is `service`. The bases shared by athletes and
referees sit in the shared `domain`. `GlobalExceptionHandler`, the gateway, sits in `web`.

In a `web` package only a controller depends on a service bean or port: every other class uses a
`service` package only for its carriers, a strict rule, `nonControllerWebClasses_useOnlyServiceCarriers`.
`kumitegame.domain` never depends on `athlete` or `referee`: a strict rule. A game meets the athletes and referees it names only in the reads the service composes, and the cycle
rule keeps a type that holds such a read out of `domain`.

The shared `service`, `domain` and `data` packages are one level deep, so the cycle rule gives each
one slice and the feature rule does not see them as a feature: both `athlete` and `referee` may use
them. The layer rules still cover them, because a pattern such as `com.management..data..` matches
`com.management.data`.

## [not-built] Not built yet

- **Push to screens:** a screen reads the game after each action. No WebSocket or Server-Sent Events.
- **Frontend:** not started.
- **Tags on lists:** a list answers in full every time, with no `ETag` and no 304. Only one game's
  views are tagged: see `[conditional-reads]` in `web/README.md`.
