# Schooly Infrastructure Migration & DevOps Learning Guide

> **Purpose:** This document is a complete learning resource and technical record of how Schooly migrated its production infrastructure from **Render + Neon PostgreSQL** to a dedicated **Contabo VPS (Docker Compose + PostgreSQL 16 + Caddy 2.9 + Ansible)** while keeping **Render + Neon** as a separate **Dev/Testing** environment and **Vercel** for the React frontend.
>
> **Security Note:** No passwords, API keys, JWT secrets, or private keys appear in this document.

---

## 1. Core Concepts & Glossary (Plain English)

Before diving into architecture, here is what every term means, why it matters, and how Schooly uses it.

### Infrastructure & Compute
| Term | Plain-English Definition | Why It Matters | How Schooly Uses It |
| :--- | :--- | :--- | :--- |
| **PaaS (Render / Vercel)** | Platform-as-a-Service: you push Git code and the provider builds, runs, and scales it for you. | Zero server maintenance; fastest way to launch an MVP. | **Vercel** hosts React (`schooly-web`); **Render** hosts the Dev backend (`schooly-backend`). |
| **VPS (Contabo)** | Virtual Private Server: a dedicated Linux machine (CPU, RAM, SSD) you fully control over SSH. | Much lower cost per GB of RAM, no cold starts, full database/network control. | Contabo Singapore (`62.146.238.8`, Ubuntu 24.04.5 LTS, 4 vCPU, 8 GB RAM, 100 GB SSD) runs Production. |
| **Docker & Container** | Packages an app + its exact runtime (Java 17, OS libs) into an isolated, repeatable box. | Eliminates "works on my machine" bugs across Mac, CI, and Ubuntu servers. | `schooly-backend`, `schooly-postgres`, and `schooly-caddy` each run in their own container. |
| **Docker Compose** | A single YAML file (`docker-compose.yml`) that starts, networks, and monitors multiple containers together. | Lets one command bring up DB + Backend + Reverse Proxy with private networking and resource limits. | `/opt/schooly/docker-compose.yml` manages Postgres 16, Spring Boot, and Caddy together. |
| **Docker Volume** | Persistent disk storage managed by Docker that survives container restarts and rebuilds. | Without a volume, recreating the Postgres container would wipe your database. | `schooly_pgdata` stores PostgreSQL data permanently; `deploy.yml` never runs `down -v`. |
| **Private Docker Network** | An internal virtual network only reachable by containers attached to it—invisible to the public internet. | Keeps the database completely off the public internet (port `5432` is never exposed). | `schooly-backend` connects to `jdbc:postgresql://postgres:5432/schooly_db` privately. |

