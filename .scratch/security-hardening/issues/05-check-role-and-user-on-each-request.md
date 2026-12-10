# 05: Deleted or demoted users lose access right away

**Status:** needs-triage

**Blocked by:** None.

Spec: `../spec.md`

## Problem

`JwtAuthFilter` takes the role from the token (`JwtUtil.getRoleFromToken`) and never checks the database. A deleted user, or one whose role changed, keeps their old access until the token expires (up to 24 hours, `app.jwt.expiration-ms`).

## What to build

Decide (needs a human) between:

- Look up the user on each request: reject the token if the user no longer exists, and use the role from the database. One indexed query per request.
- Or shorten the token lifetime (for example 1 hour) and accept the gap.

Then:

- [ ] Test first: after deleting a user, their token gets 401; after changing a role, the new role applies.

## Comments
