# Apartment Manager

A full-stack apartment management portal with JWT-based role-based access control.

## Screenshots

All data below is the demo seed data (Swiss addresses, rents in CHF) and fake bills and people. Bills and proofs of payment are paired by amount, and balances in CHF also show their EUR value at the official BNR rate.

**Dashboard**

![Dashboard with the apartments and their latest bills](docs/screenshots/01-dashboard.jpg)

**Apartment page** - the latest month of bills and proofs of payment. A bill and the proof for the same amount sit in one green box.

![Apartment page with the latest month of bills and proofs of payment](docs/screenshots/02-apartment.jpg)

**Payment history** - every month, newest first.

![Payment history with all months](docs/screenshots/03-payment-history.jpg)

**Public presentation page** and the **phone layout**:

<p>
  <img src="docs/screenshots/04-presentation.jpg" alt="Public presentation page of an apartment" width="62%">
  <img src="docs/screenshots/05-mobile-apartment.jpg" alt="Apartment page on a phone" width="28%">
</p>

**Handover protocol** - the owner or admin fills in the inspection room by room (status, cost share, photos from the camera or gallery) and both parties sign on screen:

![Inspection sections with status, cost share and photos](docs/screenshots/06-inspection-sections.jpg)

"Generate PDF" turns it into the signed protocol, stored with the apartment's documents ([open the sample PDF](docs/screenshots/handover-protocol.pdf)). The photos of the defects go into a photo index at the end of the PDF, two per row so neighbouring photos can be compared (page 2 below), and the two signatures are printed at the bottom of page 1.

<p>
  <img src="docs/screenshots/08-protocol-page-1.jpg" alt="Handover protocol, page 1: parties, rooms, confirmations and signatures" width="42%">
  <img src="docs/screenshots/08-protocol-page-2.jpg" alt="Handover protocol, page 2: photo index" width="42%">
</p>

<details>
<summary>Updating the screenshots</summary>

Start the app on a database with the demo seed data (never production: a screenshot stays in git history), then from `frontend/`:

```bash
DEFAULT_PASSWORD=... npm run screenshots          # app on http://localhost:3000
DEFAULT_PASSWORD=... BASE_URL=http://localhost:8080 npm run screenshots   # another address
```

The script (`frontend/scripts/capture-screenshots.cjs`) logs in as the seeded `owner`, replaces the bill list and the exchange rate with fake documents, so no Bedrock or BNR call is made, and writes JPEGs to `docs/screenshots/`. It also fills in a handover protocol and saves the generated `handover-protocol.pdf`. The three defect photos and the two signature pictures come from `frontend/scripts/fixtures/` and are git-ignored: put three JPEGs named `dining-table-scratches.jpg`, `fridge-door-scratches.jpg` and `fridge-inner-door-cracked.jpg` and two PNGs named `signature-1.png` and `signature-2.png` there to get them in the protocol; without them the protocol has no photos and the pads get a plain scribble. The photos and signatures are meant to be visible only on the protocol itself (the PDF and its page pictures `08-protocol-page-1.jpg` and `08-protocol-page-2.jpg`), so the form screenshot leaves the signature pads out. The page pictures are rendered with e.g. `pdftoppm -jpeg -r 90 -f 1 -l 2 handover-protocol.pdf 08-protocol-page`.
</details>

## Tech Stack

- **Backend:** Spring Boot 4.1.0, Java 21, Gradle
- **Frontend:** React 18, TypeScript, Vite 8, React Router
- **Database:** H2 (local dev) / PostgreSQL 16 (Docker/production)
- **Auth:** JWT (jjwt 0.12.x), BCrypt, Spring Security 7.1
- **Bill extraction:** Amazon Bedrock Nova 2 Lite (reads the amount from uploaded bills and proofs of payment). PDFBox 3.0.3 for inspection PDFs
- **Email:** Jakarta Mail IMAP (Gmail bill fetching)
- **Deployment:** Docker Compose, nginx reverse proxy, GitHub Actions CI/CD

## Roles

| Role | Permissions |
|------|-------------|
| **OWNER** | Full access: CRUD apartments, manage users, view audit logs, delete anything |
| **ADMIN** | Read/create apartments, manage tickets, upload bills, no delete |
| **TENANT** | View own apartment, create/upload tickets, upload bill proofs |

## Default Users

| Username | Password | Role |
|----------|----------|------|
| owner | from `DEFAULT_PASSWORD` env var | OWNER |
| admin | from `DEFAULT_PASSWORD` env var | ADMIN |
| tenant | from `DEFAULT_PASSWORD` env var | TENANT |
| tenant2 | from `DEFAULT_PASSWORD` env var | TENANT |

