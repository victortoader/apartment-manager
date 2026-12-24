# 07: Remove the H2 console leftovers from the security config

**Status:** resolved

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

`SecurityConfig.java` permits `/h2-console/**` and disables frame protection for the whole app (`frameOptions.disable()`), only for the H2 console. The console isn't enabled (`spring.h2.console.enabled` is not set), so both lines only weaken the app: every page can be framed (clickjacking).

## What to build

- [x] Remove `.requestMatchers("/h2-console/**").permitAll()`.
- [x] Remove `frameOptions.disable()` (default `DENY`), or use `sameOrigin()` if a page in the app frames another (check PDF previews).
- [x] Test: responses carry `X-Frame-Options`.

## Comments

**2026-12-24 (agent, branch `security-hardening-startup-config`, not committed):**

Both lines are removed from `SecurityConfig`, so Spring Security's default `X-Frame-Options: DENY` applies. `DENY` rather than `sameOrigin()`: the frontend has no `iframe`, `embed` or `object`; billing documents and other protected files are fetched and opened as `blob:` URLs (`authFiles.js`, `PaidBills.openBillFile`). `SecurityTest` checks `X-Frame-Options: DENY` on a logged-in and a public response, and that `/h2-console/` now needs a login (403). Nothing left for a human beyond the normal e2e run before merging.
