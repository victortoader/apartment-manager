# 04: Restrict the public application upload

**Status:** ready-for-agent

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

`POST /api/applications` is public (`SecurityConfig.java:45`). `ApplicationController.submit` (`:33`) stores any number of files, up to 10 MB each, of any type, keeping the uploader's extension (`.html`, `.exe`, ...) via `PhotoStorageService.store`. There is no rate limit. Anyone can fill the disk or drop malicious files that an OWNER or ADMIN later opens.

## What to build

- [ ] Only PDF and images are accepted, checked by the file's first bytes (like `PhotoStorageService.storeImage`, plus `%PDF`). Anything else gets 400 and nothing is stored.
- [ ] The stored extension comes from the detected type, not the uploader's file name.
- [ ] At most N files per application (for example 5); more gets 400.
- [ ] A failed upload doesn't leave the files already stored behind.
- [ ] nginx: `limit_req` on `POST /api/applications`.
- [ ] Tests first: an `.html` file is refused, a PDF and a JPEG are accepted, too many files are refused.

## Comments
