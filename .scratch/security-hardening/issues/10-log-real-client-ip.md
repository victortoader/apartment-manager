# 10: Log the real client IP in the audit log

**Status:** ready-for-human

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

Behind nginx, `request.getRemoteAddr()` (`AuthController.java:35`, and any other audit call that records an IP) returns nginx's container address. Failed logins in the audit log can't be traced to a client, which also makes brute-force attempts invisible.

## What to build

- [x] Set `server.forward-headers-strategy=native` (or `framework`) so Spring reads `X-Forwarded-For` from nginx, which already sends it.
- [x] Only trust the header from the nginx proxy (Tomcat's `RemoteIpValve` trusts private addresses by default, which fits the Docker network). A client must not be able to fake its IP by sending its own `X-Forwarded-For` straight to the backend; the backend port is not published, so only nginx can reach it.
- [x] Test: a login with `X-Forwarded-For: 203.0.113.5` from a trusted proxy records `203.0.113.5`.

## Comments

**2026-12-24 (agent, branch `security-hardening-requests`):** Done in code, not yet checked on a deployment.

- `server.forward-headers-strategy=native` in `application.properties` (and the test properties). Tomcat's `RemoteIpValve` replaces `getRemoteAddr()` with the `X-Forwarded-For` client address. It only trusts the header when the direct peer is in Spring Boot's default internal proxies (in Boot 4 a CIDR list: 10/8, 172.16/12, 192.168/16, 100.64/10, 169.254/16, 127/8, fc00::/7, fe80::/10, ::1). nginx on the Docker network is in that list. The valve walks the header from the right and stops at the first untrusted address. Because nginx appends the peer it sees (`$proxy_add_x_forwarded_for`), a value the client forges on the left is ignored.
- I chose `native` over `framework`. `framework` (Spring's `ForwardedHeaderFilter`) trusts the headers from anyone, so it would need its own allowlist. `native` has the proxy check built in.
- `AuthController` (login, failed login) is the only place that records an IP (grep for `getRemoteAddr` / `ipAddress`); it needed no code change.
- nginx already sends `X-Forwarded-For` and `X-Forwarded-Proto` in both `nginx/default.conf` and `nginx/default.local.conf`.
- Tests: `ClientIpAuditTest` runs against the real embedded Tomcat (`RANDOM_PORT` + `java.net.http.HttpClient` from 127.0.0.1), because MockMvc bypasses the valve. It covers a login and a failed login with `X-Forwarded-For: 203.0.113.5`, which record `203.0.113.5`. A forged `198.51.100.7, 203.0.113.5` records `203.0.113.5`, and no header records `127.0.0.1`. The configured valve trusts `172.18.0.5` but not `203.0.113.5` or `8.8.8.8`. With `SERVER_FORWARDHEADERSSTRATEGY=none`, 4 of the 5 tests fail, so they really depend on the setting.

**Still needs a human:** after `scripts/deploy-test.sh`, log in once with a wrong password and check in the audit log (OWNER, `/audit`) that the entry shows your public IP, not a `172.x` Docker address. The backend must keep using `expose` and not `ports` in `docker-compose.yml`, so that only nginx can reach it. Then set this to `resolved`.
