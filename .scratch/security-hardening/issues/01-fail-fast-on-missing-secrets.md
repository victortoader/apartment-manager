# 01: Fail at startup when JWT_SECRET or DB_PASSWORD is missing

**Status:** ready-for-agent

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

- `backend/src/main/resources/application.properties:19`: `app.jwt.secret=${JWT_SECRET:ZGVm...}`. The fallback is in the repo and decodes to `default-jwt-secret-for-local-development!!`. If `JWT_SECRET` is ever missing in production, anyone who reads the repo can sign a valid OWNER token.
- `backend/src/main/resources/application-postgres.properties:4`: `${DB_PASSWORD:changeme}`.

## What to build

The app refuses to start when `JWT_SECRET` is unset, the same way `DefaultPassword` already does for `DEFAULT_PASSWORD` (including the local-dev fallback to the root `.env` file). Under the `postgres` profile it also refuses to start without `DB_PASSWORD`.

- [ ] No JWT secret fallback in `application.properties`.
- [ ] Without `JWT_SECRET` (and no value in `.env`), startup fails with a clear message.
- [ ] Under the `postgres` profile, without `DB_PASSWORD`, startup fails.
- [ ] Tests keep working: the test JWT secret in `backend/src/test/resources/application.properties` stays, or the Gradle `test` task sets a random one like it does for `DEFAULT_PASSWORD`.
- [ ] `.env.example`, `scripts/start-local.sh` and `backend/AGENTS.md` mention `JWT_SECRET` where needed.
- [ ] Check that the SSM values in production are not `admin` / `changeme`.

## Comments
