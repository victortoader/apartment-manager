# 04: Rename frontend/AGENT.md to frontend/AGENTS.md and bring it up to date

**What to build:** An agent working in the frontend automatically gets an accurate frontend guide. `frontend/AGENT.md` (no "s") is never loaded by any tool, the same problem ticket 02 fixed for the backend, and parts of it are out of date since the security fixes.

**Blocked by:** None.

**Status:** resolved

- [x] Every section checked against the current frontend code; anything no longer true is dropped or corrected.
- [x] File renamed to `frontend/AGENTS.md` (via `git mv`, keeps history); `frontend/AGENT.md` no longer exists.
- [x] Describes how protected files are loaded (`authFiles.js`), matching the new access rules.
- [x] No duplication with the root or backend `AGENTS.md`; uses `GLOSSARY.md` terms.
- [x] No code changes.

## Comments

- 2026-11-25: Done. Corrected: `App.css` size (2269 → ~3700 lines), source files and routes (added ManagePhotos, InspectionForm, SignaturePad, ApartmentApplications, PresentationList, ApplyModal, authFiles, imageUtils), billing document upload is open to all roles, presentation editing is OWNER/ADMIN, `LanguageSwitcher` copies are in 6 files, `test:e2e` script exists. Dropped: `handlePhotoUpload` quirk (moved to ManagePhotos), `.npmrc` quirk (it only sets `legacy-peer-deps`), the single-inline-style line number. Added: "Protected files" section for `authFiles.js`.