## Prerequisites

- Java 21+
- Node.js 20.19+ or 22.12+ (required by Vite 8)
- Docker + Docker Compose (for PostgreSQL / production)
- AWS CLI configured (for EC2 deployment)

## Quick Start - Local Development (H2)

No database setup needed. H2 runs in-memory.

```bash
# First time only: install frontend dependencies
cd frontend && npm install && cd ..

# Run backend (terminal 1)
cd backend
./gradlew bootRun

# Run frontend (terminal 2)
cd frontend
npm start
```

- Frontend: http://localhost:3000
- Backend API: http://localhost:8080/api

## Run with PostgreSQL (Local)

```bash
# 1. Create a .env file in the project root (see .env.example)
# 2. Start PostgreSQL in Docker
docker compose up -d db

# 3. Start the backend with PostgreSQL profile
cd backend
./gradlew bootRun --args='--spring.profiles.active=postgres'

# 4. Run frontend (separate terminal)
cd frontend
npm start
```

## Run with Docker Compose

```bash
# Build and start all services
docker compose up -d --build

# View logs
docker compose logs -f backend

# Stop all services
docker compose down

# Stop and remove volumes (resets database)
docker compose down -v
```

- Frontend + API: http://localhost:80

A `docker-compose.override.yml` is automatically loaded locally to use `nginx/default.local.conf` (plain HTTP, no SSL). On EC2, only `docker-compose.yml` is used with the production nginx config.

## Run Tests

```bash
cd backend
./gradlew test
```

All tests use H2 in-memory database (no external dependencies needed).

### End-to-end tests (Playwright)

```bash
./gradlew e2e                 # e2e suite only
./gradlew build               # backend tests + e2e suite
./gradlew build -PskipE2e     # backend tests only
```

The Gradle `e2e` task installs the frontend dependencies, downloads the Chromium browser and boots the packaged backend automatically. Set `DEFAULT_PASSWORD` in the environment or in the root `.env` file. Add `skipE2e=true` to `~/.gradle/gradle.properties` to keep IDE builds fast.

## Deploy to EC2

Deployment is automated via GitHub Actions. Pushing to `main` triggers the CI/CD pipeline which runs tests, builds the frontend, and deploys to EC2.

### One-time AWS setup

**1. Create SSM parameters on the EC2 instance:**

```bash
aws ssm put-parameter --name "/apartment-manager/DB_USERNAME" --type String --value "apartment_user"
aws ssm put-parameter --name "/apartment-manager/DB_PASSWORD" --type SecureString --value "<your-strong-password>"
aws ssm put-parameter --name "/apartment-manager/JWT_SECRET" --type SecureString --value "<your-base64-secret>"
aws ssm put-parameter --name "/apartment-manager/DEFAULT_PASSWORD" --type SecureString --value "<your-chosen-password>"
```

Generate a JWT secret: `openssl rand -base64 48`

