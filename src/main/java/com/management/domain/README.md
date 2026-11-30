# domain

## Index

- [purpose] Purpose
- [owns] Owns
- [contract] Contract
- [may-call] May call

## [purpose] Purpose

The failures every named identity shares, such as an athlete or a referee, so the shared handler
answers each kind the same way.

## [owns] Owns

`IdentityNotFoundException`, `IdentityChangedException` and `IdentityInUseException`, each abstract
and carrying the noun of its kind. Each feature keeps a subclass per failure, in its own `domain`,
which its service throws.

## [contract] Contract

`GlobalExceptionHandler` in `web` has one handler per failure and titles it with the noun:
`Athlete not found`, `Referee in use`. A changed failure is answered by its own feature's handler,
with `current` in that feature's response shape; a kind no feature answers reaches the catch-all,
a 500. See `[errors]` in
`src/main/java/com/management/web/README.md`.

## [may-call] May call

Nothing in this application: `sharedPackages_useOnlyWhatTheirMayCallAllows`. Like every domain, no Spring type:
`domain_usesNoSpringType`.
