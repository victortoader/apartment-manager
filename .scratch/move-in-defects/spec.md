# Tenant records defects during a move-in window

Status: needs-info

## Problem Statement

When a tenant moves in, defects they find in the first weeks (scratches, broken fittings, stains) are not recorded anywhere in the portal. Inspections and the handover protocol are filled in only by the owner or an admin; tickets are repair requests. So there is no record, made by the tenant, of the condition the apartment was in when they moved in.

## Solution (draft)

The admin opens a **defect window** for an apartment from the portal and sets until when it is open (by default about 2 weeks). While it is open, the tenant can record defects of the apartment. After the deadline, the tenant can no longer record defects.

## What exists today (facts)

- **Tickets** (`Ticket`): repair requests created by tenants, with photos; statuses NEW, IN_PROGRESS, DONE, REJECTED.
- **Inspections** (`Inspection`, sections, rows with status and photos): move-in/move-out check, OWNER/ADMIN only, producing a signed handover protocol PDF.
- No move-in date is stored for a tenant.
- There is no page called "manage dashboard". Admins have the apartment list (`ApartmentList.js`) and the apartment page (`ApartmentDetail.js`, `ApartmentHeader`). User management is OWNER only.

## Open questions

Asked on 2026-12-23, not answered yet. Recommended answers in italics.

1. **Purpose:** documenting the condition at move-in (protects the deposit, complements the handover protocol), or repair requests (already covered by tickets)? _Documenting the condition; a defect that needs repair can become a ticket later._
2. **Per apartment or per tenant:** the admin opens the window for an apartment, and every tenant assigned to it can record defects? _Yes, per apartment; each defect records who entered it._
3. **Where the admin turns it on:** on the apartment page (`ApartmentHeader`, OWNER/ADMIN), plus a "defect list open until …" badge on the apartment's card in the list? _Yes._
4. **Deadline:** a date, default today + 14 days, open until the end of that day (Romanian time); admin or owner can extend it or close it early? _Yes._
5. **Before / after the deadline:** before, the tenant adds, edits and deletes their own defects; after, read-only for the tenant, still visible; OWNER/ADMIN keep full access? _Yes._
6. **Telling the tenant:** email when the window opens (WhatsApp later, through the WhatsApp alert story); no reminder before the deadline for now? _Yes; a reminder needs a scheduler, separate story._

## Later rounds (depend on the answers above)

- What a defect holds: room/location, description, photos (how many, downscaled via `prepareImage`)?
- Link to the handover protocol: shown with the move-in inspection, or added to the protocol PDF?
- Does the owner/admin respond to each defect (acknowledged / disputed)?
- Name in `GLOSSARY.md` (defect, defect window) and what to avoid.
- Access rules for defect photos (same pattern as ticket photos, see `backend/AGENTS.md`).
- What happens to the list when the tenant is unassigned or the apartment is deleted.

## Out of Scope

- (to be decided)

## Comments