**2. Attach an IAM role to the EC2 instance** with SSM read access and permission to call Bedrock (bill extraction with Nova 2 Lite; without it every upload shows "Amount not recognized"). The Terraform in `terraform/` creates both (`bedrock_invoke` in `main.tf`); by hand:

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": "ssm:GetParameter",
      "Resource": "arn:aws:ssm:*:*:parameter/apartment-manager/*"
    },
    {
      "Effect": "Allow",
      "Action": "bedrock:InvokeModel",
      "Resource": "arn:aws:bedrock:<region>:<account-id>:inference-profile/eu.amazon.nova-2-lite-v1:0"
    },
    {
      "Effect": "Allow",
      "Action": "bedrock:InvokeModel",
      "Resource": "arn:aws:bedrock:eu-*::foundation-model/amazon.nova-2-lite-v1:0",
      "Condition": {
        "StringLike": {
          "bedrock:InferenceProfileArn": "arn:aws:bedrock:<region>:<account-id>:inference-profile/eu.amazon.nova-2-lite-v1:0"
        }
      }
    }
  ]
}
```

**3. GitHub Actions secrets** (in repo Settings → Secrets):

| Secret | Description |
|--------|-------------|
| `DEFAULT_PASSWORD` | Password for default users (used by e2e tests on CI) |
| `EC2_SSH_KEY` | Private SSH key for the EC2 instance |
| `EC2_HOST` | EC2 public IP or hostname |
| `EC2_USER` | SSH username (e.g. `ubuntu`) |

### How it works

1. GitHub Actions runs backend tests + builds the frontend
2. SSHs into EC2 and runs `scripts/deploy.sh`
3. `deploy.sh` pulls the latest code, fetches secrets from SSM Parameter Store, then runs `docker compose up -d --build`
4. Docker Compose rebuilds and restarts all services
5. The `users` table is truncated and default users are re-created with the current `DEFAULT_PASSWORD` from SSM

**Note:** Every deployment resets all user passwords to the current `DEFAULT_PASSWORD` value. Any custom users created via the UI will be wiped on the next deploy.

## API Endpoints

### Auth

| Method | Endpoint | Auth | Description |
|--------|----------|------|-------------|
| POST | `/api/auth/login` | Public | Login, returns JWT |
| GET | `/api/auth/me` | Bearer | Current user info |
| POST | `/api/auth/verify-password` | Bearer | Verify password |

### Apartments

| Method | Endpoint | Auth | Description |
|--------|----------|------|-------------|
| GET | `/api/apartments` | All | List apartments (filtered for tenants) |
| GET | `/api/apartments/summary` | All | Apartments with recent bills + ticket counts |
| GET | `/api/apartments/{id}` | All | Single apartment |
| POST | `/api/apartments` | Owner/Admin | Create apartment |
| DELETE | `/api/apartments/{id}` | Owner | Delete apartment |
| POST | `/api/apartments/{id}/photos` | All | Upload photo |
| DELETE | `/api/apartments/{id}/photos/{fileName}` | Owner | Delete photo |
| PUT | `/api/apartments/{id}/photos/main` | Owner | Set main photo |
| GET | `/api/apartments/{id}/presentation` | Public | Presentation page data |
| PUT | `/api/apartments/{id}/presentation` | Owner | Update presentation |
| PUT | `/api/apartments/{id}/details` | Owner | Update price/description |

### Tickets

| Method | Endpoint | Auth | Description |
|--------|----------|------|-------------|
| GET | `/api/tickets` | Owner/Admin | All tickets |
| GET | `/api/tickets/unread/count` | Owner/Admin | Unread count |
| POST | `/api/apartments/{id}/tickets` | All | Create ticket |
| PATCH | `/api/tickets/{id}` | Owner/Admin | Update status |
| POST | `/api/tickets/{id}/photos` | All | Upload photo |

### Bills

| Method | Endpoint | Auth | Description |
|--------|----------|------|-------------|
| GET | `/api/apartments/{id}/bills` | All | List bills |
| POST | `/api/apartments/{id}/bills` | Owner/Admin/Tenant | Upload bill |
| DELETE | `/api/bills/{id}` | Owner | Delete bill |

### Contacts

| Method | Endpoint | Auth | Description |
|--------|----------|------|-------------|
| GET | `/api/apartments/{id}/contacts` | All | List contacts |
| POST | `/api/apartments/{id}/contacts` | Owner | Create contact |
| PUT | `/api/contacts/{id}` | Owner | Update contact |
| DELETE | `/api/contacts/{id}` | Owner | Delete contact |

### Notes

| Method | Endpoint | Auth | Description |
|--------|----------|------|-------------|
| GET | `/api/apartments/{id}/notes` | Owner/Admin | List notes |
| POST | `/api/apartments/{id}/notes` | Owner/Admin | Create note |
| PUT | `/api/notes/{id}` | Owner/Admin | Update note |
| DELETE | `/api/notes/{id}` | Owner/Admin | Delete note |

### User Management

| Method | Endpoint | Auth | Description |
|--------|----------|------|-------------|
| GET | `/api/users` | Owner | List all users |
| POST | `/api/users` | Owner | Create user |
| PUT | `/api/users/{id}/apartment` | Owner | Assign apartment |
| DELETE | `/api/users/{id}` | Owner | Delete user |

### Audit Log

| Method | Endpoint | Auth | Description |
|--------|----------|------|-------------|
| GET | `/api/audit` | Owner | All audit logs |
| GET | `/api/audit?username=X` | Owner | Filter by user |

## Environment Variables

### Local Development (H2)

`DEFAULT_PASSWORD` and `JWT_SECRET` are required (environment or root `.env`); the backend refuses to start without them. `scripts/start-local.sh` uses a random `JWT_SECRET` for the run when none is set, and turns the demo seed data on.

### Local Development (PostgreSQL)

Set these in a `.env` file in the project root (gitignored):

| Variable | Example | Description |
|----------|---------|-------------|
| `DB_USERNAME` | `apartment_user` | PostgreSQL username |
| `DB_PASSWORD` | *(required)* | PostgreSQL password; the `postgres` profile fails fast if unset |
| `JWT_SECRET` | *(required)* | JWT signing secret, Base64 of at least 32 bytes (`openssl rand -base64 32`); app fails fast if unset |
| `DEFAULT_PASSWORD` | *(required)* | Password for default users (owner, admin, tenant); app fails fast if unset |
| `APP_SEED_ENABLED` | `false` | Demo seed data (apartments, tickets, contacts, notes, `tenant2`). Off by default and in Docker Compose; `start-local.sh` and the e2e suite turn it on |
| `EMAIL_FETCH_ENABLED` | `false` | Enable Gmail IMAP bill fetching |
| `EMAIL_FETCH_ADDRESS` | `your@gmail.com` | Gmail address to fetch from |
| `EMAIL_FETCH_PASSWORD` | `abcdefghijklmnop` | Gmail App Password |

### Production (EC2)

Secrets are stored in AWS SSM Parameter Store and fetched at deploy time by `deploy.sh`:

| SSM Parameter | Required | Description |
|---------------|----------|-------------|
| `/apartment-manager/DB_USERNAME` | Yes | PostgreSQL username |
| `/apartment-manager/DB_PASSWORD` | Yes | PostgreSQL password |
| `/apartment-manager/JWT_SECRET` | Yes | JWT signing secret |
| `/apartment-manager/DEFAULT_PASSWORD` | Yes | Password for all default users |
| `/apartment-manager/EMAIL_FETCH_ENABLED` | No | Set to `true` to enable email bill fetching |
| `/apartment-manager/EMAIL_FETCH_ADDRESS` | No | Gmail address to fetch from |
| `/apartment-manager/EMAIL_FETCH_PASSWORD` | No | Gmail App Password (not your regular password) |

## Email Bill Fetching (Optional)

The app can automatically fetch bills from a Gmail account via IMAP and save them as bill payments.

### Setup

1. Enable IMAP in Gmail (Settings → Forwarding and POP/IMAP → Enable IMAP)
2. Create a Gmail App Password (Google Account → Security → 2-Step Verification → App passwords → Mail)
3. Create SSM parameters on EC2:

```bash
aws ssm put-parameter --name "/apartment-manager/EMAIL_FETCH_ENABLED" --type String --value "true"
aws ssm put-parameter --name "/apartment-manager/EMAIL_FETCH_ADDRESS" --type String --value "your@gmail.com"
aws ssm put-parameter --name "/apartment-manager/EMAIL_FETCH_PASSWORD" --type SecureString --value "abcdefghijklmnop"
```

4. Redeploy

### How it works

- Polls Gmail IMAP every 5 minutes
- Downloads all attachments from unread emails
- Saves them as bill payments under the first apartment in the database
- Marks processed emails as read

### Future: AI-Based Apartment Matching

Planned: use Amazon Bedrock (Nova Micro) to match bills to apartments based on bill content (address, tenant name, etc.) instead of assigning to the first apartment.

## Project Structure

```
demo/
├── backend/
│   ├── src/main/java/com/apartmentmanager/
│   │   ├── model/          # JPA entities (Apartment, User, Ticket, etc.)
│   │   ├── controller/     # REST controllers
│   │   ├── service/        # Business logic + seed data
│   │   ├── repository/     # Spring Data JPA repositories
│   │   └── security/       # JWT filter, SecurityConfig
│   ├── src/test/           # Integration tests (H2)
│   ├── gradlew             # Gradle wrapper
│   ├── build.gradle
│   └── Dockerfile
├── frontend/
│   ├── src/
│   │   ├── App.tsx             # Routes
│   │   ├── AuthContext.tsx     # Auth state + JWT
│   │   ├── ApartmentList.tsx   # Apartment dashboard
│   │   ├── ApartmentDetail.tsx # Single apartment view
│   │   ├── Tickets.tsx         # Ticket management
│   │   ├── Presentation.tsx    # Public presentation page
│   │   ├── PaidBills.tsx       # Bill upload/view
│   │   ├── UserManagement.tsx  # User admin (owner)
│   │   └── AuditLog.tsx        # Audit log (owner)
│   └── Dockerfile
├── scripts/
│   └── deploy.sh       # EC2 deployment script (fetches secrets from SSM)
├── nginx/
│   └── default.conf    # Production nginx config
├── docker-compose.yml
├── .env                # Local dev secrets (gitignored)
└── .env.example        # Template for .env
```



