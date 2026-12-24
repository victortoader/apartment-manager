# 04: Restrict the public application upload

**Status:** ready-for-human

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

`POST /api/applications` is public (`SecurityConfig.java:45`). `ApplicationController.submit` (`:33`) stores any number of files, up to 10 MB each, of any type, keeping the uploader's extension (`.html`, `.exe`, ...) via `PhotoStorageService.store`. There is no rate limit. Anyone can fill the disk or drop malicious files that an OWNER or ADMIN later opens.

## What to build

- [x] Only PDF and images are accepted, checked by the file's first bytes (like `PhotoStorageService.storeImage`, plus `%PDF`). Anything else gets 400 and nothing is stored.
- [x] The stored extension comes from the detected type, not the uploader's file name.
- [x] At most N files per application (for example 5); more gets 400.
- [x] A failed upload doesn't leave the files already stored behind.
- [x] nginx: `limit_req` on `POST /api/applications`.
- [x] Tests first: an `.html` file is refused, a PDF and a JPEG are accepted, too many files are refused.

## Comments

**2026-12-24 (agent, branch `security-hardening-requests`):** Done in code, not yet checked on a deployed nginx.

- `ApplicationController.submit` accepts 1 to 5 files (`MAX_FILES`) and only PDF, JPEG or PNG, detected from the first bytes by `PhotoStorageService.documentExtension` (`%PDF`, `FF D8 FF`, the PNG signature). Anything else gets 400 `Only PDF, JPEG or PNG files are allowed`; more than 5 gets 400 `At most 5 files are allowed`. Everything is checked before anything is stored. The file name no longer matters: the stored name is `UUID + detected extension` (new `PhotoStorageService.store(file, extension)`), so `x.html` with PDF content is stored as `.pdf`.
- I kept the image list to JPEG and PNG, not every format `storeImage` takes (GIF, BMP, WebP, HEIC). `GET /applications/files/{name}` already serves those three with the right content type, and the BMP check (`BM`, 2 bytes) is too loose for a public upload.
- If storing or saving fails part-way, the files already stored are deleted again.
- Frontend (`ApplyModal.js`): the picker takes PDF/JPEG/PNG, stops at 5 files, and shows the new messages `application.fileTypes` (replaces `application.pdfOnly`) and `application.tooManyFiles` in all 5 locales.
- nginx: `limit_req` zone `application_submit` (5 a minute per client IP, burst 5, 429 above, POST only) at the top of `nginx/default.conf` and `nginx/default.local.conf` (the config `deploy-test.sh` uses), with an exact `location = /api/applications`.
- Tests: `ApplicationInputTest` (html refused, PDF+JPEG+PNG accepted with detected extensions, extension from content, 6 files refused, 5 accepted, a failure on the second file leaves no file in the uploads folder).

**Still needs a human:** nginx was not run here (no Docker). After `scripts/deploy-test.sh`, check `docker compose exec nginx nginx -t`, then send ~12 quick `POST /api/applications` from one IP and confirm the later ones get 429 while `GET /api/applications` (logged in as OWNER) is never limited. Run the e2e suite (`apply.spec.js`). Then set this to `resolved`.
