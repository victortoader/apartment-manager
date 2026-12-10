# 10: Log the real client IP in the audit log

**Status:** ready-for-agent

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

Behind nginx, `request.getRemoteAddr()` (`AuthController.java:35`, and any other audit call that records an IP) returns nginx's container address. Failed logins in the audit log can't be traced to a client, which also makes brute-force attempts invisible.

## What to build

- [ ] Set `server.forward-headers-strategy=native` (or `framework`) so Spring reads `X-Forwarded-For` from nginx, which already sends it.
- [ ] Only trust the header from the nginx proxy (Tomcat's `RemoteIpValve` trusts private addresses by default, which fits the Docker network). A client must not be able to fake its IP by sending its own `X-Forwarded-For` straight to the backend; the backend port is not published, so only nginx can reach it.
- [ ] Test: a login with `X-Forwarded-For: 203.0.113.5` from a trusted proxy records `203.0.113.5`.

## Comments
