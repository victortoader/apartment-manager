#!/usr/bin/env bash
# Start the app locally: backend (Spring Boot via Gradle) + frontend (CRA dev server).
# Works in Git Bash on Windows, macOS and Linux. Ctrl+C stops everything it started.
# Run with -h for the flags.
set -euo pipefail

usage() {
  cat <<'EOF'
Usage: scripts/start-local.sh [--postgres [--fresh]] [--profile] [-h|--help]

  (no flags)   Backend on H2 in-memory database + frontend
  --postgres   Start the `db` service from docker-compose.yml, wait for it,
               then run the backend with the `postgres` profile (data is kept)
  --fresh      Only with --postgres: wipe the local database volume first
  --profile    Record the backend with Java Flight Recorder
               (writes backend-recording.jfr in the repo root when stopped)
  -h, --help   Show this help

Frontend: http://localhost:3000   Backend: http://localhost:8080/api
EOF
}

POSTGRES=0
FRESH=0
PROFILE=0
while [ $# -gt 0 ]; do
  case "$1" in
    --postgres) POSTGRES=1 ;;
    --fresh) FRESH=1 ;;
    --profile) PROFILE=1 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage >&2; exit 2 ;;
  esac
  shift
done

if [ "$FRESH" = 1 ] && [ "$POSTGRES" = 0 ]; then
  echo "Error: --fresh only works with --postgres (the H2 database is in-memory and always starts empty)." >&2
  exit 2
fi

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) IS_WINDOWS=1 ;;
  *) IS_WINDOWS=0 ;;
esac

# In PowerShell, `bash` usually starts WSL, not Git Bash. WSL doesn't see the Windows
# Java/Node/Docker setup, so stop with a clear hint instead of failing halfway.
if [ "$IS_WINDOWS" = 0 ] && grep -qi microsoft /proc/version 2>/dev/null && ! command -v java >/dev/null 2>&1; then
  echo "Error: this is running inside WSL, which has no Java here." >&2
  echo "Run it with Git Bash instead. From PowerShell:" >&2
  echo "  & \"C:\\Program Files\\Git\\bin\\bash.exe\" scripts/start-local.sh" >&2
  exit 1
fi

BACKEND_PID=""
FRONTEND_PID=""
STOPPED=0

