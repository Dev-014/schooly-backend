# Schooly Dev & Prod — Quick Reference

## 1. Environments at a Glance

| | **Dev (Testing)** | **Prod (Live)** |
| :--- | :--- | :--- |
| **Branch** | `dev` | `main` *(PR from `dev` only)* |
| **Frontend** | `https://dev.dm-tech.in` *(amber `DEV` badge)* | `https://app.dm-tech.in` |
| **Backend** | `https://schooly-backend-2pky.onrender.com` | `https://api.dm-tech.in` |
| **Server** | Render + Vercel Preview | Contabo VPS (`62.146.238.8`) + Vercel Prod |
| **Database** | Neon PostgreSQL 18.7 | Private PostgreSQL 16 (`schooly_db`) |

---

## 2. Local Development Commands (`schooly-web`)

| Command | Connects To |
| :--- | :--- |
| `npm run dev` | Local backend (`http://localhost:8080`) |
| `npm run dev:render` | Render Dev (`https://schooly-backend-2pky.onrender.com`) + Neon DB |
| `npm run dev:prod` | Contabo Prod (`https://api.dm-tech.in`) *(smoke check only)* |

Local backend (`schooly-backend`):
```bash
./mvnw spring-boot:run
```

---

## 3. Deploying Code

### Dev (Automatic)
1. Push your changes to `dev` in `schooly-backend` and/or `schooly-web`.
2. **Backend**: Render auto-deploys `dev` to Neon DB (`cd-dev.yml` probes health).
3. **Frontend**: Vercel auto-deploys `dev` to `https://dev.dm-tech.in`.
4. Verify everything on `https://dev.dm-tech.in`.

### Prod (Controlled Release)
1. Open a Pull Request: **`dev` → `main`** (CI + `Require PR from dev` must pass, 1 approval).
2. Merge PR into `main`.
3. **Frontend**: Vercel auto-deploys `main` to `https://app.dm-tech.in`.
4. **Backend (Contabo VPS)** — run from your Mac:
   ```bash
   cd /Users/admin/Desktop/Development/private/schooly-backend/deploy/ansible
   ansible-playbook playbooks/deploy.yml --ask-vault-pass
   ```

### Prod Rollback (Contabo Backend)
```bash
cd /Users/admin/Desktop/Development/private/schooly-backend/deploy/ansible
ansible-playbook playbooks/rollback.yml --ask-vault-pass
```

---

## 4. Health & CORS Quick Checks

```bash
# Local
curl -s -i http://localhost:8080/health

# Dev (Render)
curl -s -i https://schooly-backend-2pky.onrender.com/actuator/health

# Prod (Contabo)
curl -s -i https://api.dm-tech.in/actuator/health

# Check Prod container status via SSH
ssh -i ~/.ssh/schooly_vps root@62.146.238.8 "cd /opt/schooly && docker compose ps"
```

---

## 5. Handy Fixes

**Switch Git branches when `index.html` blocks checkout (`schooly-web`):**
```bash
git update-index --no-skip-worktree index.html && git checkout -- index.html && git checkout dev
```

**Added a new frontend domain and seeing `403 Invalid CORS request`?**
- **Dev**: Update `APP_CORS_ALLOWED_ORIGINS` in Render Dashboard → Environment → Save.
- **Prod**: Update `app_cors_allowed_origins` in `deploy/ansible/group_vars/all.yml` and redeploy.

**Golden Rule:** Never run `docker compose down -v` on Contabo (it wipes the PostgreSQL volume).
