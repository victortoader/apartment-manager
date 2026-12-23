# WhatsApp alert to tenants when a document is uploaded

Status: ready-for-agent
Blocked by: tenant phone number and WhatsApp opt-in (separate story, not written yet; see "Dependency" below)

## Problem Statement

When a billing document is added to an apartment, its tenants are told only by email (`EmailNotificationService.notifyDocumentUploaded`, called from `BillPaymentService.uploadFromBytes`). Apartment documents trigger no alert at all. Tenants read WhatsApp much sooner than email, so a new bill to pay can sit unnoticed for days.

## Solution

Send each tenant of the apartment a WhatsApp message when a document is uploaded to it, whether an owner, admin or tenant uploaded it or it was fetched by email. When the document is a bill, the message says it is a bill to pay and carries the amount.

Build the alert so the sending channel can be swapped: one "send alert to tenant" step with a WhatsApp sender behind it, so an SMS sender can be added later (as a separate story) without touching the trigger, the recipients or the tenant's phone number and opt-in.

## Behaviour

### Trigger

Every upload to an apartment:

- every **billing document** (bill or proof of payment), including those fetched by email (`EmailFetchService`);
- every **apartment document**, of any kind (handover protocol, bills, photos, other).

### Recipients

- Every tenant whose assigned apartment is the document's apartment.
- **Not** the tenant who uploaded the document.
- Only tenants with a phone number and a recorded WhatsApp opt-in (provided by the blocking story).

### Message

Two Meta-approved **utility** templates, **Romanian only** for now. Both have a URL button to `{base-url}/apartments/{apartmentId}`, reusing `app.email.notify.base-url`.

| Template | Used for | Variables | Sent |
|----------|----------|-----------|------|
| `bill_to_pay` | A billing document of type **bill** | apartment title, file name, amount + currency | After extraction finishes (done, failed or timed out, at most 3 minutes) |
| `new_document` | A **proof of payment**, and every **apartment document** (an apartment document of kind "bills" has no amount and is not a billing document, so it uses this template) | apartment title, file name | Right after upload |

- Every bill counts as "to be paid by the tenant", whatever its bill type; no new "who pays" flag.
- If extraction fails or finds no amount, `bill_to_pay` is still sent, with the amount replaced by a fixed text pointing to the portal (for example "vezi portalul").
- The document type used is the one known when extraction finishes. A document whose type is still uncertain (`documentTypeUncertain`) is treated as a bill.
- Template text is fixed by Meta approval. A variable must not change the meaning of the message, which is why there are two templates rather than one.

### Provider and configuration

- **AWS End User Messaging Social**, `SendWhatsAppMessage` (AWS SDK v2), credentials from the default AWS chain (EC2 instance role, like Bedrock).
- Region: own setting `app.whatsapp.region` (`WHATSAPP_REGION`), default **`eu-central-1`** (Frankfurt). The app runs in `eu-north-1`, where the service does not appear to be available; keep alert data inside the EU. Check the live Regional availability page once when setting it up.
- The WhatsApp Business account and the dedicated sender number are registered in that region; the sender's phone number id is a setting (`app.whatsapp.origination-phone-number-id`, SSM `/apartment-manager/WHATSAPP_ORIGINATION_PHONE_NUMBER_ID`).
- `terraform/main.tf`: allow `social-messaging:SendWhatsAppMessage` on that phone number for the instance role.
- On/off switch: `app.whatsapp.notify.enabled` (`WHATSAPP_NOTIFY_ENABLED`), **off by default and off in tests**. Read by `scripts/deploy.sh` / `deploy-test.sh` from SSM like the Bedrock settings.

### Independence and failures

- WhatsApp and email are independent: each has its own switch, and a failure in one never stops the other.
- Sending runs off the request thread (like the email), so an upload never waits on or fails because of an alert.
- A failed send is logged as a warning, as the email does. No retry, no stored status, nothing in the UI. Delivery events (SNS) are ignored for now.

### Email change in this story

- The document-uploaded email no longer goes to the tenant who uploaded the document. Nothing else about the email changes.

## Dependency

This story cannot be used until a separate story provides, for each tenant:

- a phone number (E.164) and a WhatsApp opt-in with the time it was given (consent evidence Meta requires);
- who enters them (the parked question: tenant on a profile page, or owner/admin);
- storage that survives deploys. Today `scripts/deploy.sh` truncates the `users` table on every deployment, which would wipe phone numbers and opt-ins (and already wipes real tenants' email addresses).

Until then, the sender can be built and tested against a tenant with no phone number (no message sent) and with a stubbed phone number in tests.

## Decisions

- **Channel:** WhatsApp through the official WhatsApp Business Platform. Unofficial WhatsApp Web automation (whatsapp-web.js, Baileys) is ruled out: it breaks WhatsApp's terms and the number can be banned.
- **Sender number:** a dedicated virtual number, not the owner's personal WhatsApp. It must be able to receive the one-time verification SMS or voice call.
- **Cost:** Meta Business account is free; each delivered utility template to a Romanian number is about $0.03 (check the rate card), plus a small AWS fee. Well under $1 a month at current volume. Accepted.
- **Provider:** AWS End User Messaging Social, over Meta Cloud API directly (long-lived token to manage) and Twilio (markup, another account).
- **Opt-in required:** messages are business-initiated, so only approved templates, only to tenants who opted in.
- **SMS:** not in this story. The design must allow an SMS sender later (AWS End User Messaging SMS, about $0.06–0.07 a message to Romania).

## Out of Scope

- SMS sender (later story, same alert design).
- Entering and storing the tenant's phone number and opt-in, and fixing the users truncate on deploy (blocking story).
- Alerts to the owner or admins.
- Templates in other languages / per-tenant language.
- Making the email follow the new rules (apartment documents, amount, waiting for extraction).
- Retries, delivery status tracking, showing alert status in the UI.

## Comments

**2026-12-23, grilling session.** Open questions resolved:

1. Scope: all documents (billing documents and apartment documents); a bill says it is a bill to pay, with the file name and the amount.
2. Provider: AWS End User Messaging Social, region eu-central-1.
3. Phone number and opt-in: parked, moved to a separate blocking story.
4. Skip the uploader: yes, for WhatsApp and email.
5. Independent channels: own switch, off by default, failures don't affect each other (default taken, user had no preference).
6. Template language: Romanian only.
7. Timing: bill alerts wait for extraction; everything else is sent right away.
8. Failures: log only.
