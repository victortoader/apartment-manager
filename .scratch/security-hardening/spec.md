# Security hardening: secrets, login, uploads and deployment

Status: ready-for-agent

## Problem Statement

A security scan (2026-12-10) found no real secrets in the code and no broken role checks. It did find gaps that make an attack easier or a deployment mistake dangerous:

- The JWT signing key and the DB password fall back to values that are in the repo when their env var is missing.
- Login has no rate limit, and every default user shares one password, so guessing that one password gives OWNER access.
- The demo seed data, including the extra `tenant2` login, runs in production.
- Anyone can upload files without logging in, through the application form.
- Several hardening settings are missing or too loose: CORS, frame options, nginx headers, the published Postgres port, and the client IP in the audit log.

## Solution

One ticket per gap. Tickets 01, 03, 04, 06, 07, 08, 09 and 10 are ready and can be done in any order. 02 needs a decision on how default users get their passwords. 05 needs a decision on token revocation.

## Tickets

- `issues/01-fail-fast-on-missing-secrets.md`
- `issues/02-rate-limit-login-and-separate-default-passwords.md`
- `issues/03-disable-seed-data-in-production.md`
- `issues/04-restrict-public-application-uploads.md`
- `issues/05-check-role-and-user-on-each-request.md`
- `issues/06-restrict-cors-to-own-domain.md`
- `issues/07-remove-h2-console-leftovers.md`
- `issues/08-nginx-security-headers-and-tls.md`
- `issues/09-stop-publishing-postgres-port.md`
- `issues/10-log-real-client-ip.md`

## Testing Decisions

- Backend tickets: test-first, extending `AbstractIntegrationTest` like the tests in `backend/src/test/java/com/apartmentmanager/`. Run with `./gradlew test` from `backend/`.
- Deployment tickets (08, 09, and the nginx part of 02) are checked by hand on the test environment after `scripts/deploy-test.sh`.

## Out of Scope

- Moving the JWT from `localStorage` to an httpOnly cookie. The frontend has no XSS sinks (`dangerouslySetInnerHTML`) today.
- Rewriting old git history. The passwords in old commits (`owner`/`owner`, `admin`/`admin`, ...) no longer work, because every deploy re-creates the users with the current `DEFAULT_PASSWORD`.
