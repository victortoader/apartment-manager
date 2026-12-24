# AGENTS.md - Apartment Manager Project Context

## Overview

Full-stack apartment management portal with JWT-based role-based access control.

## Tech Stack

- **Backend:** Java 21, Spring Boot 4.1.0, Gradle, Spring Security 7.1
- **Frontend:** React 18 + TypeScript (strict), Vite 8, React Router, 5 languages (EN/DE/FR/IT/RO)
- **Database:** H2 (local dev) / PostgreSQL 16 (Docker/production)
- **Auth:** JWT (jjwt 0.12.6), BCrypt, stateless sessions
- **Bill extraction:** Amazon Bedrock Nova 2 Lite via the Converse API (AWS SDK v2), async. Sends the PDF/image and reads back the document type (bill or proof), plus the amount due (bill) or amount paid (proof). Config: `app.bedrock.*` (`BEDROCK_ENABLED`, `BEDROCK_MODEL_ID` = EU inference profile `eu.amazon.nova-2-lite-v1:0` so documents are processed inside the EU, `BEDROCK_REGION`, default: the AWS profile region); credentials from the default AWS chain (EC2 instance role needs `bedrock:InvokeModel`). Files over 4.5 MB fail extraction (`ocrFailed`). PDFBox 3.0.3 is still used for inspection PDFs
- **Email:** Jakarta Mail IMAP (Gmail bill fetching, polling every 5 min)
- **Deployment:** Docker Compose, nginx reverse proxy, GitHub Actions CI/CD to EC2

## Roles

| Role | Permissions |
|------|-------------|
| OWNER | Full access: CRUD apartments, manage users, view audit logs, delete anything |
| ADMIN | Read/create apartments, manage tickets, upload bills, no delete |
| TENANT | View own apartment, create/upload tickets, upload bill proofs |

## Default Users

| Username | Password | Role |
|----------|----------|------|
| owner | from `DEFAULT_PASSWORD` env var | OWNER |
| admin | from `DEFAULT_PASSWORD` env var | ADMIN |
| tenant | from `DEFAULT_PASSWORD` env var | TENANT |
| tenant2 | from `DEFAULT_PASSWORD` env var | TENANT (created by the demo seed data, only when `APP_SEED_ENABLED=true`) |

**IMPORTANT:** Passwords are NOT hardcoded in source. They come from the `DEFAULT_PASSWORD` environment variable (with a local-dev fallback to the root `.env` file). The application fails fast at startup if neither is set. Never commit hardcoded passwords.

The same holds for secrets: `JWT_SECRET` (Base64, at least 32 bytes) is read the same way (env var, else root `.env`) and the app refuses to start without it; under the `postgres` profile it also refuses to start without `DB_PASSWORD`. There are no fallback values in the repo.

Demo seed data (`APP_SEED_ENABLED`, default `false`) is off in production and Docker Compose; `scripts/start-local.sh` and the e2e suite turn it on.

Backend internals (auth flow, authorization patterns, full API surface, file storage, test setup, conventions, quirks) are in `backend/AGENTS.md`.

## Key Backend Files

### Models
- `backend/src/main/java/com/apartmentmanager/model/Apartment.java` - Apartment entity with title, description, location, price, rooms, area, photoPaths, metadata, presentation
- `backend/src/main/java/com/apartmentmanager/model/BillPayment.java` - Bill entity with originalFileName, storedFileName, contentType, billType, documentType, extractedAmount, extractedCurrency, ocrConfidence, ocrFailed, amountConfirmed
- `backend/src/main/java/com/apartmentmanager/model/User.java` - User entity with username, password, role, email, apartment reference

