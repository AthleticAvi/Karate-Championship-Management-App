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
| `<feature>.web` | The feature's controller, request and response records, mapper, and the handler for its own conflict | `web/README.md` |
| `web` | What every feature's API shares: version prefix, resource paths, role table, CORS, API description, `GlobalExceptionHandler` | `web/README.md` |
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
on the rules: a strict rule, `featureLayers_useOnlyWhatTheirMayCallAllows`.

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

`kumitegame` may use `athlete` and `referee`; no other feature uses another: a strict rule,
`featureLayers_useOnlyWhatTheirMayCallAllows`. Refusing to delete an athlete or referee a game names needs the games, so the athlete
and referee services each own an interface, `AthleteReferences` and `RefereeReferences`, and
`kumitegame.service.GameReferences` implements both: the dependency is inverted, not reversed.

## [boundaries] Layer boundaries

`src/test/java/com/management/architecture/ArchitectureTest.java` enforces the layers inside
`mvn verify`. Every rule is strict: no rule is frozen and `config/archunit/frozen` holds no
violation. A rule the code cannot yet pass may be frozen there, its known violations tolerated and
new ones failing the build.

**The matrix is an allowlist.** Each row is the `[may-call]` of that layer's README, and a layer
uses nothing else in this application. The framework and the JDK are not rows: the rules below say
where their types may go. `kumitegame` is the one feature that may use another, `athlete` and
`referee`, the identities a game names.

| Layer | May use | Rule |
|---|---|---|
| A feature's `web` | Its own `service` and `domain`, the `domain` of each feature it may use, the shared `domain` and `web`, `config` | `featureLayers_useOnlyWhatTheirMayCallAllows` |
| A feature's `service` | Its own `data`, `rules` and `domain`, the `service` and `domain` of each feature it may use, the shared `service`, `domain` and `data`, `config` | `featureLayers_useOnlyWhatTheirMayCallAllows` |
| A feature's `rules` | Its own `domain` | `featureLayers_useOnlyWhatTheirMayCallAllows` |
| A feature's `domain` | The shared `domain` | `featureLayers_useOnlyWhatTheirMayCallAllows` |
| A feature's `data` | Its own `domain`, the shared `data` | `featureLayers_useOnlyWhatTheirMayCallAllows` |
| Shared `web` | Every feature's `domain`, the shared `domain`, `config`, `filters` | `sharedPackages_useOnlyWhatTheirMayCallAllows` |
| Shared `service` | The shared `data` and `domain` | `sharedPackages_useOnlyWhatTheirMayCallAllows` |
| Shared `domain`, shared `data`, `filters` | Nothing | `sharedPackages_useOnlyWhatTheirMayCallAllows` |
| `config` | Every feature's `domain`, the shared `domain` | `sharedPackages_useOnlyWhatTheirMayCallAllows` |
| `security` | `account.service`, `account.domain`, `config`, the shared `web` | `sharedPackages_useOnlyWhatTheirMayCallAllows` |
| `com.management`, the starter's own package | `config` | `sharedPackages_useOnlyWhatTheirMayCallAllows` |

Every class sits in one row, so a new layer, feature or package fails both rules until it has one.
A feature is any top-level package split into layers, so a new one gets its rows without editing
the test. What the bytecode cannot show, a copied constant, is for review: see `[review-only-rules]`
in `context/workflow/tooling/static-analysis.md`.

Every feature's `domain` holds no Spring type: each feature stores a document of its own, mapped in
its `data` package. A strict rule, `domain_usesNoSpringType`. See `[pattern]` in
`referee/README.md`.

The store only changes on purpose. A fixed violation fails the build until you run
`mvn test -Dtest=ArchitectureTest -Darchunit.freeze.store.default.allowStoreUpdate=true` and commit
the store.

Documentation types from the API description library appear only in a controller, a bean or a
record in a web package, or a class nested in one; any other class, such as today's mappers and
validators, may not: a strict rule, `documentationTypes_stayInTheGateways`. Spring Security types
stay in `security`, the controllers and the shared `web` the same way. Every rule takes a controller
to be any class meta-annotated `@RestController`; only the documentation rule also judges a nested
class by the class it sits in.

The cycle rule, `layers_areFreeOfCycles`, gives each layer of each feature a slice, such as
`kumitegame.domain`, and each shared package one. No cycle is accepted. The matrix sees a layer
whole, so `serviceClasses_areFreeOfCycles` gives each top-level class in a `service` package a
slice of its own: services depend one way inside a feature too.

`@Lazy` is banned outright, a strict rule, `lazyAnnotation_isNeverUsed`. That is stricter than
`context/workflow/web-frameworks/spring-boot/standards/standards.md`, which allows it to break a
cycle for a while, with an owner and a removal plan. Here no cycle is tolerated even for a while,
and Spring's refusal of one is what the rule protects. A bean looked up later gets past that
refusal too, so no class outside `config` uses one: a strict rule, `beanLookups_stayInConfig`.
`KumiteGameController` is its one exception, and reads only when the application started. The
refusal is not turned off by its setters, `circularReferences_areNeverAllowedInCode`, nor by a
shipped profile, `CircularReferencesTest`. Every integration test that starts a context fails if a
test's own property turns it off, through `IntegrationTestBase.assertRefusesCircularReferences`.
The property set from code, and a test source that sets it, are for review: see
`[review-only-rules]` in `context/workflow/tooling/static-analysis.md`. See `[dependencies]` in
`kumitegame/service/README.md`.

An exception type sits in its feature, beside the types it carries. That is `domain`, unless it
carries a read the service composes, in which case it is `service`. The bases shared by athletes and
referees sit in the shared `domain`. `GlobalExceptionHandler`, the gateway, sits in `web`, and each
feature's conflict handler in that feature's `web`.

In a `web` package only a controller depends on a service bean or port: every other class uses a
`service` package only for its carriers. A strict rule,
`nonControllerWebClasses_useOnlyServiceCarriers`. `kumitegame.domain` never depends on `athlete` or
`referee`: its row in `featureLayers_useOnlyWhatTheirMayCallAllows` allows only the shared
`domain`. A game meets the athletes and referees it names only in the reads the service composes,
and the same row keeps a type that holds such a read out of `domain`.

The shared `service`, `domain` and `data` packages are one level deep, so the cycle rule gives each
one slice and neither matrix rule sees them as a feature: every feature may use them, as its rows
say.

## [not-built] Not built yet

- **Push across instances:** a game's stream sends what this instance's own writes publish. A
  second instance, or a write that only the clock makes, such as a time up, sends nothing: see
  `[push]` in `web/README.md`.
- **Frontend:** not started. The app serves its build from a folder: see `[ui]` in `web/README.md`.
- **Tags on lists:** a list answers in full every time, with no `ETag` and no 304. Only one game's
  views are tagged: see `[conditional-reads]` in `web/README.md`.
