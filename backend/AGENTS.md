# Backend Agent Guide

Backend-specific context. Project-wide context (tech stack, roles, default users, env vars, deployment, key files) is in the root `AGENTS.md`; domain terms are in `GLOSSARY.md`.

## Package layout

```
backend/src/main/java/com/apartmentmanager/
├── controller/   # REST controllers + GlobalExceptionHandler, ApartmentSummaryDto, PresentationDto (records)
├── model/        # JPA entities, Lombok @Getter/@Setter/@NoArgsConstructor
├── repository/   # JpaRepository interfaces + custom @Query (LEFT JOIN FETCH against N+1)
├── service/      # @Service classes
├── knowledge/    # Read from the ontology (knowledge/ontology/): Vocabulary (generated vocabulary.json), Constraints, ApartmentConstraints, PdfLabels, InvalidInputException
├── audit/        # @Audited annotation + AuditAspect
├── security/     # JwtAuthFilter, JwtUtil, SecurityConfig, CustomUserDetailsService
└── util/         # DefaultPassword (see root AGENTS.md, "Default Users")
```

## Auth flow

1. `POST /api/auth/login` with `{ username, password }` returns `{ token, id, username, role, apartmentId? }`. A failed login returns 401 `{ error: "Invalid credentials" }`.
2. Every later request sends `Authorization: Bearer <token>`.
3. `JwtAuthFilter` lets `OPTIONS` through, validates the token with `JwtUtil` and sets authority `ROLE_<role>`. A missing or invalid token on a protected route gets 403 from Spring.
4. `JwtUtil`: HMAC key from `app.jwt.secret` (Base64), claims `sub` = username and `role`, expiry `app.jwt.expiration-ms` (24h).

## Authorization: two patterns

**1. `@PreAuthorize`** for role-only rules, e.g. `hasRole('OWNER')` (deletes, user management, audit, contact create/update/delete) and `hasAnyRole('OWNER','ADMIN')` (apartment create, notes, inspections, ticket status/unread, applications list).

**2. Inline tenant check** for anything scoped to a tenant's **assigned apartment**. OWNER and ADMIN pass; a TENANT passes only on their assigned apartment:

```java
User user = userRepository.findByUsername(auth.getName()).orElseThrow();
if (user.getRole() == Role.TENANT) {
    if (user.getApartment() == null || !user.getApartment().getId().equals(apartmentId)) {
        return ResponseEntity.status(403).build();
    }
}
```

When the path has a child id (e.g. a billing document id) rather than the apartment id, compare against the child's apartment (see `BillPaymentController.updateBillAmount`). Tickets use a different rule: a tenant opens only tickets they created, while the ticket's apartment is still their assigned apartment (`TicketController.isOpenTo`).

## API surface

Paths are under `/api`. "Tenant check" = pattern 2 above.

