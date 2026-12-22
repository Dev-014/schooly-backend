# Schooly VPS Deployment with Ansible + Docker Compose + Caddy

This directory automates provisioning and deploying **Schooly** (`schooly-web` + `schooly-backend` + `Caddy` reverse proxy) onto any Ubuntu/Debian VPS, connected to your external managed PostgreSQL database (e.g., Neon Tech).

## Architecture on the VPS
- **Caddy (`:80`, `:443`)**: Automatic Let's Encrypt HTTPS, serves the React SPA (`frontend:80`), and proxies `/api/*`, `/auth/*`, `/onboarding/*`, `/parent/*`, and `/health` to `backend:8080` (zero CORS issues, SSE-ready).
- **Frontend (`schooly-web`)**: Multi-stage Node 22 + Nginx 1.27 Alpine container.
- **Backend (`schooly-backend`)**: Multi-stage Maven + Temurin 17 JRE Alpine container.
- **Database**: External managed PostgreSQL (Neon Tech). Pre-deploy connectivity is verified via `psql` before containers start.

---

## 1. Local Prerequisites (Your Mac)
```bash
brew install ansible
```

## 2. Configure Inventory & Variables
From `schooly-backend/deploy/ansible/`:
```bash
cp inventory/hosts.ini.example inventory/hosts.ini
cp group_vars/all.yml.example group_vars/all.yml
```
Edit both files:
- `inventory/hosts.ini`: Set `ansible_host=<YOUR_VPS_IP>` and `ansible_ssh_private_key_file`.
- `group_vars/all.yml`:
  - Set `app_domain` (or `:80` for initial IP-only testing).
  - Set `repo_url_backend` and `repo_url_web`.
  - Set `db_url`, `db_username`, `db_password` (Neon Tech).
  - Generate `jwt_secret` with `openssl rand -base64 48`.

> **Tip**: Keep `hosts.ini` and `group_vars/all.yml` out of Git (they are ignored by `.gitignore` or can be encrypted with `ansible-vault encrypt group_vars/all.yml`).

## 3. Run Initial VPS Bootstrap (Once per VPS)
Installs Docker, Docker Compose v2, `postgresql-client`, `fail2ban`, and configures UFW (`22`, `80`, `443`):
```bash
ansible-playbook playbooks/bootstrap.yml
```

## 4. Deploy / Update Schooly
Pulls both repos, renders `backend.env`, `Caddyfile`, and `docker-compose.yml`, verifies Neon DB connectivity, builds & starts containers, and checks `/health`:
```bash
ansible-playbook playbooks/deploy.yml
```
