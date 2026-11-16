# Identity Service — Agent Instructions

## Purpose and ownership

This service owns users, credentials, account/profile state, email verification,
authentication and login, sessions, and access/refresh token issuance, rotation
and revocation. It does not own posts or another service's domain rules.

Services communicate through public APIs/events and never through another
service's database. Consumer services must not receive Identity's secrets.

## Context and decisions

Before a non-trivial change, inspect the linked product Issue and every acceptance
criterion, current code/tests/configuration/README, affected contracts, and
relevant course and product documentation. Course demos are references, not
automatic requirements.

Do not invent unresolved product, UX, API, data, security, architecture or
trade-off decisions. Present the relevant options to the user/team and obtain
agreement before implementation.

Record agreed non-trivial behavior before coding. The Issue may be the
specification when it is complete; otherwise link an accepted specification.
Use an ADR only for a durable architectural decision, never as ceremony for a
trivial change.

## Architecture and persistence

Preserve `Controller -> Service -> Repository/JPA -> PostgreSQL`: controllers own
HTTP concerns, services own application/security rules, and repositories/entities
own persistence. Do not bypass these boundaries.

Flyway owns schema evolution. Never edit an applied migration; add the next
versioned migration. Hibernate validates the schema and must not mutate it.
Flyway uses its own `identity_owner` credentials; normal application connections use
`identity_app`, which has data privileges and no DDL or object ownership. Locally
and in CI, supply `SPRING_FLYWAY_USER`/`SPRING_FLYWAY_PASSWORD` separately. In
Kubernetes only the `migrate` initContainer receives them, and the application
starts with `SPRING_FLYWAY_ENABLED=false`. The `afterMigrate` SQL callback converges
application privileges, including existing and future tables and sequences.
Keep secrets and environment-specific credentials outside Git.

## Authentication and security

Identity authenticates callers and validates token, current user and session
state. `POST /auth/validate` returns trusted `{ sub, role, sid }`: invalid,
expired or revoked tokens/sessions return `401`; inability to validate reliably
returns `503`.

Consumer services must use that contract, not receive `JWT_SECRET` or validate
JWTs locally. Approved exception (Fran, 2026-09-21, #202/#192): API Gateway
shares Identity's HMAC key, verifies JWTs and calls the API-key-protected
`POST /internal/auth/session-state` for current state and role. All other
consumers keep `/auth/validate` without receiving the key. Each consumer remains responsible for authorization and ownership
rules in its own domain. Never trust client-controlled identity, role, ownership
or permission data. Security-sensitive behavior must fail closed.

## Observability

Emit sanitized JSON to stdout even when OTLP is disabled. When enabled, OTLP must
receive identical records. Preserve the HTTP completion contract. Other logs allow only
`timestamp`, `level`, `service`, `msg`, `logger`, and active `trace_id`/`span_id`.
Use application message templates without interpolation and a fixed framework
fallback. Exceptions add only `error_type` (up to five classes, outermost first,
joined by ` > `) and `error_code` when a cause has a safe SQLState. Never log
arguments, arbitrary MDC, exception messages/stacks, bodies, headers, queries,
emails, tokens or passwords. Keep SDK/transport logs excluded to avoid export
loops. See `docs/specs/288-logs-saneados.md` and udesa-x ADR 0009.

## Social boundary

`social-service` owns follows, follow requests and blocks. Identity calls it
over `/internal` with `X-Internal-Api-Key` (`SOCIAL_SERVICE_URL`) to get a
viewer's blocked ids for user search, to accept pending follows when an account
becomes public, to propagate account deletion, and to get a user's follower count
for the Backoffice user detail. It calls Post the same way (`POST_SERVICE_URL`) for
account deletion and for that detail's post count, and messaging-service
(`MESSAGING_SERVICE_URL`) for account deletion. Messaging reads a user's
direct-message preference from `GET /internal/users/{id}/dm-preferences`, which
returns `false` until #81 adds that preference. A missing count does not fail
the detail. Identity never reads Social's or Post's database. See `udesa-x/docs/arquitectura.md` and ADRs 0004 and 0005 in
`udesa-x/docs/adr/`.

## Testing

Identity's adopted workflow is TDD for every automatable behavior change:

1. add or adjust a test and observe the expected failure;
2. implement the smallest passing change;
3. refactor with the relevant suite green.

If a reasonable initial RED cannot be observed, explain why in the PR. Add a
regression test for a reproducible bug whenever possible.

Map every acceptance criterion to evidence; every reasonably automatable one
requires automated evidence, not necessarily a separate test. Choose unit/service,
HTTP/application, persistence/integration, contract or E2E scope according to the
criterion. Cover behavior, edge cases, errors and security, not coverage alone.

The official requirement is at least 85% unit coverage executed in CI. Do not
claim it is satisfied without an executable repository gate and CI evidence.

## Git hygiene

Use short-lived branches and integrate through PRs into `main`. After merge,
delete a fully merged branch when no active work depends on it. Never delete an
unmerged, diverged or uncertain branch without verifying its state first.

## Definition of Done

A Draft PR may open early. Before marking it ready, performing final
review/approval, merging, marking Done or closing the Issue, verify that:

- every acceptance criterion in scope is met, evidenced and checked accurately;
- relevant tests are green; manual checks state what was tested and why it was not automated;
- the specification matches implementation, and an ADR reflects any durable architecture decision;
- README/docs reflect relevant setup, contract, architecture, operation or behavior changes;
- the Issue, assignee, links/dependencies and live Project state match reality;
- the PR describes scope, changes, exact verification and known gaps;
- at least one other team member has reviewed the change before merge.

Consult the tutor only when a decision or uncertainty genuinely needs validation.
Do not merge or close while code, tests, docs, PR and tracker disagree.

## Verification

Run focused tests while developing and the relevant complete suite before finish:

```bash
./mvnw test
```

When migrations, Docker or environment wiring change, also verify that boundary
locally. Report every command run and any check that could not be completed.
