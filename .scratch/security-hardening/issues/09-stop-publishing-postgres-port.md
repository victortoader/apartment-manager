# 09: Stop publishing the Postgres port on the host

**Status:** ready-for-agent

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

`docker-compose.yml` publishes Postgres as `"5432:5432"`. The AWS security group (`terraform/main.tf`) only allows 22, 80 and 443, so it isn't reachable today, but one security-group change would expose the database. The backend reaches it over the Docker network (`db:5432`) and doesn't need the host port.

## What to build

- [x] ~~Remove the `ports` entry from the `db` service (use `expose` if anything else needs it).~~ Replaced by a loopback-only binding (see comment).
- [x] If someone needs DB access from the host (backups, `psql`), they use `docker compose exec db psql ...` or bind to `127.0.0.1:5432:5432` only. Check `scripts/` and the backup job in `terraform/main.tf` for anything that connects to `localhost:5432`.
- [ ] Backend still connects after `scripts/deploy-test.sh`.

## Comments

**2026-12-24 (agent):** Implemented on branch `security-hardening-nginx-docker` (not committed yet).

- `docker-compose.yml`: `db` now publishes `"127.0.0.1:5432:5432"` instead of `"5432:5432"`.
- Why the port is still published:
  - `scripts/start-local.sh --postgres` starts only `db` and runs the backend on the host against `localhost:5432` (`application-postgres.properties`). `backend/AGENTS.md` documents the same with `docker compose up db`.
  - A compose file used only for local dev would also work. But a `docker-compose.override.yml` is loaded on EC2 too, and a file with another name needs extra `-f` flags and leaves the documented `docker compose up db` without a port.
  - Binding to loopback removes the risk (one security-group change exposing the database) and keeps local dev working.
- None of these use the host port; they all go through `docker compose exec`:
  - `scripts/backup-db.sh` (`docker compose exec -T db pg_dump`)
  - `deploy.sh` and `deploy-test.sh` (`docker compose exec -T db psql`)
  - `start-local.sh` (`docker compose exec db pg_isready`)
  - the backup cron in `terraform/user_data.sh` (runs `backup-db.sh`)
- The `terraform/main.tf` security group allows 22, 80 and 443 only. The backend container uses `db:5432`.
- `docker compose config` resolves the port to `host_ip: 127.0.0.1`.
- `AGENTS.md` (Deployment) and `backend/AGENTS.md` (Running locally) now mention the loopback binding.

Still needs a human:
1. Run `scripts/deploy-test.sh` and check that the backend connects (log in).
2. On the instance, check that `ss -tlnp | grep 5432` shows `127.0.0.1:5432` and not `0.0.0.0:5432`.
3. Check that `scripts/backup-db.sh` still works.