# Load KEY=VALUE pairs from the root .env (if any) so docker compose and the backend
# see the same DB_USERNAME / DB_PASSWORD / JWT_SECRET / DEFAULT_PASSWORD.
# Values are taken literally (not evaluated); variables already set in the shell win.
load_env() {
  [ -f .env ] || return 0
  local line key val
  while IFS= read -r line || [ -n "$line" ]; do
    line="${line%$'\r'}"
    case "$line" in ''|'#'*) continue ;; esac
    key="${line%%=*}"
    val="${line#*=}"
    [[ "$key" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]] || continue
    if [[ "$val" =~ ^\"(.*)\"$ ]] || [[ "$val" =~ ^\'(.*)\'$ ]]; then
      val="${BASH_REMATCH[1]}"
    fi
    if [ -z "${!key+x}" ]; then
      export "$key=$val"
    fi
  done < .env
}

# Kill a process and everything it started. Gradle and npm start child processes,
# and on Windows those are native processes that bash's `kill` can't reach.
kill_tree() {
  local pid="$1"
  [ -n "$pid" ] || return 0
  if [ "$IS_WINDOWS" = 1 ]; then
    local winpid
    winpid="$(cat "/proc/$pid/winpid" 2>/dev/null || true)"
    if [ -n "$winpid" ]; then
      taskkill //F //T //PID "$winpid" >/dev/null 2>&1 || true
    fi
  else
    kill_descendants "$pid"
  fi
  kill "$pid" 2>/dev/null || true
}

kill_descendants() {
  local child
  for child in $(pgrep -P "$1" 2>/dev/null || true); do
    kill_descendants "$child"
    kill "$child" 2>/dev/null || true
  done
}

# Prints the PID listening on a TCP port, if any.
port_owner() {
  local port="$1"
  if [ "$IS_WINDOWS" = 1 ]; then
    netstat -ano -p tcp 2>/dev/null | tr -d '\r' \
      | awk -v p=":$port" '$4 == "LISTENING" && substr($2, length($2) - length(p) + 1) == p { print $5; exit }'
  elif command -v lsof >/dev/null 2>&1; then
    lsof -t -iTCP:"$port" -sTCP:LISTEN 2>/dev/null | head -1
  fi
}

# A hard kill doesn't give the JVM a chance to write the recording, so ask it to dump first.
dump_recording() {
  if ! command -v jcmd >/dev/null 2>&1; then
    echo "Warning: jcmd not found on PATH; the flight recording may not be saved." >&2
    return 0
  fi
  local file="$ROOT/backend-recording.jfr"
  if [ "$IS_WINDOWS" = 1 ]; then file="$(cygpath -w "$file")"; fi
  if jcmd com.apartmentmanager.DemoApplication JFR.dump filename="$file" >/dev/null 2>&1; then
    echo "Flight recording saved to backend-recording.jfr"
  else
    echo "Warning: could not dump the flight recording (backend not running?)." >&2
  fi
}

cleanup() {
  [ "$STOPPED" = 1 ] && return 0
  STOPPED=1
  trap - INT TERM EXIT
  set +e
  echo
  echo "Stopping..."
  if [ "$PROFILE" = 1 ] && [ -n "$BACKEND_PID" ]; then dump_recording; fi
  kill_tree "$FRONTEND_PID"
  kill_tree "$BACKEND_PID"
  if [ "$POSTGRES" = 1 ]; then
    echo "Stopping PostgreSQL (data is kept)..."
    docker compose stop db >/dev/null 2>&1
  fi
  local port owner
  for port in 8080 3000; do
    owner="$(port_owner "$port")"
    if [ -n "$owner" ]; then
      echo "Warning: something is still listening on port $port (PID $owner)." >&2
    fi
  done
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

wait_for_postgres() {
  local i
  echo "Waiting for PostgreSQL to be ready..."
  for ((i = 0; i < 30; i++)); do
    # -h 127.0.0.1: during first-time init the container runs a temporary server on the
    # unix socket only, so a TCP check passes only once the real server is up.
    if docker compose exec -T db pg_isready -h 127.0.0.1 -U "${DB_USERNAME:-postgres}" >/dev/null 2>&1; then
      echo "PostgreSQL is ready."
      return 0
    fi
    sleep 1
  done
  echo "Error: PostgreSQL was not ready after 30s. Check: docker compose logs db" >&2
  exit 1
}

wait_for_backend() {
  local i code
  echo "Waiting for backend to be ready..."
  for ((i = 0; i < 60; i += 2)); do
    if ! kill -0 "$BACKEND_PID" 2>/dev/null; then
      echo "Error: the backend exited during startup (see the output above)." >&2
      exit 1
    fi
    # Any HTTP response (400 for an empty login) means the server is up.
    code="$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' \
      -d '{}' http://localhost:8080/api/auth/login 2>/dev/null || true)"
    if [ -n "$code" ] && [ "$code" != "000" ]; then
      echo "Backend is ready."
      return 0
    fi
    sleep 2
  done
  echo "Warning: backend not ready after 60s; starting the frontend anyway." >&2
}

load_env

# The backend refuses to start without JWT_SECRET. Without one in the shell or .env, use a
# random key for this run only: logins then last until the backend restarts.
if [ -z "${JWT_SECRET:-}" ]; then
  JWT_SECRET="$(head -c 32 /dev/urandom | base64 | tr -d '\r\n')"
  export JWT_SECRET
  echo "JWT_SECRET not set; using a random one for this run (add JWT_SECRET to .env to keep logins across restarts)."
fi

# Local dev gets the demo data (apartments, tickets, tenant2, ...); APP_SEED_ENABLED=false in .env turns it off.
export APP_SEED_ENABLED="${APP_SEED_ENABLED:-true}"

unset JAVA_TOOL_OPTIONS
mkdir -p backend/uploads

if [ "$POSTGRES" = 1 ]; then
  if ! command -v docker >/dev/null 2>&1; then
    echo "Error: --postgres needs docker on PATH." >&2
    exit 1
  fi
  if ! docker info >/dev/null 2>&1; then
    echo "Error: Docker isn't running. Start Docker Desktop (or the docker daemon) and try again." >&2
    exit 1
  fi
  if [ "$FRESH" = 1 ]; then
    echo "Wiping local containers and database volume..."
    docker compose down -v --remove-orphans
  fi
  echo "Starting PostgreSQL..."
  docker compose up -d db
  wait_for_postgres
fi

gradle_args=(:backend:bootRun --no-daemon)
if [ "$POSTGRES" = 1 ]; then gradle_args+=("--args=--spring.profiles.active=postgres"); fi
if [ "$PROFILE" = 1 ]; then gradle_args+=(-Pjfr); fi

echo "Starting backend..."
./gradlew "${gradle_args[@]}" &
BACKEND_PID=$!

wait_for_backend

echo "Starting frontend..."
# CI=true: otherwise the CRA dev server exits as soon as its stdin closes, which it does
# immediately when run in the background.
(cd frontend && CI=true exec npm start) &
FRONTEND_PID=$!

echo
echo "App running at:"
echo "  Frontend: http://localhost:3000"
echo "  Backend:  http://localhost:8080/api"
if [ "$POSTGRES" = 1 ]; then echo "  Database: localhost:5432 (PostgreSQL)"; fi
if [ "$PROFILE" = 1 ]; then echo "  Profiling: backend-recording.jfr is written when you stop"; fi
echo
echo "Press Ctrl+C to stop."

# Stop everything if either process exits on its own.
while kill -0 "$BACKEND_PID" 2>/dev/null && kill -0 "$FRONTEND_PID" 2>/dev/null; do
  sleep 1
done
echo "A process exited on its own; stopping the rest." >&2
exit 1
