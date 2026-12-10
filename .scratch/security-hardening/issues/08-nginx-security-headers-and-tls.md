# 08: Add security headers and TLS settings to nginx

**Status:** ready-for-agent

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

`nginx/default.conf` sets no security headers and leaves TLS versions and ciphers at nginx defaults.

## What to build

In the 443 server block:

- [ ] `Strict-Transport-Security "max-age=31536000; includeSubDomains" always`
- [ ] `X-Content-Type-Options nosniff always`
- [ ] `Referrer-Policy strict-origin-when-cross-origin always`
- [ ] A `Content-Security-Policy` that the React app works with (start with `Content-Security-Policy-Report-Only` and check the browser console; `heic2any` may need `blob:` / `worker-src`).
- [ ] `ssl_protocols TLSv1.2 TLSv1.3;`
- [ ] `server_tokens off;`
- [ ] Checked on the test environment, for example with securityheaders.com and SSL Labs.

## Comments
