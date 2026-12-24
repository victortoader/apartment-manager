# Frontend Agent Guide

Frontend-specific context. Project-wide context (tech stack, roles, key files, image downscaling, e2e testing) is in the root `AGENTS.md`; backend routes and access rules are in `backend/AGENTS.md`; domain terms are in `GLOSSARY.md`.

## Stack notes

- Vite 8 (`vite.config.mjs`, `@vitejs/plugin-react`), TypeScript (`strict`, `tsconfig.json`). All of `src/` is `.ts`/`.tsx` (`.tsx` when the file contains JSX); the e2e tests, `scripts/` and `vite.config.mjs` stay JavaScript. `index.html` sits at the `frontend/` root (Vite's entry point) and `npm run build` writes to `build/`.
- Vite only strips types and does not type-check, so `npm run typecheck` (`tsc --noEmit`) is the type gate; CI runs it. `tsconfig.json` loads the `vite/client` (`import.meta.env`, asset imports) and `vitest/globals` types.
- No state library: React Context (`AuthContext`) + `useState`.
- One global stylesheet, `src/App.css` (~3700 lines, no CSS modules).
- Scripts: `start` (Vite dev server, port 3000), `build`, `preview`, `test` (Vitest, `src/*.test.ts`, Jest-style globals), `typecheck` (`tsc --noEmit`), `test:e2e` (Playwright, `playwright.config.cjs`), `screenshots` (regenerates `docs/screenshots/` for the README from a seeded app, with fake bills), `lint` (see Conventions).

## Conventions

Rules for every new or changed line of frontend code. The rest of this file describes the code as it is; where existing code breaks a rule below, the rule wins for what you write.

**Done means** `npm run typecheck`, `npm run lint` and `npm test` pass (from `frontend/`) and the files you touched have zero lint warnings. The existing warnings (mostly `react-hooks/exhaustive-deps`) are old debt: clear the ones in any effect you change.

`npm run lint` uses `lint.eslintrc.json` (ESLint 8, `eslint-config-react-app` + hooks rules, Vitest globals in test files). `npm run build` does not lint, so `npm run lint` is the only lint gate. Once the existing warnings reach zero, add it to CI with `--max-warnings 0`.

- **Types**: API response shapes live in `src/types.ts`, named after the backend entities (see `GLOSSARY.md`); add a field there, not an inline `any`. Type `useState` that starts empty (`useState<Ticket[]>([])`, `useState<Apartment | null>(null)`), event handlers (`React.ChangeEvent<HTMLInputElement>`) and component props (an `interface XProps`). No `any`, and `as` / `!` only where the code guarantees the value (a ref to an always-mounted element, a route param).
- **Hooks** run unconditionally at the top of the component, same order every render. A role or permission guard is a wrapper component that renders `<Navigate to="/" replace />` or the real component (see `InspectionForm`).
- **Effects** only sync with the outside world (fetch, timers, subscriptions, DOM). Values computable from props or state are computed during render (`useMemo` if expensive); interaction logic lives in event handlers. Dependency arrays are complete: when a function dependency changes every render, move it inside the effect or wrap it in `useCallback`.
- **Fetching**: build URLs from the `API` constant and send `authHeader()` from `useAuth()`. Independent requests run in parallel (`Promise.all`). A fetch in an effect aborts in the cleanup (`AbortController`), checks `res.ok` before reading the body, and gives the component a loading and an error state.
- **Business logic** (amounts, currencies, matching, dates) goes in a pure module with a Vitest test beside it, like `billMatching.ts` and `billBalance.ts` (with `billBalance.test.ts`); components call it.
- **Components** are defined at module level, one concern each; split a file past ~300 lines by section. Search `src/` for an existing component before writing one, and put shared UI in its own file (`LanguageSwitcher`, quirk 3, is the known copy to extract when you touch it).
- **Lists** use a stable id as `key`.
- **Conditional JSX** uses `cond ? <X /> : null` when `cond` can be a number, so `0` never renders.
- **Navigation** to in-app routes uses `<Link>` or `useNavigate()`.
- **Text** shown to users goes through `t()` (see i18n).
- **Styling** uses classes in `App.css` with the component's prefix (see CSS conventions); inline `style` only for values computed at runtime.
- **Accessibility**: anything clickable is a `<button>` or `<Link>`, every input has a `<label>`, every `<img>` has an `alt` describing its content.
- **User content** renders as JSX text, which React escapes. `dangerouslySetInnerHTML` stays out of this codebase.
- **Heavy optional code** (HEIC conversion, signature pad, inspection form) loads on demand with `import()` / `React.lazy`.

### Vendored React rule sets

`.claude/skills/react-best-practices/` (performance, 70 rules) and `.claude/skills/composition-patterns/` (component APIs) are Vercel's agent skills (MIT), copied from `vercel-labs/agent-skills` at commit `18e8440`. When writing or reviewing a component, read the matching `rules/<id>.md` files. They target Next.js too, and this is a client-only React 18 app, so skip the `server-*`, `react19-*`, `async-api-routes`, `async-suspense-boundaries` and hydration rules. Read `next/dynamic` as `React.lazy`, and `client-swr-dedup` as "deduplicate requests" (there is no SWR). On conflict, the Conventions above win. To update, copy `SKILL.md`, `REFERENCE.md`, `metadata.json` and `rules/` from a newer commit, review the diff, and update the commit here.

## Source layout

```
frontend/src/
├── App.tsx                  # Routes + ProtectedRoute + AuthProvider
├── AuthContext.tsx          # user, token, login/logout, authHeader(), unread ticket count
├── authFiles.tsx            # Loading files that need a login (see "Protected files")
├── imageUtils.ts            # prepareImage(): client-side downscale + HEIC conversion
├── Login.tsx
├── ApartmentList.tsx        # Dashboard: apartment rows, summary, manage mode, metadata
├── ApartmentDetail.tsx      # One apartment: apartment documents, notes, contacts, billing documents, tickets
├── ApartmentHeader.tsx      # White header bar of the apartment pages (back, title, presentation, new inspection)
├── PaymentHistory.tsx       # /apartments/:id/payments, every month of billing documents
├── PaidBills.tsx            # Billing documents, embedded in ApartmentDetail (latest month) and PaymentHistory (all)
├── billMatching.ts          # Pairs a bill with the proof of the same amount (pure function)
├── billBalance.ts           # Month and overall totals, converting mixed currencies (pure function)
├── ManagePhotos.tsx         # Apartment photo upload/delete/set main
├── Tickets.tsx
├── InspectionForm.tsx       # Handover inspection (OWNER/ADMIN), uses SignaturePad
├── SignaturePad.tsx         # Canvas signature input
├── ApartmentApplications.tsx # Applications for one apartment (OWNER/ADMIN)
├── UserManagement.tsx
├── AuditLog.tsx
├── PresentationList.tsx     # Public list of apartments, opens ApplyModal
├── Presentation.tsx         # Public page for one apartment
├── ApplyModal.tsx           # Public application form
├── i18n.ts
├── types.ts                 # Shapes of the backend's JSON (Apartment, BillPayment, Ticket, ...)
├── vite-env.d.ts            # Vite types (import.meta.env, image/CSS imports)
└── locales/                 # en, de, it, fr, ro
```

## Routes

| Path | Component | Login | Notes |
|---|---|---|---|
| `/login` | Login | No | |
| `/presentations` | PresentationList | No | Public |
| `/presentations/apartments/:id` | Presentation | No | Public; edit controls for OWNER/ADMIN |
| `/` | ApartmentList | Yes | Tenant sees only their assigned apartment |
| `/apartments/:id` | ApartmentDetail | Yes | Navigates to `/` on 403/404 |
| `/apartments/:id/payments` | PaymentHistory | Yes | All months of billing documents; back goes to the apartment page; navigates to `/` on 403/404/500 |
| `/apartments/:id/photos` | ManagePhotos | Yes | |
| `/apartments/:id/inspections/new`, `/apartments/:id/inspections/:inspectionId` | InspectionForm | Yes | Redirects non OWNER/ADMIN to `/` |
| `/applications/:id` | ApartmentApplications | Yes | |
| `/users` | UserManagement | Yes | OWNER (link shown only to OWNER) |
| `/tickets` | Tickets | Yes | Supports `?apartmentId=` filter |
| `/audit` | AuditLog | Yes | OWNER (link shown only to OWNER) |

There are no role-based route guards. `ProtectedRoute` only checks login (shows `t('loading')`, else redirects to `/login`); role checks live inside each component, and the backend is the real enforcement.

## Auth

- `AuthContext` keeps `token` in `localStorage`, validates it on mount with `GET /api/auth/me`, and clears it if that fails.
- `login()` stores the token and sets `user` = `{ id, username, role, apartmentId }` (`apartmentId` only for TENANT).
- `authHeader()` returns `{ Authorization: 'Bearer <token>' }`. `isAuthenticated` = `!!token && !!user`.
- The context also exposes `unreadTickets` and `fetchUnreadCount()` for the tickets badge.

## API calls

- Most components define `const API = import.meta.env.VITE_API_URL || '';` and call `fetch(`${API}/api/...`, { headers: authHeader() })`.
- JSON bodies add `'Content-Type': 'application/json'`. File uploads send `FormData` with only `authHeader()` (the browser sets the multipart boundary).
- Dev: `vite.config.mjs` proxies `/api` to `http://localhost:8080`. Production: nginx routes `/api/` to the backend.
- After a mutation, components re-fetch the list rather than updating optimistically.

## Protected files

Only apartment photos are public (`/api/apartments/photos/...`), so a plain `<img src>` works only for them. Every other file (billing documents, apartment documents, ticket photos, applicant documents) needs the `Authorization` header, which `<img src>` and `<a href>` don't send. Use `authFiles.tsx`:

- `downloadAuthFile(url, headers, fileName)` to save a file (e.g. apartment documents in `ApartmentDetail`).
- `AuthImage` / `AuthImageButton` for protected images (ticket photos in `Tickets`).
- `fetchFileUrl(url, headers)` for a temporary `blob:` URL.

`PaidBills.openBillFile` and the applicant-document downloads in `ApartmentDetail`/`ApartmentApplications` do the same fetch-to-blob inline instead of using the helper.

## UI permissions

These only hide controls; the backend enforces access (see `backend/AGENTS.md`).

| Action | OWNER | ADMIN | TENANT |
|---|---|---|---|
| Manage mode on the dashboard (password gate via `POST /api/auth/verify-password`) | Yes | No | No |
| Add apartment (in manage mode) | Yes | — | No |
| Delete apartment, contacts CRUD, delete billing documents, edit metadata | Yes | No | No |
| Upload apartment documents, see/manage notes, see applications, inspections | Yes | Yes | No |
| Upload billing documents | Yes | Yes | Yes |
| Create tickets | No | No | Yes (assigned apartment) |
| Add ticket photos | Yes | Yes | Only on tickets they created; max 5 per ticket |
| Change ticket status | Yes | Yes | No |
| Edit presentation (on the Presentation page) | Yes | Yes | No |
| Users, audit log | Yes | No | No |

## Component notes

- **ApartmentList:** fetches `/api/apartments`, `/api/apartments/summary`, `/api/tickets/unread`; for OWNER also application counts. Unread-tickets section shows for ADMIN only. Row photo is the first apartment photo, else `/placeholder.svg`. Row clicks use `stopPropagation` on inner buttons.
- **ApartmentDetail:** apartment document kinds in the selector: `HANDOVER_PROTOCOL`, `BILLS`, `PHOTOS`, `OTHER` (a `BILLS` apartment document is not a billing document). Upload accepts `.pdf,.doc,.docx,.jpeg,.jpg,.png`.
- **PaidBills:** props `{ apartmentId, showAll }`. Without `showAll` (apartment page) it shows only the newest month that has documents plus a "View all payments" link; with it (`PaymentHistory`) every month, newest first. The summary always covers all months. Bill types are stored as English strings ("Monthly Maintenance Fee", "Electricity Bill", "Internet Subscription", "Other Payments"), detected by the backend from the document content (no selector in the upload form) and mapped back to i18n keys (labels: Monthly Maintenance Costs, Electricity Bill, TV/Internet Subscription, Other Costs). Proofs of payment show no type label. Document type is `bill` or `proof`, detected by the backend (no selector in the upload form); the label is a button that flips it via `PUT /api/bills/{id}/type`, and a dashed label with "?" means the guess is unconfirmed. A bill and the proof with the same amount and currency are rendered together in a `.paid-bills-pair` box (matching is client-side, see `billMatching.ts`). Balances in a currency other than EUR also show the EUR value in parentheses (`GET /api/exchange-rates`, BNR rate; the tooltip shows the rate and date). Grouped by month with key `` `${getFullYear()}-${getMonth()}` ``. Totals come from `billBalance.ts`: amounts of different currencies are never added; they are converted to EUR, or kept per currency when a rate is missing. A refused amount (400) keeps the editor open with `paidBills.invalidAmount`.
- **Tickets:** OWNER/ADMIN load `GET /api/tickets`; TENANT loads `GET /api/apartments/:apartmentId/tickets`. Creating a ticket posts the JSON first, then uploads each photo. Status colors: NEW `#3b82f6`, IN_PROGRESS `#f59e0b`, DONE `#22c55e`, REJECTED `#ef4444`.
- **UserManagement:** role badges `.role-owner`/`.role-admin`/`.role-tenant`; apartment assignment only for TENANT users; OWNER users have no delete button.
- **AuditLog:** auto-refresh every 5s; timestamps may be ISO strings or Java `[y, M, d, h, m, s]` arrays (month 1-based); badge class by action name (`LOGIN*`, `*CREATED*`, `*UPDATED*`, `*DELETED*`, `*UPLOADED*`, `*ASSIGNED*`).
- **Presentation:** carousel with thumbnails; save is two calls, `PUT /presentation` (`text/plain`) then `PUT /details` (JSON: price, description, status, availableFrom). Uses the `pres-*` CSS prefix. A refused save (400) shows `t('inputRefused')` and stays in edit mode.

## CSS conventions

- Primary blue `#1a73e8`, accent purple `#667eea`, background `#f0f2f5`.
- Cards: white, `border-radius: 12px`. Font stack starts with `-apple-system, BlinkMacSystemFont`.
- Buttons: `.btn-primary`, `.btn-back`, `.btn-upload`, `.btn-delete`, `.btn-manage`, `.btn-presentation`; size modifiers `.small`, `.large`, `.tiny`.
- Prefixes: `.pres-*` (presentation), `.paid-bills-*` (billing documents), `.row-*` (dashboard rows).
- Breakpoints: `max-width: 768px` and `600px`.

## i18n

- All five locales are bundled statically. Detection: `localStorage`, then `navigator`; fallback `en`; `escapeValue: false`.
- A new string needs its key in all five locale files.

## Known quirks

1. `Presentation.tsx` doesn't use the `API` constant (bare `/api/...` URLs) and reads the token from `localStorage` instead of `authHeader()`.
2. Navigation is mixed: `ApartmentList` and several links use `window.location.href` / `<a href>` (full reload); `ApartmentDetail` uses `useNavigate()`; `Presentation` uses `<Link>`.
3. `LANGUAGES` and `LanguageSwitcher` are copy-pasted in `ApartmentList`, `Tickets`, `UserManagement`, `AuditLog`, `Login` and `PresentationList`.
4. `AuditLog` fetches `allUsers` but the filter dropdown uses usernames found in the loaded logs.
5. Deletes use `window.confirm()`, no custom modal.
6. A few inline `style={{...}}` props exist (e.g. the notes textarea in `ApartmentDetail`), despite the single stylesheet.
