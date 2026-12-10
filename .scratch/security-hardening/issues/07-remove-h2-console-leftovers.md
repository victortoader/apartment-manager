# 07: Remove the H2 console leftovers from the security config

**Status:** ready-for-agent

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

`SecurityConfig.java` permits `/h2-console/**` and disables frame protection for the whole app (`frameOptions.disable()`), only for the H2 console. The console isn't enabled (`spring.h2.console.enabled` is not set), so both lines only weaken the app: every page can be framed (clickjacking).

## What to build

- [ ] Remove `.requestMatchers("/h2-console/**").permitAll()`.
- [ ] Remove `frameOptions.disable()` (default `DENY`), or use `sameOrigin()` if a page in the app frames another (check PDF previews).
- [ ] Test: responses carry `X-Frame-Options`.

## Comments
