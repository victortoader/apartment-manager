# 01: Fail at startup when JWT_SECRET or DB_PASSWORD is missing

**Status:** ready-for-agent

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

- `backend/src/main/resources/application.properties:19`: `app.jwt.secret=${JWT_SECRET:ZGVm...}`. The fallback is in the repo and decodes to `default-jwt-secret-for-local-development!!`. If `JWT_SECRET` is ever missing in production, anyone who reads the repo can sign a valid OWNER token.
- `backend/src/main/resources/application-postgres.properties:4`: `${DB_PASSWORD:changeme}`.

## What to build

The app refuses to start when `JWT_SECRET` is unset, the same way `DefaultPassword` already does for `DEFAULT_PASSWORD` (including the local-dev fallback to the root `.env` file). Under the `postgres` profile it also refuses to start without `DB_PASSWORD`.

- [x] No JWT secret fallback in `application.properties`.
- [x] Without `JWT_SECRET` (and no value in `.env`), startup fails with a clear message.
- [x] Under the `postgres` profile, without `DB_PASSWORD`, startup fails.
- [x] Tests keep working: the test JWT secret in `backend/src/test/resources/application.properties` stays, or the Gradle `test` task sets a random one like it does for `DEFAULT_PASSWORD`.
- [x] `.env.example`, `scripts/start-local.sh` and `backend/AGENTS.md` mention `JWT_SECRET` where needed.
- [ ] Check that the SSM values in production are not `admin` / `changeme`.

## Comments

**2026-12-24 (agent, branch `security-hardening-startup-config`, not committed):**

Done:
- `DefaultPassword` is generalised into `util/RequiredEnv.require(name)` (env var, else the root `.env`, else `IllegalStateException` naming the variable; blank counts as missing). `UserService` and `SeedDataService` use it for `DEFAULT_PASSWORD`.
- `app.jwt.secret` is gone from the main `application.properties`. `JwtUtil` reads `RequiredEnv.require("JWT_SECRET")` unless `app.jwt.secret` is set (only the test properties set it, so the test secret stays). A secret that is not Base64 or is shorter than 32 bytes also stops startup with a message naming `JWT_SECRET`.
- `application-postgres.properties` has `${DB_PASSWORD}` without a default. Spring Boot alone would not fail (it keeps the unresolved placeholder and fails later on the connection), so `security/DatabasePasswordCheck` (a `BeanFactoryPostProcessor`, `postgres` profile only) stops startup before the DataSource exists when the password is blank or unresolved. This also catches Docker Compose passing an empty `SPRING_DATASOURCE_PASSWORD`.
- `scripts/start-local.sh` generates a random `JWT_SECRET` for the run when none is set (logins end when the backend restarts). `frontend/playwright.config.cjs` does the same for the e2e backend, which covers CI too.
- Tests: `util/RequiredEnvTest`, `JwtSecretTest`, `StartupConfigTest` (no JWT fallback in the repo; `postgres` profile refuses to start with a blank or unresolved DB password).
- Docs: `.env.example`, `README.md` (env table), `AGENTS.md`, `backend/AGENTS.md`.

Left for a human (why the status stays):
- Check in SSM that `/apartment-manager/DB_PASSWORD` and `/apartment-manager/DEFAULT_PASSWORD` are not `changeme` / `admin`, and that `/apartment-manager/JWT_SECRET` is Base64 of at least 32 bytes (`openssl rand -base64 32`). The test environment (`deploy-test.sh`) reads the same parameters. A deploy with a bad `JWT_SECRET` now stops the backend at startup.
- The e2e suite was not run in this change; run it before merging.
