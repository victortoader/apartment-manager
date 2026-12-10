# 03: Turn off demo seed data in production

**Status:** ready-for-agent

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

`app.seed.enabled=true` is the default (`application.properties:21`), and neither `application-postgres.properties` nor `docker-compose.yml` turns it off. Production gets the demo apartments, tickets, contacts and notes, plus an extra `tenant2` login with the shared password.

## What to build

- [ ] Seeding is off unless asked for: `app.seed.enabled=${APP_SEED_ENABLED:false}`, with local dev (`scripts/start-local.sh`) and tests turning it on.
- [ ] `docker-compose.yml` passes `APP_SEED_ENABLED` through (default `false`).
- [ ] The e2e suite still finds the data it needs (check whether it relies on `tenant2` or demo apartments).
- [ ] Decide whether to delete the demo data already in the production database (needs a human).
- [ ] `AGENTS.md` / `backend/AGENTS.md` updated.

## Comments