### Services
- `backend/src/main/java/com/apartmentmanager/service/BillPaymentService.java` - Bill upload, OCR analysis, amount extraction. All uploads go through `uploadFromBytes()` (byte[]); the controller passes `file.getBytes()`, and `EmailFetchService` passes attachment bytes
- `backend/src/main/java/com/apartmentmanager/service/BillExtractionService.java` - Sends the file to Bedrock Nova 2 Lite and parses the JSON answer (amount, currency, self-reported confidence). One prompt classifies the document (bill/proof, plus the kind of bill from its content: monthly maintenance, electricity, TV/internet subscription or other costs) and extracts the amount (see Key Patterns).
- `backend/src/main/java/com/apartmentmanager/service/ExchangeRateService.java` - BNR daily rates as "1 EUR = x currency", cached
- `backend/src/main/java/com/apartmentmanager/service/EmailFetchService.java` - IMAP polling for Gmail, downloads attachments, saves as bills to first apartment
- `backend/src/main/java/com/apartmentmanager/service/UserService.java` - User CRUD, `@PostConstruct` creates default users only when DB is empty
- `backend/src/main/java/com/apartmentmanager/service/SeedDataService.java` - Seeds demo apartments, tenant2, tickets, contacts and notes (only when `app.seed.enabled=true`, set by `APP_SEED_ENABLED`, default `false`)
- `backend/src/main/java/com/apartmentmanager/service/AuditService.java` - Audit logging

### Controllers
- `backend/src/main/java/com/apartmentmanager/controller/BillPaymentController.java` - Bill CRUD, upload (documentType param optional), analyze, update amount, update document type
- `backend/src/main/java/com/apartmentmanager/controller/AuthController.java` - Login, /me, verify-password

### Security
- `backend/src/main/java/com/apartmentmanager/security/JwtAuthFilter.java` - JWT token validation
- `backend/src/main/java/com/apartmentmanager/security/SecurityConfig.java` - Spring Security config

## Key Frontend Files

Before writing or reviewing frontend code, read the Conventions in `frontend/AGENTS.md` (React rules, lint gate, vendored Vercel rule sets).

- `frontend/src/PaidBills.tsx` - Bill upload/view with document type selector, bill/proof labels (red/blue), per-month balance, summary section
- `frontend/src/ApartmentDetail.tsx` - Single apartment view, PaidBills in left column, Contacts in right column
- `frontend/src/ApartmentList.tsx` - Apartment dashboard with summary cards
- `frontend/src/locales/en.json` (and de/it/fr/ro) - All i18n keys

## Key Patterns

- Backend uses `Map<String, String>` request bodies for most endpoints, not typed DTOs
- OCR runs async on upload via `CompletableFuture.orTimeout(3, MINUTES)`; on failure → `ocrFailed=true`
- OWNER and ADMIN can see and edit OCR-extracted amounts on any billing document; a TENANT only on billing documents of their assigned apartment
- Document types: "bill" (red label) and "proof" (blue label). Nova detects it on upload (also for documents fetched by email); there is no selector. A document starts as an unconfirmed "bill" (`documentTypeUncertain=true`) and takes the detected type when extraction finishes, staying flagged (dashed label with "?") when the model is unsure (type unknown or confidence < 0.7). Clicking the label calls `PUT /bills/{id}/type`, flips it and confirms it; re-analysis then no longer changes the type. An explicit `documentType` upload param is still honored and counts as confirmed
- File access: only apartment photos are public. Every other file needs a login, a TENANT reaches only files of their assigned apartment (ticket photos only on tickets they created in that apartment; no applicant documents), and denials return 403. Each route serves only its own kind of file. The frontend loads protected files through `frontend/src/authFiles.tsx`. Details are in `backend/AGENTS.md`.
- A bill and a proof of payment with the same amount and currency are matched in the UI (`frontend/src/billMatching.ts`, computed client-side, not stored) and shown together in a green box with a "Paid" badge, in the bill's month. Equal amounts pair by closest upload time; each document is in at most one pair
- Balances in another currency also show their value in EUR in parentheses, at the official BNR (National Bank of Romania) reference rate. `ExchangeRateService` reads `https://curs.bnr.ro/nbrfxrates.xml` (the old www.bnr.ro address redirects to the home page), caches it for 4 hours and keeps the last rates if a refresh fails; `GET /api/exchange-rates` serves it. Config: `app.exchange-rates.enabled` (`EXCHANGE_RATES_ENABLED`), off in tests
- The apartment page shows only the newest month of billing documents with a link to `/apartments/:id/payments`, the payment history page (same header bar via `ApartmentHeader`, every month). The summary below covers all months
- An amount corrected by hand (`amountConfirmed`) is kept when the document is analyzed again. Totals over different currencies are converted to EUR (`frontend/src/billBalance.ts`), or listed per currency without a rate
- Bill list shows per-month balance (green=overpaid, red=unpaid)
- Summary section below bill list: Total Bills, Total Paid, Balance
- Photos are downscaled client-side (max 1920px longest side, JPEG q0.85) before upload via `frontend/src/imageUtils.ts` (`prepareImage`); HEIC/HEIF from iPhones are converted in-browser via `heic2any`. Applied to apartment, inspection-row, and ticket photo uploads. PDF/protocol/bill document uploads are NOT resized.

