# 03: Turn off demo seed data in production

**Status:** ready-for-agent

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

`app.seed.enabled=true` is the default (`application.properties:21`), and neither `application-postgres.properties` nor `docker-compose.yml` turns it off. Production gets the demo apartments, tickets, contacts and notes, plus an extra `tenant2` login with the shared password.

## What to build

- [x] Seeding is off unless asked for: `app.seed.enabled=${APP_SEED_ENABLED:false}`, with local dev (`scripts/start-local.sh`) and tests turning it on.
- [x] `docker-compose.yml` passes `APP_SEED_ENABLED` through (default `false`).
- [x] The e2e suite still finds the data it needs (check whether it relies on `tenant2` or demo apartments).
- [ ] Decide whether to delete the demo data already in the production database (needs a human).
- [x] `AGENTS.md` / `backend/AGENTS.md` updated.

## Comments

**2026-12-24 (agent, branch `security-hardening-startup-config`, not committed):**

Done:
- `application.properties`: `app.seed.enabled=${APP_SEED_ENABLED:false}`. `docker-compose.yml` passes `APP_SEED_ENABLED=${APP_SEED_ENABLED:-false}`; `deploy.sh` / `deploy-test.sh` don't write it, so production and the test environment stay off.
- `scripts/start-local.sh` exports `APP_SEED_ENABLED=true` unless the shell or `.env` sets it.
- Backend tests keep `app.seed.enabled=false` in the test properties (they create their own data). `StartupConfigTest.seedingIsOffUnlessAskedFor` checks the production default.
- The e2e suite does rely on the demo apartments (Sunny Studio, Garden Flat, City Loft) in the `apartments`, `applications`, `apply`, `paid-bills`, `presentations` and `roles` specs. `frontend/playwright.config.cjs` starts the backend with `APP_SEED_ENABLED=true` (both the jar path used by `./gradlew e2e` and the `bootRun` path used by `npm run test:e2e` on CI). No spec uses `tenant2`.
- Docs: `.env.example`, `README.md`, `AGENTS.md`, `backend/AGENTS.md`.

Left for a human (why the status stays):
- Decide whether to delete the demo apartments, tickets, contacts, notes and placeholder photos already in the production database. Turning seeding off only stops new ones. The `tenant2` login goes away by itself on the next deploy, because `deploy.sh` truncates `users` and `UserService` re-creates only owner/admin/tenant.
- The e2e suite was not run in this change; run it before merging.