### Networking, DNS & Security
| Term | Plain-English Definition | Why It Matters | How Schooly Uses It |
| :--- | :--- | :--- | :--- |
| **DNS (`A` and `CNAME`)** | The internet's phonebook: `A` maps a domain to an IP; `CNAME` maps a domain to another domain. | Routes users to the right server (`app`, `dev`, `api`) cleanly. | Cloudflare manages `dm-tech.in`: `api` (`A` → `62.146.238.8`), `app` & `dev` (`CNAME` → Vercel). |
| **Cloudflare DNS Only vs. Proxied** | *DNS Only* (gray cloud) sends traffic straight to your server; *Proxied* (orange cloud) routes through Cloudflare first. | Vercel and Caddy need direct DNS verification to issue SSL certificates cleanly. | `api`, `app`, and `dev` all use **DNS Only (gray cloud)**. |
| **Reverse Proxy (Caddy 2.9)** | A front-door web server that receives public HTTPS traffic (`443`) and forwards it internally to Spring Boot (`8080`). | Handles HTTPS certificates automatically, adds security headers, and hides internal app ports. | `schooly-caddy` terminates TLS for `https://api.dm-tech.in` and proxies to `backend:8080`. |
| **TLS / HTTPS (Let's Encrypt)** | Encrypts traffic between browser and server using free, auto-renewed digital certificates. | Protects logins, tokens, and student data from interception. | Caddy auto-provisions and renews Let's Encrypt certificates for `api.dm-tech.in`. |
| **CORS (Cross-Origin Resource Sharing)** | A browser security rule where the backend explicitly lists which frontend domains may call its API. | Stops random websites from making authenticated requests to your API on behalf of your users. | Spring Boot checks `APP_CORS_ALLOWED_ORIGINS` (e.g., `https://app.dm-tech.in` on Prod; `https://dev.dm-tech.in` on Dev). |
| **Preflight (`OPTIONS`) Request** | An automatic check the browser sends *before* `POST`/`PUT`/`DELETE` to ask the backend if the origin is allowed. | If the frontend domain isn't in `APP_CORS_ALLOWED_ORIGINS`, Spring returns `403 Invalid CORS request`. | Seen when adding `app.dm-tech.in` and `dev.dm-tech.in` before updating backend env vars. |
| **UFW (Firewall)** | Uncomplicated Firewall on Ubuntu that blocks all incoming ports except those explicitly allowed. | Shrinks attack surface so only SSH (`22`), HTTP (`80`), and HTTPS (`443`) are reachable. | Configured by `bootstrap.yml`; port `5432` (Postgres) and `8080` (Spring) stay blocked publicly. |
| **Fail2ban** | Watches server logs and temporarily bans IPs that repeatedly fail SSH logins. | Blocks automated brute-force bots scanning public VPS IPs. | Installed and enabled on Contabo by `bootstrap.yml`. |
| **SSH Key Pair** | A cryptographic private key (stays on your Mac) + public key (on the VPS) for passwordless secure login. | Much stronger than passwords and required for automated Ansible runs. | `~/.ssh/schooly_vps` authenticates Ansible and SSH to `root@62.146.238.8`. |

### Automation, Database & Reliability
| Term | Plain-English Definition | Why It Matters | How Schooly Uses It |
| :--- | :--- | :--- | :--- |
| **Ansible (IaC)** | Infrastructure-as-Code tool that configures servers and deploys apps using repeatable YAML playbooks over SSH. | No manual SSH guesswork; every deployment follows the exact same verified steps. | `deploy/ansible/playbooks/` (`bootstrap.yml`, `deploy.yml`, `rollback.yml`). |
| **Idempotency** | Running the same automation script 1 time or 10 times produces the exact same safe end state. | Lets you re-run `bootstrap.yml` or `deploy.yml` safely without breaking existing setup or data. | All Ansible tasks check existing state and never wipe `schooly_pgdata`. |
| **Ansible Vault** | Encrypts secret files (DB passwords, JWT secret, backup passphrase) with AES-256 using a master password. | Keeps secrets encrypted on disk and out of Git while letting Ansible inject them at deploy time. | `deploy/ansible/group_vars/vault.yml` (gitignored + encrypted). |
| **Flyway** | Tracks and applies numbered SQL schema migrations (`V1__...sql`, `V2__...sql`) automatically on app startup. | Keeps every environment's database schema identical and version-controlled. | Owns all 124+ schema migrations in `schooly-backend`; Hibernate DDL is set to `none`. |
| **HikariCP** | High-speed JDBC connection pool inside Spring Boot that reuses open database connections. | Prevents opening a new TCP/SSL connection per HTTP request and caps memory usage. | Tuned for the VPS RAM budget alongside Tomcat threads and JVM heap. |
| **`pg_dump` / `pg_restore`** | PostgreSQL utilities to export a database to a portable SQL/archive file and import it into another server. | Enables safe, read-only database migration and daily logical backups. | Used to migrate Neon (PG 18.7) → Contabo (PG 16.16) without touching Neon. |
| **CI/CD (GitHub Actions)** | *CI* runs tests/builds automatically on every PR; *CD* deploys verified code to Dev or Prod. | Catches bugs before merge and eliminates forgotten build steps. | `.github/workflows/ci.yml`, `cd.yml`, `cd-dev.yml`, `cd-prod.yml`, `main-pr-guard.yml`. |
| **Branch Protection / Ruleset** | Server-side GitHub rule blocking direct pushes to `main` and requiring PR approval + green CI checks. | Guarantees nothing reaches Production without being verified on `dev` first. | Enforced on `main` in both repos (`dev` → `main` PRs only). |

---

## 2. Why We Migrated (Schooly vs. Industry Standards)

### The Problem with Free/Starter PaaS for Production
1. **Cold Starts & Latency:** Starter Render instances sleep after inactivity (30–60s wakeup delay), causing login timeouts for schools.
2. **RAM Ceilings:** Constrained containers (~512 MB) leave almost no headroom for JVM Heap + Metaspace + Thread stacks + HikariCP, risking OOM kills.
3. **Database Network Hop:** Calling remote serverless Postgres over the public internet adds TLS handshake and round-trip latency on every query.
4. **Cost at Scale:** Upgrading PaaS compute + managed Postgres scales steeply compared to a single 8 GB VPS.

### How Industry-Standard SaaS Separates Environments
Standard SaaS teams **never** test on the production database and **never** share one URL between Dev and Prod:
- **Dev/Staging:** Cheap or managed sandbox (Render + Neon) tied to the `dev` branch, with its own URL (`dev.dm-tech.in`) and visual `DEV` indicator.
- **Production:** Dedicated, predictable compute (Contabo VPS: 4 vCPU / 8 GB RAM / 100 GB SSD) tied strictly to `main`, with private DB networking, automated encrypted backups, and rollback capability.

---

## 3. Current Architecture: Prod vs. Dev

```mermaid
flowchart LR
  subgraph DEV["DEV ENVIRONMENT (branch: dev)"]
    DevUI["Vercel Preview\nhttps://dev.dm-tech.in\n(Shows amber DEV badge)"]
    DevAPI["Render Backend\nhttps://schooly-backend-2pky.onrender.com"]
    NeonDB["Neon PostgreSQL 18.7\n(Serverless Cloud)"]
    DevUI -->|"HTTPS + CORS"| DevAPI
    DevAPI -->|"TLS Pooler"| NeonDB
  end

  subgraph PROD["PRODUCTION ENVIRONMENT (branch: main)"]
    ProdUI["Vercel Production\nhttps://app.dm-tech.in"]
    subgraph VPS["Contabo Singapore VPS (62.146.238.8)"]
      Caddy["Caddy 2.9\nhttps://api.dm-tech.in\n(Auto Let's Encrypt)"]
      ProdAPI["Spring Boot 4 / Java 17\nschooly-backend:8080"]
      ProdDB["PostgreSQL 16.16\nschooly-postgres:5432\n(Private Network + Volume)"]
      Caddy --> ProdAPI
      ProdAPI --> ProdDB
    end
    ProdUI -->|"HTTPS + CORS"| Caddy
  end
```

### Environment Details Summary

| Layer | Dev / Testing | Production |
| :--- | :--- | :--- |
| **Git Branch** | `dev` | `main` (protected — PR from `dev` only) |
| **Frontend URL** | `https://dev.dm-tech.in` | `https://app.dm-tech.in` *(legacy: `app-rouge-seven-34.vercel.app`)* |
| **Frontend Host** | Vercel Preview (`VITE_APP_ENV=development`) | Vercel Production (`VITE_APP_ENV=production`) |
| **Visual Indicator** | Amber **`DEV`** badge in top header | None (clean production UI) |
| **Backend URL** | `https://schooly-backend-2pky.onrender.com` | `https://api.dm-tech.in` |
| **Backend Host** | Render (auto-deploy on `dev`) | Contabo Singapore VPS (`62.146.238.8`, Docker Compose) |
| **Database** | Neon PostgreSQL 18.7 | Private PostgreSQL 16.16 (`schooly_db`, role `schooly_app`) |
| **Database Exposure** | Managed cloud TLS | Private Docker network only (port `5432` closed on UFW) |
| **TLS / HTTPS** | Vercel + Render managed | Vercel + Caddy 2.9 (Let's Encrypt auto-renew) |
| **DNS Provider** | Cloudflare (`dm-tech.in`, DNS Only) | Cloudflare (`dm-tech.in`, DNS Only) |
| **CORS Origins** | `https://dev.dm-tech.in`, `http://localhost:3000`, etc. | `https://app.dm-tech.in`, `https://app-rouge-seven-34.vercel.app`, `https://dm-tech.in` |

---

## 4. End-to-End Migration Blueprint (How We Did It)

### Phase 1: Infrastructure Audit & Hardening
- Audited existing `deploy/ansible/`, `Dockerfile`, `application.properties`, and Vercel config.
- Removed the frontend container from the VPS Compose template (frontend stays on Vercel).
- Fixed the backend Docker healthcheck (`wget` missing in runtime image) and `CORS_ALLOWED_ORIGINS` → `APP_CORS_ALLOWED_ORIGINS` env mismatch.
- Configured `.gitignore` in both repos to block `.env`, `hosts.ini`, `all.yml`, `vault.yml`, keys, and DB dumps.

### Phase 2: VPS Provisioning (`bootstrap.yml`)
- Configured `deploy/ansible/inventory/hosts.ini` with `62.146.238.8`, `root`, and `~/.ssh/schooly_vps` (preserving SSH host-key verification).
- Ran `ansible-playbook playbooks/bootstrap.yml` to idempotently install Docker Engine, Docker Compose v2, UFW (`22`, `80`, `443` TCP/UDP only), Fail2ban, and `/opt/schooly` directories.

### Phase 3: Secrets & DNS Readiness
- Generated strong random secrets for Postgres admin, `schooly_app` role, JWT signing, and backup encryption inside `deploy/ansible/group_vars/vault.yml`, encrypted with `ansible-vault encrypt`.
- Added Cloudflare DNS `A` record `api.dm-tech.in → 62.146.238.8` (DNS Only) and verified propagation with `dig +short api.dm-tech.in`.

### Phase 4: Backend Deployment (`deploy.yml`)
- Ran `ansible-playbook playbooks/deploy.yml --ask-vault-pass`.
- Built versioned Docker image tagged with the Git commit SHA (enabling instant rollback via `rollback.yml`).
- Started private PostgreSQL 16, initialized least-privilege role `schooly_app`, ran Flyway migrations, started Spring Boot + Caddy, and verified `https://api.dm-tech.in` HTTPS + health endpoint.

### Phase 5: Database Migration (Neon PG 18.7 → Contabo PG 16.16)
- Performed a **read-only** `pg_dump` from Neon without altering or deleting any Neon data.
- Because Neon runs PostgreSQL 18.7 while Contabo runs PostgreSQL 16.16, used a temporary `postgres:18-alpine` container for `pg_dump` and stripped PG 18–only directives (`\restrict`, `\unrestrict`, `SET transaction_timeout`) before restoring into Contabo PG 16.
- Verified row/table integrity: **176 tables**, **144 users**, **14 schools**, **124/124 Flyway schema history rows**.

### Phase 6: Frontend Cutover & Dev/Prod Split
- Connected `schooly-web` to Vercel Git integration and configured separate domains in Cloudflare + Vercel:
  - `app.dm-tech.in` → Production (`main`) → `https://api.dm-tech.in`
  - `dev.dm-tech.in` → Preview (`dev`) → `https://schooly-backend-2pky.onrender.com`
- Added local one-command Vite modes (`npm run dev`, `npm run dev:render`, `npm run dev:prod`).
- Added CI/CD workflows + GitHub Branch Rulesets + `main-pr-guard.yml` so changes flow strictly `dev` → verified → approved PR → `main`.

---

## 5. Real Issues Encountered & Lessons Learned

| Issue We Hit | Root Cause | Fix & Takeaway |
| :--- | :--- | :--- |
| **`01-init-app-role.sh` failed with `no_log`** | Postgres 16 used `scram-sha-256` on local socket and directory permissions were `0750` instead of `0755`. | Export `PGPASSWORD`, set `0755` on init dir, and keep `no_log: true` while logging safe non-secret exit diagnostics. |
| **Hibernate startup failed on `ddl-auto=validate`** | Pre-existing column `school_entrance_exams.score` was `numeric` in DB vs `float(53)` in JPA mapping. | Set `hibernate_ddl_auto: "none"` in production—**Flyway** is the single source of truth for schema, not Hibernate. |
| **`pg_dump` version mismatch (PG 18 vs PG 16)** | A PG 16 client cannot dump from a PG 18 server, and PG 18 emits `transaction_timeout` / `\restrict`. | Always match `pg_dump` major version to the **source** DB, and sanitize newer directives when downgrading major versions. |
| **`OPTIONS /auth/login` returned `403 Invalid CORS`** | New frontend domains (`app.dm-tech.in` and `dev.dm-tech.in`) weren't yet in live `APP_CORS_ALLOWED_ORIGINS`. | Whenever you add a new frontend domain, update `APP_CORS_ALLOWED_ORIGINS` on its matching backend and restart. |
| **`git checkout dev` blocked by `index.html`** | `index.html` uses `--skip-worktree` for local window title, so `git stash` ignores it. | Temporarily run `git update-index --no-skip-worktree index.html && git checkout -- index.html` before switching branches. |
| **GitHub showed >50% HTML in Java backend repo** | A generated 6.5 MB `graphify-out/graph.html` was committed *before* `graphify-out/` was added to `.gitignore`. | `.gitignore` only ignores *untracked* files; use `git rm -r --cached <dir>` to untrack already-committed artifacts. |

---

## 6. Operational Safety & Backup Checklist

- **Never run `docker compose down -v`** on Contabo — the `-v` flag deletes the `schooly_pgdata` volume.
- **Keep migrations PostgreSQL 16 compatible** — Dev runs on Neon (PG 18.7), but Prod runs on PG 16.16.
- **Test restores, not just backups** — Daily encrypted logical backups are configured under `/opt/schooly/scripts/backup-postgres.sh` & `restore-postgres.sh`; periodically verify a restore onto a staging DB.
- **Never commit secrets** — Keep `vault.yml`, `all.yml`, `hosts.ini`, `.env`, and `.pem`/`.key` files gitignored.
- **Rotate legacy fallback credentials** — Any historical credentials previously committed in Git history should be rotated even after removing them from source files.
