# Identity Service — Agent Instructions

## Purpose and ownership

This repository is the source of truth for identity-related concerns.

It owns users and account state, credentials and password flows, email verification, authentication and login, sessions, access/refresh tokens and their revocation, and identity/profile data that belongs to the user domain.

Other services must not reimplement identity rules or access Identity's database directly. If another service needs to know who is making a request or whether a session is valid, it must use Identity's public API/contract rather than sharing its database or authentication secrets.

## Sources of truth

Before implementing a task, inspect:
1. the linked product Issue and its acceptance criteria in `tds-gx-2s2026/udesa-x`;
2. the current repository code and tests;
3. the relevant course material, especially the backend classes;
4. existing architectural decisions and contracts already present in the repository.

Course examples and demo repositories are references, not automatic product requirements. Do not replace an established repository decision merely because a class demo used another technology or structure.

## SDD: decide before coding

For non-trivial work, use Specification-Driven Development before implementation.

- Understand the Issue, all acceptance criteria, current code, tests and relevant documentation first.
- Identify unresolved product, behavior, API, data-model, security or architecture decisions.
- Do not invent those decisions. Present the relevant options and trade-offs to the user/team and obtain agreement before coding.
- Capture non-trivial agreed behavior in a spec before implementation.
- Record durable cross-cutting architectural decisions in an ADR.
- Keep the process proportional: do not create ceremonial specs or ADRs for trivial changes with no meaningful decision.

If implementation reveals that an agreed decision or spec is wrong or incomplete, stop and reconcile it before continuing.

## Architecture

Preserve the current separation of responsibilities:

`Controller -> Service -> Repository/JPA -> PostgreSQL`

- Controllers own HTTP concerns: request validation, status codes and response mapping.
- Services own business, identity and security rules.
- Repositories/entities own persistence concerns.

Do not put business rules in controllers or bypass established persistence boundaries.

Flyway owns schema evolution. Never modify an already-applied migration; add a new migration for every schema change. Hibernate must validate the schema rather than silently mutate it.

## Authentication and security

Identity is the authentication authority.

- Do not expose or share `JWT_SECRET` with consumer services.
- Consumer services must use the established Identity validation contract rather than implementing a second authentication mechanism.
- Never trust user identity, roles, ownership or permissions solely because the client supplied them.
- Authorization decisions must rely on trusted server-side state.
- Security-sensitive operations fail closed: if identity/session validity cannot be established, do not authorize the operation.
- Keep secrets and environment-specific credentials outside Git.
- Validate and sanitize external input at the appropriate boundary.
- Explicitly test security-sensitive success and failure paths when relevant: invalid, expired, revoked, unauthorized and unavailable/degraded cases.

## Testing and TDD

Behavior changes in this repository should follow TDD whenever technically applicable:

`red -> green -> refactor`

For a new behavior or reproducible bug:
1. express the expected behavior with a failing test;
2. implement the smallest change that makes it pass;
3. refactor while keeping the suite green.

A bug fix should include a regression test whenever the bug can be reproduced automatically.

### Acceptance criteria are test obligations

Before implementing an Issue, map every acceptance criterion to a verification method.

Every acceptance criterion that can reasonably be automated must have corresponding automated test evidence. This does not require one test file per criterion; choose the correct level:
- business/security rule -> unit/service test;
- HTTP contract -> controller/application test;
- persistence/schema behavior -> integration test;
- cross-service behavior -> integration/contract test;
- complete user flow -> E2E when appropriate.

Tests should protect behavior, edge cases, failure handling and security, not merely increase coverage.

If a criterion cannot reasonably be automated, explicitly document why and how it was verified.

## Cross-service contracts

Treat public contracts between services as protected boundaries.

A change to Identity that can affect another service must consider compatibility with its consumers. Do not silently change request/response shapes, authentication semantics or error contracts used by other repositories.

Services communicate through public APIs/events, never by reading another service's database.

## Open architecture decision: social domain

Do not assume that future social-graph responsibilities such as follows, blocks and related relationships belong permanently in either `identity-service` or a separate `social-service`.

That boundary is intentionally unresolved and must be decided with the team/tutor before Sprint 4 implementation, especially considering the planned API Gateway. Until then, do not move social responsibilities into Identity or create coupling based on an assumed future architecture.

## Definition of Done and repository hygiene

Before considering an implementation finished, closing an Issue, marking it Done, opening/marking a PR ready for review, approving a PR, or merging it, verify the relevant items below:

- Acceptance criteria: all fulfilled criteria are evidenced; only completed checkboxes are checked.
- Tests: every automatable criterion has appropriate automated evidence; reproducible bugs have regression coverage when possible; relevant suites are green.
- Specs: update the implementation spec if behavior or decisions changed during development.
- ADRs: create or update an ADR when a durable architectural decision was made or changed.
- README/docs: update them when setup, contracts, architecture, operations or developer-facing behavior changed. Do not leave known stale documentation behind.
- Issue: keep internal checklists, dependencies/sub-issues, links and assignee accurate.
- Kanban: keep the Issue's real state synchronized (`Ready`, `In progress`, `In review`, `Done`) with the actual work.
- PR: link the relevant Issue/spec, summarize the change and document the verification performed.
- Review: check acceptance criteria/spec alignment, architecture, tests, error paths, security, documentation and tracker consistency, not only whether the code compiles.
- Reviewer: request the course tutor as reviewer according to the course rules before the PR is considered ready for review.

Do not close the product Issue until code, tests, documentation and tracker state agree with reality.

## Scope discipline

Keep changes focused on the requested task.

Do not refactor unrelated code "while here", introduce infrastructure for hypothetical future requirements, modify acceptance criteria to fit the implementation, or treat an open PR/class demo as established architecture.

## Verification

Run focused tests while developing and the complete relevant suite before considering a code change finished.

At minimum for normal code changes:

```bash
./mvnw test
```

When database migrations, Docker or environment wiring change, also verify the relevant infrastructure locally.

Always report which checks were executed and any check that could not be run.
