# 09: Stop publishing the Postgres port on the host

**Status:** ready-for-agent

**Blocked by:** None (can start immediately).

Spec: `../spec.md`

## Problem

`docker-compose.yml` publishes Postgres as `"5432:5432"`. The AWS security group (`terraform/main.tf`) only allows 22, 80 and 443, so it isn't reachable today, but one security-group change would expose the database. The backend reaches it over the Docker network (`db:5432`) and doesn't need the host port.

## What to build

- [ ] Remove the `ports` entry from the `db` service (use `expose` if anything else needs it).
- [ ] If someone needs DB access from the host (backups, `psql`), they use `docker compose exec db psql ...` or bind to `127.0.0.1:5432:5432` only. Check `scripts/` and the backup job in `terraform/main.tf` for anything that connects to `localhost:5432`.
- [ ] Backend still connects after `scripts/deploy-test.sh`.

## Comments
