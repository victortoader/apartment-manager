# 08: Add security headers and TLS settings to nginx

**Status:** ready-for-agent

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

`nginx/default.conf` sets no security headers and leaves TLS versions and ciphers at nginx defaults.

## What to build

In the 443 server block:

- [x] `Strict-Transport-Security "max-age=31536000; includeSubDomains" always`
- [x] `X-Content-Type-Options nosniff always`
- [x] `Referrer-Policy strict-origin-when-cross-origin always`
- [x] A `Content-Security-Policy` that the React app works with (start with `Content-Security-Policy-Report-Only` and check the browser console; `heic2any` may need `blob:` / `worker-src`).
- [x] `ssl_protocols TLSv1.2 TLSv1.3;`
- [x] `server_tokens off;`
- [ ] Checked on the test environment, for example with securityheaders.com and SSL Labs.

## Comments

**2026-12-24 (agent):** Implemented on branch `security-hardening-nginx-docker` (not committed yet).

- `nginx/default.conf`, 443 block: one grouped section after the certificate lines with `server_tokens off`, `ssl_protocols TLSv1.2 TLSv1.3`, HSTS, `X-Content-Type-Options`, `Referrer-Policy` and `Content-Security-Policy-Report-Only`, all `always`. Neither `location` block sets an `add_header`, so both inherit them. `server_tokens off` is also in the port-80 redirect block. `/api/` hides Spring Security's own `X-Content-Type-Options` (`proxy_hide_header`), so the header isn't sent twice.
- `nginx/default.local.conf` got the same headers minus HSTS and `ssl_protocols`. `deploy-test.sh` and `terraform/user_data.sh` copy it over `default.conf`, so without this the test environment would show none of the headers.
- CSP: `default-src 'self'; script-src 'self' 'unsafe-eval'; worker-src 'self' blob:; style-src 'self'; img-src 'self' blob: data:; font-src 'self'; connect-src 'self'; object-src 'none'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'`.
  - The frontend loads nothing from other hosts, and `public/index.html` has no inline script or style. CRA 5 has no runtime chunk to inline.
  - `img-src blob: data:` covers the `authFiles.js` object URLs, upload previews, and the signature pad's `toDataURL`.
  - `worker-src blob:` and `'unsafe-eval'` are for heic2any. It starts its decoder in a worker built from a blob: URL, the worker inherits the page's policy, and its libheif/emscripten code calls `new Function()`. Dropping `'unsafe-eval'` would mean converting HEIC somewhere other than the browser.
- nginx syntax not validated: Docker was not running.

Still needs a human (Status stays until then):
1. Deploy to the test environment with `scripts/deploy-test.sh`. It deploys `main`, so merge first or deploy the branch.
2. Open the browser console and look for CSP report-only violations while you:
   - log in and open an apartment
   - view a protected photo
   - open a PDF billing document (it opens in a new tab from a blob: URL; check that `object-src 'none'` doesn't block Chrome's PDF viewer)
   - upload a HEIC photo
   - sign an inspection
   - open a public presentation page
3. Run securityheaders.com against the test environment. Run SSL Labs against production only, because the test environment is HTTP.
4. When there are no violations, rename `Content-Security-Policy-Report-Only` to `Content-Security-Policy` in both nginx files.