| Area | Endpoint | Access |
|---|---|---|
| Auth | `POST /auth/login` | Public |
| | `GET /auth/me`, `POST /auth/verify-password` | Logged in |
| Apartments | `GET /apartments`, `GET /apartments/summary` | Logged in (tenant sees only their assigned apartment) |
| | `GET /apartments/{id}` | Logged in, tenant check (a denied tenant gets 500, not 403) |
| | `POST /apartments` | OWNER/ADMIN |
| | `DELETE /apartments/{id}`, `PUT /{id}/metadata`, photo delete / set main | OWNER |
| | `PUT /{id}/details`, `PUT /{id}/presentation` | OWNER/ADMIN |
| | `GET /{id}/presentation`, `GET /apartments/presentation-list` | **Public** |
| Apartment photos | `POST /apartments/{id}/photos` | Tenant check |
| | `GET /apartments/photos/{fileName}` | **Public**, apartment photos only |
| Apartment documents | `GET /apartments/{id}/protocols` | Tenant check (a denied tenant gets an empty list, not 403) |
| | `POST /apartments/{id}/protocols` | Tenant check |
| | `GET /apartments/protocols/{fileName}` | Tenant check (on the apartment document's apartment) |
| | `DELETE /apartments/protocols/{id}` | OWNER |
| Billing documents | `GET /apartments/{id}/bills` | Tenant check |
| | `POST /apartments/{id}/bills` (params `file`, `billType`, optional `documentType`; omitted = detected by Nova) | Tenant check |
| | `GET /bills/{fileName}` | Tenant check (on the billing document's apartment) |
| | `PUT /bills/{id}/amount` (body `{ amount, currency }`) | Tenant check (on the billing document's apartment) |
| | `PUT /bills/{id}/type` (body `{ documentType: "bill" | "proof" }`, confirms the type) | Tenant check (on the billing document's apartment) |
| | `POST /bills/{id}/analyze` (re-runs extraction) | OWNER/ADMIN |
| | `DELETE /bills/{id}` | OWNER |
| Tickets | `GET`/`POST /apartments/{id}/tickets` | Tenant check |
| | `GET /tickets/{id}` | Tenant: own tickets of the assigned apartment |
| | `POST /tickets/{id}/photos` (images only) | Tenant: own tickets of the assigned apartment, max 5 photos |
| | `GET /tickets/photos/{fileName}` | Tenant: own tickets of the assigned apartment |
| | `GET /tickets` (also marks every ticket read for the caller), `/tickets/unread`, `/tickets/unread/count`, `POST /tickets/{id}/read`, `PATCH /tickets/{id}` (body `{ status }`) | OWNER/ADMIN |
| Exchange rates | `GET /exchange-rates` (BNR rates, `{ base: "EUR", date, source, rates }`) | Logged in |
| Contacts | `GET /apartments/{id}/contacts` | Tenant check |
| | `POST /apartments/{id}/contacts`, `PUT`/`DELETE /contacts/{id}` | OWNER |
| Notes | all `/apartments/{id}/notes`, `/notes/{id}` | OWNER/ADMIN |
| Inspections | all `/inspections/**` and `/apartments/{id}/inspections` | OWNER/ADMIN (`DELETE /inspections/{id}` OWNER) |
| | `GET /inspections/{id}/photos` (all photos as a zip) | OWNER/ADMIN. There is no single inspection photo download route |
| Applications | `POST /applications` | **Public** |
| | `GET /applications`, `/applications/counts` | OWNER/ADMIN |
| | `GET /applications/files/{fileName}` | OWNER/ADMIN |
| Users | `GET`/`POST /users`, `DELETE /users/{id}`, `PUT /users/{id}/apartment` (body `{ apartmentId }`), `PUT /users/{id}/email` (body `{ email }`) | OWNER |
| Audit | `GET /audit?username=` | OWNER |

**Access rules** (from `.scratch/security-fixes/spec.md`):

- OWNER and ADMIN reach everything, on every apartment.
- A TENANT reaches only what belongs to their **assigned apartment**, based on the current assignment only. A previous apartment gives no access.
- Ticket photos follow the ticket rule: a tenant sees them only on tickets they created in their assigned apartment.
- Applicant documents: OWNER and ADMIN only.
- Only apartment photos are public, because the public presentation pages need them. Every other file route needs a login.
- A denied tenant gets **403**. The exceptions are listed in the table above and under Known quirks.

## Request bodies and validation

- Exceptions to the `Map` request-body pattern (root `AGENTS.md`, Key Patterns): `ApartmentController.create` (`@Valid @RequestBody Apartment`), `updateMetadata` (`List<String>`), presentation update (raw `String`), file uploads (`@RequestParam("file") MultipartFile`).
- Validation is manual and inline, e.g. `return ResponseEntity.badRequest().body(Map.of("error", "Title is required"));`.

## Audit logging

Mutating endpoints are annotated with `@Audited(action = "...", message = "...")`. `AuditAspect` writes the entry; the message can reference path variables and body fields (e.g. `{body['name']}`, `#{id}`). Only `AuthController` (login, failed login) calls `AuditService.log` directly and records the IP address; aspect entries have no IP.

## Database

- Dev/test: H2 in-memory (`jdbc:h2:mem:apartments`), `ddl-auto=update`.
- Production: PostgreSQL via profile `postgres` (`application-postgres.properties`, `DB_USERNAME`/`DB_PASSWORD`).
- Schema is generated by Hibernate; there are no migrations.
- `UserService.init()` creates owner/admin/tenant when the users table is empty. `SeedDataService` (only when `app.seed.enabled=true` and there are no apartments) seeds two apartments, `tenant2`, tickets, contacts, notes, placeholder PNGs (raw bytes compressed with `java.util.zip.Deflater`, no image library).

## File storage

- Every stored file (apartment photos, apartment documents, ticket and inspection photos, applicant documents, billing documents) goes into one shared `uploads/` folder, named `UUID + original extension`. Max upload 10MB. Docker mounts it as a named volume.
- `PhotoStorageService` reads the Spring property `app.upload.dir`. `BillPaymentService` and `SeedDataService` read the JVM system property `app.upload.dir` instead, so in tests billing documents land in `./uploads`, not the test temp folder.
- Every file route serves only its own kind of file. It first looks the name up in that kind's records (e.g. `ApartmentService.isApartmentPhoto`, `BillPaymentService.findByStoredFileName`, `TicketService.findByPhotoPath`) and returns 404 for a name of another kind, before running any access check.
- Names are resolved with `PhotoStorageService.resolveInside`, which refuses any name that escapes the uploads folder. A new file route must do both: check the kind, then call `resolveInside`.

## Error handling

`GlobalExceptionHandler`: `AccessDeniedException` gives 403 `{ error: "Access denied" }`, and `InvalidInputException` (a broken ontology constraint) gives 400 `{ error }`, and any other `RuntimeException` gives 500 `{ error: <message> }`. Services otherwise throw `RuntimeException` with a message. An invalid enum value that no constraint checks ends up as 500.

## Running locally

`scripts/start-local.sh` starts backend + frontend (Git Bash on Windows, macOS, Linux); Ctrl+C stops both. It loads the root `.env`, waits for the backend before starting the frontend, and runs `bootRun` with `--no-daemon` so the stop can kill the whole process tree.

| Flag | Effect |
|---|---|
| (none) | Backend on H2 + frontend |
| `--postgres` | Starts the `db` service (Docker), waits for `pg_isready`, runs the `postgres` profile. Data is kept across restarts |
| `--fresh` | With `--postgres` only: `docker compose down -v` first, wiping the local database |
| `--profile` | Java Flight Recorder on the app JVM (`bootRun -Pjfr`); `backend-recording.jfr` is saved in the repo root on stop |

Backend only: `./gradlew :backend:bootRun` (H2), or with `--args='--spring.profiles.active=postgres'` after `docker compose up db`. `docker compose up --build` runs the full stack behind nginx (:80/:443).

## Testing

- `./gradlew :backend:test` (password handling: root `AGENTS.md`, Testing).
- Extend `AbstractIntegrationTest`: `@SpringBootTest(MOCK)` + `@Transactional` (rolls back per test), MockMvc with Spring Security, a `@TempDir` set as `app.upload.dir`.
- Helpers: `bearer(username)` (real JWT), `createApartment(title)`. Users owner/admin/tenant exist. Assign a tenant with `tenant.setApartment(apt)` + save, then `entityManager.flush()` and `clear()` before HTTP calls.
- Tests are mostly flat classes. Use `@Nested` groups (as in `TicketTest`, `ApartmentTest`) when one class covers several endpoints.
- JSON in tests is Jackson 3 (`tools.jackson.databind.ObjectMapper`), not `com.fasterxml`.
- Every access check gets at least one test where a tenant is denied (a different assigned apartment) and one where they're allowed.

## Code conventions

- Controllers and services use `@RequiredArgsConstructor` with `private final` fields (constructor injection). Field `@Autowired` is fine in tests only.
- `@JsonIgnore` on passwords and back-references. `Apartment.getTenant()` is exposed via `@JsonProperty("tenant")`.
- `@ElementCollection` for `photoPaths` and `metadata`.
- Derived `deleteByApartment(Apartment)` on repositories. Apartment delete cascades manually in `ApartmentService.delete()` (tickets, billing documents, apartment documents, tenants unassigned, contacts and photos cleared), not via JPA cascade.

## Inspections and the protocol PDF

Four classes in `service/`, split by job: `InspectionService` (sections, rows, saving, and storing the generated protocol), `InspectionPdfService` (draws the PDF: page flow, tables, text), `InspectionImageService` (row photos: upload, delete, zip; and the pictures inside the PDF: signatures above their lines, the photo index two per row) and `PdfLayout` (page geometry, fonts, text measuring shared by the two PDF classes). Layout is covered by `InspectionTest`, which reads where PDFBox actually draws the pictures.

## Vocabulary

`knowledge/Vocabulary` (static `Vocabulary.get()`) reads `vocabulary.json`, which is generated from `knowledge/ontology/` (see `knowledge/README.md`). Use it instead of literals: `isDocumentType`, `billTypeApiValue` / `fallbackBillTypeApiValue` (the string stored in `bill_payments.bill_type`), `currencyCodes`, `canonicalCurrency`, `defaultCurrency`. `BillExtractionService.PROMPT` is built from it; `VocabularyTest` pins the prompt to `src/test/resources/golden-bill-prompt.txt` and the stored strings, so a change there is deliberate. The one literal left is the `billType` default of the upload endpoint (an annotation needs a constant); `VocabularyTest` checks it.

The ontology also holds the thresholds (`Vocabulary.rules()`) and what a person may send: unknown `documentType` or `billType` on upload, and an unknown currency, a non-number or a negative amount on `PUT /bills/{id}/amount`, give 400 `{ error }`. The model's answer is not rejected. An amount entered by a person sets `amountConfirmed`; extraction and re-analysis then keep amount and currency. `BillingCasesTest` runs the backend half of `knowledge/cases/billing.json`.

Handover protocol (`knowledge/ontology/protocol.ttl`): row statuses, the offered signature roles (other role texts are accepted) and the PDF words. `PdfLabels` takes its keys and German fallback from there. An unknown row status on any inspection write gives 400 (`InvalidInputException`, handled in `GlobalExceptionHandler`; use it for further constraint checks).

Apartments (`knowledge/ontology/apartment.ttl`): statuses and apartment document kinds (the Java enums stay; `ApartmentVocabularyTest` keeps them equal to the ontology). `ApartmentConstraints` answers 400 for a negative price, rooms or area, an unknown status, a status that needs a date without one, and an apartment document whose file type is not pdf, doc, docx, jpg, jpeg or png.

Tickets (`knowledge/ontology/ticket.ttl`): the statuses (the `TicketStatus` enum stays; `TicketVocabularyTest` keeps them equal), a required title and the photo limit (`ticketPhotoLimit`, enforced for tenants only). An unknown or missing status on `PATCH /tickets/{id}` gives 400.

Applications (`knowledge/ontology/application.ttl`): the form's sections and fields. A field's `:key` is the German name its answer is stored under in `applications.form_data`; never change one. `POST /applications` (public) answers 400 for a blank name, an e-mail address that does not match the pattern in `shapes.ttl`, no file or an empty file; name and e-mail are stored trimmed. Every file must be a PDF by name and content. Ticket photos must be images (`PhotoStorageService.storeImage`).

Users (`knowledge/ontology/user.ttl`): the roles (the `Role` enum stays; `UserVocabularyTest` keeps them equal). `POST /users` answers 400 for a blank username or password or an unknown role; only a tenant can be assigned an apartment.

Permissions (`knowledge/ontology/permissions.ttl`, generated to `knowledge/generated/permissions.json`) describe who may call each route; Spring enforces. `RoutePermissionsTest` fails when a route is missing from the table or behaves differently: **a new or changed endpoint needs its row there**, then `npm run generate` in `knowledge/`.

Contacts and notes: their required fields (`contactName`, `contactValue`, `noteContent`) are in `shapes.ttl`, checked with `Constraints.missing(field, value)`.

## Known quirks

1. `TicketStatus` is `NEW`, `IN_PROGRESS`, `DONE`, `REJECTED` (no `RESOLVED`).
2. Apartment document kinds (`DocumentType`): `HANDOVER_PROTOCOL`, `BILLS`, `PHOTOS`, `OTHER`. A `BILLS` apartment document is not a billing document.
3. A billing document's bill type is a string column (e.g. "Monthly Maintenance Fee"); uploads accept only the ontology's values, older rows may hold others. Its document type is the string `"bill"` or `"proof"`.
4. Tenant 403 bodies are inconsistent: empty in most controllers, `{ error: "Access denied" }` in tickets.
5. `findByUsername(...).orElseThrow()` gives a 500 if a still-valid token's user was deleted. `JwtAuthFilter` takes the role from the token without looking the user up, so role-only routes still accept it until it expires.
6. Deleting an apartment removes its records (tickets, billing and apartment documents, inspections, applications) but leaves their files in `uploads/`.
