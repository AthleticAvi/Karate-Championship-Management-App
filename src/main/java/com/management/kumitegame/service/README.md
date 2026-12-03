# service

## Index

- [purpose] Purpose
- [owns] Owns
- [kinds] Every class is a bean, a port or a carrier
- [may-call] May call
- [dependencies] Dependencies are one way
- [writes] Every write a game takes
- [creation] Everything is read before anything is written
- [last-admin] At least one Admin always remains

## [purpose] Purpose

Orchestration: reads what an action needs, applies it through the domain, writes once. This README
covers the `service` package of each feature.

## [owns] Owns

- `KumiteGameService`, in `kumitegame.service`: creates, lists and reads games, and records every
  action on one. Reads the athletes and referees a game names, and composes `GameRead`; a list
  reads them once for the whole page, and filters on what the entries fold to: see `[lists]` in
  the web README. Builds every game with the `ResultRules` bean from `kumitegame.rules`, as
  `KumiteGameWriter` does, so each read and action sees the suggestion. `getVersioned` answers
  `VersionedGameRead`: the game as stored and not folded, the athletes and referees it names, and
  the version of each, each from the same read as what it describes, with the instant it was taken
  and whether the running clock had passed zero then. The gateway builds the game's tag from them.
  `read` folds that record into a `GameRead` at that instant and reads nothing, so a 304 costs only
  the reads and a replay of the entries, and a body always matches its tag. Every read is folded at
  the instant it is served at, `serverTime`, and a list folds its page at one instant. See `[conditional-reads]` in the
  web README. Publishes a `GameChange` as an application event after each write that lands, and
  answers `current`, the game in that shape, for a stream that opens. See `[push]` in the web README.
- The reads `KumiteGameService` composes, in `kumitegame.service`, because no domain logic uses
  them: `GameRead`, the game with the athletes and referees it names and the stored version it was
  read at; `Recording`, what a mutation answers; `VersionedGameRead`, plain data with no function
  in it; `GameChange`, a write that landed and the entry it recorded, published as an event. `GameChangedException` sits with them, because it holds a `GameRead`. `KumiteGame` never
  sees the version.
- `KumiteGameWriter`, in `kumitegame.service`: reads a game, applies an action, saves it against the
  version it read. Appends retry; absolute actions do not, and are made against the version the
  caller read. See `[writes]`.
- `GameReferences`, in `kumitegame.service`: answers `AthleteReferences` and `RefereeReferences`,
  whether a game names an athlete or referee.
- `AthleteService`, in `athlete.service`, and `RefereeService`, in `referee.service`: leaves that
  create, read, update and delete one document. A delete asks the references interface first.
- `AccountService`, in `account.service`: a leaf that reads, creates and deletes accounts. A
  password reaches it already hashed.
- `ClockRecovery`, in `kumitegame.service`, under the `local` profile only: after
  `DatastoreAccepted`, as the first Admin, has `KumiteGameService.pauseClocksLeftRunning` pause
  every main clock left running when the application stopped, once. A hosted instance restarting
  interrupts no bout. Each game is its own append, published as any write; one that fails is logged
  and the others go on, and nothing stops the application. A game acted on since the bean was built
  is live: the datastore may first answer after the port opens. See `[clock]` in
  `src/main/java/com/management/kumitegame/domain/README.md`.
- `AccountRemoval`, in `account.service`: the one transaction in this application. See
  `[last-admin]`.

## [kinds] Every class is a bean, a port or a carrier

Each top-level class in a `service` package, of every feature and the shared one, is exactly one of:

| Kind | What it is | Today |
|---|---|---|
| Bean | Meta-annotated `@Component`, as `@Service` is | `KumiteGameService`, `KumiteGameWriter`, `GameReferences`, `ClockRecovery`, each feature's service, `AccountRemoval` |
| Port | An interface that is not sealed, or an abstract class | `AthleteReferences`, `RefereeReferences`, `IdentityService` |
| Carrier | Top level, and a record, an enum, an exception, or a sealed interface of carriers. Or a record, an enum or an exception nested in a sealed carrier interface it implements | `GameRead`, `Recording`, `VersionedGameRead`, `GameChange`, `GameChangedException`, `Versioned` |

A strict rule, `serviceClasses_areEachOneOfBeanPortOrCarrier`. A nested class is not classified.
It is a carrier only as a value nested in a sealed carrier it implements, so a record nested in a
bean, such as `KumiteGameWriter.Applied`, is part of the bean and never a carrier. A carrier holds
data and no behaviour; static pure functions on a record are allowed, as in `Versioned`. No rule
can tell behaviour from data, so that part is for review: see `[review-only-rules]` in
`context/workflow/tooling/static-analysis.md`. A `@Service` record fails, as both a bean and a
carrier, and so would an abstract exception, as both a port and a carrier.

