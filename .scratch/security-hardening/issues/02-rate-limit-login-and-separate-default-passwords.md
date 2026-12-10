# 02: Rate-limit login and stop sharing one password across default users

**Status:** needs-triage

**Blocked by:** None.

Spec: `../spec.md`

## Problem

- `POST /api/auth/login` and `POST /api/auth/verify-password` (`AuthController.java`) have no rate limit or lockout.
- `owner`, `admin`, `tenant` and `tenant2` all get the single `DEFAULT_PASSWORD`, and their usernames are public in `AGENTS.md`. One guessed password gives OWNER access.

## What to build

- [ ] nginx: `limit_req` on `/api/auth/` in `nginx/default.conf` (for example 5 requests/minute per IP with a small burst), returning 429.
- [ ] Decide (needs a human): how default users get their passwords. Options: one SSM parameter per user (`OWNER_PASSWORD`, ...), or keep `DEFAULT_PASSWORD` only for non-owner users, or stop re-creating users on every deploy.
- [ ] Implement the chosen option in `UserService`, `SeedDataService`, `scripts/deploy*.sh` and the docs.

## Comments