## Environment Variables

### Required for Production (EC2)

| SSM Parameter | Description |
|---------------|-------------|
| `/apartment-manager/DB_USERNAME` | PostgreSQL username |
| `/apartment-manager/DB_PASSWORD` | PostgreSQL password |
| `/apartment-manager/JWT_SECRET` | JWT signing secret |
| `/apartment-manager/DEFAULT_PASSWORD` | Password for all default users |

### Optional (Email Fetch)

| SSM Parameter | Description |
|---------------|-------------|
| `/apartment-manager/EMAIL_FETCH_ENABLED` | Set to `true` to enable |
| `/apartment-manager/EMAIL_FETCH_ADDRESS` | Gmail address |
| `/apartment-manager/EMAIL_FETCH_PASSWORD` | Gmail App Password |

### Optional (Bill extraction, Bedrock)

Read by `scripts/deploy.sh` / `deploy-test.sh`; when missing the app defaults apply.

| SSM Parameter | Description |
|---------------|-------------|
| `/apartment-manager/BEDROCK_ENABLED` | `false` turns extraction off (default `true`) |
| `/apartment-manager/BEDROCK_MODEL_ID` | Inference profile (default `eu.amazon.nova-2-lite-v1:0`); the instance role's Bedrock policy (`terraform/main.tf`, `bedrock_inference_profile`) must allow it |
| `/apartment-manager/BEDROCK_REGION` | Region to call (default: the instance's region) |

The backend runs in Docker, so the EC2 instance metadata hop limit must be 2 (set in `terraform/main.tf`), otherwise the container cannot read the instance role's credentials.

### Behind nginx (CORS, client IP, rate limit)

- `CORS_ALLOWED_ORIGINS` (`app.cors.allowed-origins`): origins allowed to call the API cross-origin. Default `http://localhost:3000` (local dev); docker-compose sets it to `APP_BASE_URL`. Production needs no entry, because nginx serves frontend and API on one origin.
- `server.forward-headers-strategy=native` (set by docker-compose as `SERVER_FORWARD_HEADERS_STRATEGY`, not in `application.properties`: the React dev proxy used locally and in e2e sends `X-Forwarded-Host: localhost:3000` with `Origin` rewritten to `:8080`, which the valve turns into a refused cross-origin request): the backend takes the client IP (audit log) from nginx's `X-Forwarded-For` and the scheme from `X-Forwarded-Proto`, trusting them only from private/loopback addresses. This relies on the backend port not being published (docker-compose `expose`, not `ports`).
- nginx limits `POST /api/applications` (the public application form) to 5 a minute per client IP, burst 5, 429 above. The zone is defined at the top of `nginx/default.conf` and `nginx/default.local.conf` (the HTTP-only config `deploy-test.sh` uses).

## Running locally

`scripts/start-local.sh` starts backend + frontend (flags `--postgres`, `--fresh`, `--profile`, `-h`). Details in `backend/AGENTS.md`, "Running locally".

## Deployment

- **CI/CD:** GitHub Actions on push to `main`
- **deploy.sh:** Fetches secrets from SSM, writes `.env`, runs `docker compose up -d --build`, truncates `users` table, restarts backend
- **User reset:** Every deployment truncates the users table and re-creates default users with current `DEFAULT_PASSWORD`
- **nginx:** `nginx/default.conf` (production, TLS) and `nginx/default.local.conf` (plain HTTP: local, and the test environment, where `deploy-test.sh` and `terraform/user_data.sh` copy it over `default.conf`) both set the security headers and the Content-Security-Policy (currently `-Report-Only`). The app loads nothing from other hosts; a new external host (font, map, CDN, iframe) must be added to the CSP in both files. `add_header` inside a `location` drops the server-level headers, so don't add one there. TLS 1.2/1.3 and HSTS are only in `default.conf`
- **Postgres port:** `db` publishes 5432 on `127.0.0.1` only (for `start-local.sh --postgres`); the backend uses `db:5432` on the Docker network. Never publish it on all interfaces. Scripts reach the database through `docker compose exec db ...`

## API Endpoints

The full endpoint list with who can call each one is in `backend/AGENTS.md` ("API surface").

## Planned Features

- **AI bill matching:** Use Amazon Bedrock (Nova Micro) to match bills to apartments based on bill content (~$0.00002/bill)
- Bill-to-apartment matching based on address/tenant name extraction from OCR text

## Testing

- Tests use H2 in-memory database (no external dependencies)
- Test password constant: `TEST_PASSWORD` comes from the `DEFAULT_PASSWORD` env var; the Gradle `test` task sets it to a random value
- Run: `./gradlew test` (from `backend/`)
- E2E tests (`frontend/`) never hardcode the password; they require `DEFAULT_PASSWORD` env var and fail fast if unset. Run: `DEFAULT_PASSWORD=... npm run test:e2e` (from `frontend/`)
- `./gradlew build` / `./gradlew check` also run the e2e suite (root `check` depends on `e2e`); `./gradlew e2e` runs it alone
- The Gradle `e2e` task boots the packaged backend from `backend/build/libs/*.jar` (via `frontend/scripts/start-backend.cjs`, using the Java 21 toolchain) so the suite never spawns a nested Gradle build
- The e2e tests rely on the demo seed data (Sunny Studio, Garden Flat, City Loft, ...). `frontend/playwright.config.cjs` starts the backend with `APP_SEED_ENABLED=true` and, when `JWT_SECRET` is unset, a random one for the run (also on CI)
- Skip e2e with `./gradlew build -PskipE2e` (or `-x e2e`); `-PskipE2e=false` forces it on. Put `skipE2e=true` in `~/.gradle/gradle.properties` to keep IDE builds fast
- E2E tests run on CI via `.github/workflows/deploy.yaml` (needs the `DEFAULT_PASSWORD` repository secret). CI runs `npm run test:e2e` directly, not `./gradlew e2e`, because the runner needs `playwright install --with-deps`

## Important Notes

- Never commit hardcoded passwords in source code
- Never commit/push without explicit user approval

## Agent skills

### Issue tracker

Issues live as local markdown files under `.scratch/<feature>/`. See `docs/agents/issue-tracker.md`.

### Triage labels

Default five-role vocabulary (needs-triage, needs-info, ready-for-agent, ready-for-human, wontfix), recorded as a `Status:` line in each issue file. See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: `GLOSSARY.md` + `docs/adr/` at the repo root (created lazily). See `docs/agents/domain.md`.

Use the `GLOSSARY.md` terms (billing document, proof of payment, assigned apartment, apartment document, etc.) in code, docs and tickets, in place of the terms it lists under _Avoid_.
