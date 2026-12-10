# 06: Restrict CORS to the app's own domain

**Status:** ready-for-agent

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

`SecurityConfig.corsConfigurationSource` (`:55-58`) allows any origin (`setAllowedOriginPatterns("*")`) together with `allowCredentials(true)`. It can't be exploited today, because the JWT travels in a header and not a cookie, but it would be the moment a cookie is added.

## What to build

- [ ] Allowed origins come from config (for example `app.cors.allowed-origins`, from `APP_BASE_URL`), with `http://localhost:3000` for local dev.
- [ ] `allowCredentials` off unless needed.
- [ ] Test: a request with `Origin: https://evil.example` gets no `Access-Control-Allow-Origin`; the app's own origin does.

## Comments