A gateway other than a controller depends only on carriers here: see `[mappers]` in the web README.

## [may-call] May call

Its own feature's `data`, `rules` and `domain`, the `service` and `domain` of a feature it may use,
the shared `service`, `domain` and `data`, and `config`. Never a `web` package: the
gateway maps a request first. A strict rule, `featureLayers_useOnlyWhatTheirMayCallAllows`.

## [dependencies] Dependencies are one way

`KumiteGameService -> AthleteService, RefereeService`, acyclically. The athlete and referee services
never call the game feature: the question they need answered is an interface they own, implemented
in `kumitegame.service`. Strict rules: `featureLayers_useOnlyWhatTheirMayCallAllows` across
features, and `serviceClasses_areFreeOfCycles` among the classes of a service package.

A cycle between beans need not be a cycle between classes: a bean that answers another feature's
port, such as `GameReferences`, taking `KumiteGameService` would close one through the port. Spring
refuses any cycle between beans when the context starts, since circular references are off by
default. Only the integration tests start the full context, so `mvn verify` catches such a cycle
and `mvn test` does not.

These ways past that refusal, or of turning it off, are refused:

- **`@Lazy`** injects a proxy, so the cycle starts: `lazyAnnotation_isNeverUsed`.
- **A bean looked up later**, through an `ObjectProvider`, an `ObjectFactory`, a `Provider`, an
  `ApplicationContext`, a `BeanFactory` or a `@Lookup` method, arrives after every constructor
  ran, so the cycle starts too. No class outside `config` depends on one:
  `beanLookups_stayInConfig`. One exception: `KumiteGameController` takes the `ApplicationContext`
  and reaches only `getStartupDate`, the start that goes into its tags. The rule allows that
  type, from that controller, and no other call or method reference on it.
- **The property.** `CircularReferencesTest` starts every profile with a file in
  `src/main/resources`, and fails if `spring.main.allow-circular-references` turns them on.
- **The setter.** No class calls or references a method named `setAllowCircularReferences`, on
  `SpringApplication` or a bean factory, or `allowCircularReferences`, on
  `SpringApplicationBuilder`: `circularReferences_areNeverAllowedInCode`.
- **The property set from code,** through `setDefaultProperties`, a builder's `properties(...)` or
  `System.setProperty`, is for review. The rules read compiled classes, and ArchUnit models no
  string, neither a literal nor a constant's value, so no rule can key on the property's name: see
  `[review-only-rules]` in `context/workflow/tooling/static-analysis.md`.
- **A test's own property.** `IntegrationTestBase.assertRefusesCircularReferences` asks the bean
  factory and fails if it allows circular references. The base runs it before each test and after
  each `startApplication`; `ProfileStartupIT` runs it on each application it starts, and
  `ActuatorHealthDownIT`, which has a context of its own, before each test. The rules read only
  production code, so a test source that sets the property is for review: see `[review-only-rules]` in `context/workflow/tooling/static-analysis.md`.

See `context/workflow/design/service-interaction.md`.

## [writes] Every write a game takes

One game is one document, so every action is one atomic write, with no transaction.

| Operation | Atomic unit | Invariants | Guard | Acknowledgement |
|---|---|---|---|---|
| Score, penalty, clock action but SET_TIME, SENSHU record, assignment, amendment, the PAUSE of a clock left running | One `kumiteGame` document | `KumiteGame`: refusals, then warnings | Version, bounded retry | `w=majority` |
| SET_TIME, result, settings change | One `kumiteGame` document | `KumiteGame`: the status matrix | `expectedVersion` equals the stored one, then the versioned save; no retry; 409 with the game as it stands | `w=majority` |
| Approve, reopen, void | One `kumiteGame` document | `KumiteGame`: the status move and the role | `expectedVersion` equals the stored one, then the versioned save; no retry; 409 with the game as it stands | `w=majority` |
| Ending: TIME_UP while FIGHTING, result, approve | One `kumiteGame` document, all three entries or none | `KumiteGame`: each step's own checks, in order | `expectedVersion` equals the stored one, then the versioned save; no retry; 409 with the game as it stands | `w=majority` |
| Create a game | One new `kumiteGame` document | Athletes and referees exist, read first; `KumiteGame`: each referee once, the panel within its limit | Insert | `w=majority` |
| Create, update an athlete or referee | One document | The domain type | Version | `w=majority` |
| Delete an athlete or referee | One document | No game names it, read first | None | `w=majority` |

