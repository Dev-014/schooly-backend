# Schooly Contabo Production Deployment (Ansible + Docker Compose + PostgreSQL 16 + Caddy 2.9)

Automates provisioning, deployment, encrypted daily PostgreSQL backups, and one-command rollback of **Schooly Backend + PostgreSQL 16 + Caddy 2.9** on our Contabo Singapore Ubuntu 24.04.5 LTS VPS (`62.146.238.8`, `4 vCPU / 8 GB RAM / 100 GB SSD`), while **Schooly Web (`schooly-web`) remains hosted on Vercel**.

## Architecture
- **Frontend (`schooly-web`)**: Hosted on **Vercel** (`VITE_API_BASE_URL=https://<api_domain>`).
- **Caddy 2.9 (`:80`, `:443`)**: Automatic Let's Encrypt HTTPS, `gzip`/`zstd`, security headers, unbuffered SSE (`flush_interval -1`), proxies `/api/*`, `/auth/*`, `/onboarding/*`, `/import/*`, `/parent/*`, `/health` to `backend:8080`.
- **Backend (`schooly-backend`)**: Versioned Docker image `schooly-backend:<git-sha>` (Java 17 / Spring Boot 4.0.4, G1GC tuned for 3 GiB container limit, HikariCP max 20, Tomcat max 60).
- **PostgreSQL 16 (`postgres:16-alpine`)**: Private `schooly_net` bridge network only (**port `5432` is NOT exposed publicly**), persistent `schooly_pgdata` volume, separate `postgres` superuser and least-privilege `schooly_app` role, tuned for 2 GiB container limit.
- **SSH Administration**: Direct `root` SSH key authentication (`~/.ssh/schooly_vps`, `ansible_become=false`) with strict SSH host-key verification (`host_key_checking = True`).

---

## 1. Configure Variables & Encrypt Ansible Vault
From `schooly-backend/deploy/ansible/`:
1. Edit `group_vars/all.yml` and replace all `REPLACE_WITH_*` placeholders (`api_domain`, `caddy_tls_email`, `repo_url_backend`, `app_cors_allowed_origins`).
2. Edit `group_vars/vault.yml`, replace the `CHANGE_ME_*` placeholders with strong random secrets, and **encrypt it with Ansible Vault**:
   ```bash
   ansible-vault encrypt group_vars/vault.yml
   ```

## 2. Initial VPS Bootstrap (Run Once)
Installs base packages, AWS CLI v2, Docker Engine + Compose v2, Fail2ban, UFW (`22/tcp`, `80/tcp`, `443/tcp`, `443/udp`; blocks `5432/tcp`), and `/opt/schooly` directories:
```bash
ansible-playbook playbooks/bootstrap.yml --ask-vault-pass
```

## 3. Deploy / Update Backend Stack
```bash
ansible-playbook playbooks/deploy.yml --ask-vault-pass
```

## 4. Roll Back Backend Application Image
```bash
ansible-playbook playbooks/rollback.yml --ask-vault-pass
# Or target a specific tag:
ansible-playbook playbooks/rollback.yml --ask-vault-pass -e target_image_tag=<git-sha>
```

## 5. Database Backups & Restore Verification
- Daily encrypted backups run via cron (`/opt/schooly/scripts/backup-postgres.sh`), verify archive TOC with `pg_restore --list`, encrypt with AES-256 GPG, and optionally sync to S3.
- **Important**: Do **not** consider backups operational until you execute and verify an actual restore test using `/opt/schooly/scripts/restore-postgres.sh --confirm-restore <file.dump.gpg>`.
