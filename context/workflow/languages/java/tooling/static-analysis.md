# Java static analysis

Applies when: configuring a Java formatter, linter or analyser, Spotless, Checkstyle, Error Prone, NullAway, JaCoCo, ArchUnit, a build failing on layout
Status: enforced
Builds on: `tooling/static-analysis.md`

## Index

- [owners] What each tool owns
- [spotless] Spotless
- [checkstyle] Checkstyle
- [error-prone] Error Prone and NullAway
- [jacoco] JaCoCo
- [archunit] ArchUnit
- [verify] Verify

## [owners] What each tool owns

| Tool | Owns |
|---|---|
| Spotless with google-java-format | Layout |
| Checkstyle, published ruleset | Naming, structure, braces |
| Checkstyle, project ruleset | The project's own language rules |
| Error Prone and NullAway | Correctness, null analysis, API misuse |
| javac `-Xlint` | Compiler warnings |
| JaCoCo | Coverage |
| ArchUnit | Layer boundaries and cycles |

## [spotless] Spotless

- google-java-format has no options. That is why it is chosen.
- It reflows Javadoc too, so a longer path in a comment can fail `spotless:check`.
- Fix with `mvn spotless:apply`, never by hand.

## [checkstyle] Checkstyle

- Vendor the ruleset: see `[vendor-the-ruleset]` in `tooling/static-analysis.md`.
- Ratchet with `maxAllowedViolations`, set to the current count. It only goes down.
- Set `includeTestSourceDirectory`, so tests hold to the same rules.
- After a version bump, reapply every deviation in the ruleset header before counting. A dropped
  adjustment reads as a wave of new findings in code nobody changed.

## [error-prone] Error Prone and NullAway

- javac has no count ratchet, so findings stay report-only until cleared, then move to `ERROR`.
- The count depends on the command: `compile` sees main sources, `verify` also sees tests.
- Needs JDK-sensitive compiler flags, so the local JDK and CI must match.
- A null annotation can be read at runtime, not only by the analyser. Before marking a package,
  check what the framework does with the annotation.

## [jacoco] JaCoCo

- Run an agent under both test suites and merge the execution files. One suite alone misleads.
- The floor only rises. It is a floor, not a target.
- Adding a second agent to the test JVM: use `@{argLine}` so JaCoCo's agent stays, and default the
  property to empty so a run with JaCoCo skipped still resolves it. Coverage staying the same proves
  the agent survived.

## [archunit] ArchUnit

- Use the core `archunit` artifact with plain `@Test` methods. It avoids depending on the JUnit
  engine integration across JUnit major versions.
- Prefer `layeredArchitecture()` for the layer matrix: one `whereLayer(...).mayOnlyAccessLayers(...)`
  per `[may-call]` row, and `ensureAllClassesAreContainedInArchitecture()`, so a class in no layer
  fails. Start it with `consideringOnlyDependenciesInAnyPackage("<root>..")`: with all dependencies
  considered, every use of the JDK or the framework is a violation. `withOptionalLayers(true)` lets
  a feature lack a layer. `mayOnlyAccessLayers` checks every dependency, a field or parameter type
  included, not only calls.
- A `static final` String or primitive set to a compile-time constant is copied into each class
  that reads it, so no rule sees that dependency, nor a cycle through it. An annotation value is
  such a constant too. Review these edges: see `[review-only-rules]` in `tooling/static-analysis.md`.
- ArchUnit models no string value: not a literal passed to a call, and not a constant's value. A
  rule sees `System.setProperty` called, never which property it sets, so a rule keyed on a
  property name cannot be written. Key it on the call, or make it review-only.
- A class extending a generic base depends on the erasure of the base's signatures: its bridge
  methods, and every call to an inherited method or the super constructor, name the bounds and
  parameter types, even when its source never names them. A feature service extending a shared
  base that takes a shared document type depends on that shared data package.
- Wrap rules an existing codebase already breaks in `FreezingArchRule`: recorded violations pass,
  new ones fail, and fixed ones leave the store. This is the ratchet for architecture.
- Keep rules the code already passes unfrozen, so they stay strict.
- Commit the store, and set `freeze.store.default.allowStoreCreation=false` and
  `allowStoreUpdate=false`. Creation alone is not enough: with updates on, a new or reworded rule
  silently records every current violation as accepted.
- To accept a fixed violation, run once with `-Darchunit.freeze.store.default.allowStoreUpdate=true`
  and commit the store.
- Never freeze a cycle rule. A cycle is stored as one message that counts its dependencies, so any
  edit to either package reads as a new cycle. Keep the rule strict and name the known edge with
  `ignoreDependency`.
- The default matcher ignores line numbers, so ordinary edits do not count as new violations.
- A predicate on what kind of type a dependency is, such as a record, sees an array as a type of
  its own. Judge it by `getBaseComponentType()`, or an array of an allowed type is flagged.
- `callMethodWhere` sees only calls: a method reference, such as `context::getBean`, is a
  reference, not a call, and passes it. Key a rule on a method with `accessTargetWhere` and
  `JavaAccess.Predicates.target(...)`, which sees both.
- `ClassesShould` has no `onlyHaveDependenciesWhere`: pass `ArchConditions.onlyHaveDependenciesWhere`
  to `should(...)` to allow one exact dependency, such as `Dependency.Predicates.dependency(A, B)`.

## [verify] Verify

- A deliberate violation of each tool's category fails the build or appears in its report.
- No category appears in two tools' reports.