- **An append retries** on a lost version race, through Spring Framework's own `@Retryable` on
  `KumiteGameWriter.append`: re-read, re-apply, at most ten attempts, then a 409. A retry that
  finds its entry id on record applies nothing, which is what makes it safe. `KumiteGameWriter` is
  its own bean because `@Retryable` works through a proxy, which a self-call would bypass.
- **The panel limit rests on the same guard.** An add that loses a race is re-applied to the game
  it re-read, so the limit is checked against the panel as it now stands.
- **An absolute action does not retry.** It sets a value the caller chose while looking at what is
  now stale, so the loser answers 409 with the game as it now stands, in `current`.
- **An absolute action is made against the version the caller read.** Each sends `expectedVersion`,
  the `version` of the game its screen showed. A stored game at any other version answers 409 with
  the game, `current.version` included, and writes nothing; so does a write that lands between the
  read and the save. A version of 0 or below never matches, so it answers 409 too, not 400: it is
  as stale as any other. Missing, it is refused with 400 before anything is read. Appends carry no
  version: a SET_TIME needs one, and any other clock action that sends one is refused with 400, so
  no caller believes an append was checked.
- **The action is applied before the version is compared,** in `KumiteGameWriter`. A retry of an
  action already on record, whose first attempt is what moved the version on, answers as a retry,
  with nothing written. A request the game refuses as it now stands answers with that refusal,
  which writes nothing. A settings change has no entry id, so one sent again after it landed
  answers 409.
- **A retried entry writes nothing.** The writer skips the save when the domain answers a replay.
- **An ending is one action of three steps.** Each step appends to the game the writer read, and a
  step the game refuses throws before the save, so the steps before it are discarded with that
  game. It answers as a replay only when every step does: a TIME_UP it skips counts as one, so a
  retry of an ending that landed on a game already time up still writes nothing.
- **A write that lands is published once, after the save.** `KumiteGameService` publishes it when
  the writer returns, never inside an attempt, so an append retried after a lost race publishes
  once, and a replay, a refusal or a 409 publishes nothing. The listeners run on the writer's
  thread, after the save: a slow or failing one would cost the scorekeeper's answer, so each hands
  its work to another thread and fails quietly. See `[push]` in the web README.
- **The residual race with a delete is accepted.** A game created between a delete's check and the
  delete names an athlete that is gone, and reads it as unknown.

`KumiteGameApiIT` proves concurrent appends all land, with a latch, and that a score leaves the
athlete's version alone. `KumiteGameServiceTest` proves an absolute action that loses answers the
current game and is not retried. Both prove, per absolute action, that a stale version answers 409
with the game and writes nothing, and that a retried result whose first attempt landed answers as
a retry.

## [creation] Everything is read before anything is written

A game is created with one insert, after the athletes and referees it names have been read, once:
the answer names them from that read. A missing one answers 400 and writes nothing. The game checks the request first, so a panel over its
limit, or one athlete on both sides, is refused before any read. An assignment takes the same
order: the game is read and checks it, then the athlete or referee it names is read, then it is
written. A missing game answers 404, whatever the assignment names, and one the game refuses costs
no read. A retry already on record answers as the first did, with no read. The lookup runs inside
the action the writer retries, so each attempt after a lost race reads the athlete or referee again
with the game: a few small reads at this load, and the check holds for the attempt that lands. The game's id and the ids of its first entries are given by the service, so
the domain type is never without an id: a create is not retried by id, and a retried create makes a
second game.

## [last-admin] At least one Admin always remains

The only rule here that spans documents: deleting an Admin depends on the others. Accounts are one
document each, so it needs a transaction, the only one in this application.

**A transaction alone does not hold it.** Two Admins deleting each other write different documents,
so a snapshot shows each of them two Admins, nothing conflicts, and none is left. `AccountRemoval`
writes to every Admin first, to a `writeGuard` field nothing reads, so the two collide. The loser
fails with a write conflict and runs again, and then sees the other's deletion.

| Property | Answer |
|---|---|
| Atomicity | One transaction: the guard write and the delete |
| Consistency | `AccountRemoval` counts Admins inside the transaction |
| Isolation | The guard write makes concurrent removals conflict |
| Durability | The commit, at `w=majority` |

`AccountService.delete` retries outside the transaction, on the `TransientTransactionError` label,
because the framework retries nothing and `@Retryable` on the same method would run inside it. The
exception type cannot decide this: see `[error-facts]` in the web README. The transaction manager
retries a commit with an unknown result, and only the commit, then fails as a 500. Deleting a
Scorekeeper takes the same path with no guard, because no rule depends on one.

`AccountApiIT` runs two Admins deleting each other for several rounds, and needs the manager bean:
without one a transactional method runs with no transaction and gives no warning.
