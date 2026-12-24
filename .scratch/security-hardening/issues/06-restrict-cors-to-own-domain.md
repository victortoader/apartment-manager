# 06: Restrict CORS to the app's own domain

**Status:** ready-for-human

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

`SecurityConfig.corsConfigurationSource` (`:55-58`) allows any origin (`setAllowedOriginPatterns("*")`) together with `allowCredentials(true)`. It can't be exploited today, because the JWT travels in a header and not a cookie, but it would be the moment a cookie is added.

## What to build

- [x] Allowed origins come from config (for example `app.cors.allowed-origins`, from `APP_BASE_URL`), with `http://localhost:3000` for local dev.
- [x] `allowCredentials` off unless needed.
- [x] Test: a request with `Origin: https://evil.example` gets no `Access-Control-Allow-Origin`; the app's own origin does.

## Comments

**2026-12-24 (agent, branch `security-hardening-requests`):** Done in code, not yet checked on a deployment.

- `SecurityConfig.corsConfigurationSource` reads `app.cors.allowed-origins` (env `CORS_ALLOWED_ORIGINS`, comma-separated, blanks ignored). Default `http://localhost:3000`: the CRA dev server proxies `/api` to :8080 but the browser's `Origin` stays `http://localhost:3000`, so local dev and the e2e suite need it. `docker-compose.yml` sets `CORS_ALLOWED_ORIGINS=${APP_BASE_URL:-}`, so in Docker only the app's own URL is listed (none on the test environment, where `APP_BASE_URL` is not set).
- Production does not need CORS at all: nginx serves frontend and API on one origin, and with `server.forward-headers-strategy=native` (ticket 10) the backend sees the `https` scheme from `X-Forwarded-Proto`, so those requests count as same-origin. Listing `APP_BASE_URL` is a fallback.
- `allowCredentials` is now `false` (the JWT travels in the `Authorization` header). `setAllowedOrigins` replaces `setAllowedOriginPatterns("*")`. I also added `PATCH` to the allowed methods, because `PATCH /tickets/{id}` would otherwise be refused cross-origin from :3000.
- Tests: `CorsTest`. An `Origin: https://evil.example` preflight and actual request get 403 and no `Access-Control-Allow-Origin`. The configured origin and `http://localhost:3000` get it, with no `Access-Control-Allow-Credentials`. A same-origin request passes.

**Still needs a human:** run the e2e suite (frontend on :3000 → backend :8080 exercises the localhost origin). After `scripts/deploy-test.sh`, check that logging in, uploading a billing document and changing a ticket status still work on the test environment. That is the case with an empty allowed list, where everything relies on same-origin through nginx. Then set this to `resolved`.
