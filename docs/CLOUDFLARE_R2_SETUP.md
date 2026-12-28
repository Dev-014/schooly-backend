# Cloudflare R2 Setup Guide (Schooly Object Storage)

Schooly uses **Cloudflare R2** (via the S3-compatible AWS SDK v2 `2.29.50`) for centralized file storage (student/staff documents, homework attachments, expense receipts, school logos, etc.) with a **private bucket** and **presigned URLs**.

---

## 1. Create the R2 Bucket
1. Open the **Cloudflare Dashboard** → **R2 Object Storage**.
2. Click **Create bucket**.
3. Suggested bucket names:
   - Dev: `schooly-dev-files`
   - Prod: `schooly-production-files`
4. Keep the bucket **private** (do **not** enable public `r2.dev` access).

---

## 2. Create an R2 API Token
1. In **R2 Object Storage**, go to **Manage R2 API Tokens** → **Create API Token**.
2. Configure:
   - **Permissions:** `Object Read & Write`
   - **Specify bucket(s):** select your Schooly bucket(s)
3. Copy and save:
   - **Account ID** (from the R2 Overview page or endpoint URL)
   - **Access Key ID** → `R2_ACCESS_KEY_ID`
   - **Secret Access Key** → `R2_SECRET_ACCESS_KEY`
   - **S3 API Endpoint** → `R2_ENDPOINT` (format: `https://<ACCOUNT_ID>.r2.cloudflarestorage.com` — **do NOT include `/<bucket-name>` at the end**)

---

## 3. Configure CORS Policy on the Bucket
Because the browser uploads directly to R2 using presigned `PUT` URLs, open **Bucket → Settings → CORS Policy** and paste:

```json
[
  {
    "AllowedOrigins": [
      "https://app.dm-tech.in",
      "https://dev.dm-tech.in",
      "http://localhost:3000",
      "http://localhost:5173",
      "http://127.0.0.1:3000"
    ],
    "AllowedMethods": ["GET", "PUT", "HEAD"],
    "AllowedHeaders": ["Content-Type", "ETag", "Content-Length"],
    "ExposeHeaders": ["ETag"],
    "MaxAgeSeconds": 3600
  }
]
```

> **Note:** Remove `http://localhost:*` origins from the **production** bucket once you split dev and prod buckets.

---

## 4. Set Environment Variables

### Local (`schooly-backend/.env`)
```env
APP_STORAGE_PROVIDER=r2
R2_ENDPOINT=https://<ACCOUNT_ID>.r2.cloudflarestorage.com
R2_BUCKET=schooly-dev-files
R2_ACCESS_KEY_ID=<your_r2_access_key_id>
R2_SECRET_ACCESS_KEY=<your_r2_secret_access_key>
```
Leave `APP_STORAGE_PROVIDER=local` to keep using local disk (`MockStorageProvider`).

### Dev (Render Dashboard → Environment)
Add these variables and trigger a redeploy:
- `APP_STORAGE_PROVIDER` = `r2`
- `R2_ENDPOINT` = `https://<ACCOUNT_ID>.r2.cloudflarestorage.com`
- `R2_BUCKET` = `schooly-dev-files`
- `R2_ACCESS_KEY_ID` = `<dev_access_key_id>`
- `R2_SECRET_ACCESS_KEY` = `<dev_secret_access_key>`

### Prod (Contabo VPS via Ansible)
1. In `deploy/ansible/group_vars/vault.yml` (via `ansible-vault edit`):
   ```yaml
   vault_r2_access_key_id: "<prod_access_key_id>"
   vault_r2_secret_access_key: "<prod_secret_access_key>"
   ```
2. In `deploy/ansible/group_vars/all.yml`:
   ```yaml
   storage_provider: "r2"
   r2_endpoint: "https://<ACCOUNT_ID>.r2.cloudflarestorage.com"
   r2_bucket: "schooly-production-files"
   ```
3. Deploy:
   ```bash
   cd deploy/ansible
   ansible-playbook playbooks/deploy.yml --ask-vault-pass
   ```

---

## 5. Smoke Test Checklist
1. Check backend startup logs for:
   `Cloudflare R2 client initialized for endpoint <account>.r2.cloudflarestorage.com`
2. Upload a file (e.g., homework attachment or leave document) in the UI and confirm:
   - `POST /api/v1/files/upload-init` returns a `https://<ACCOUNT_ID>.r2.cloudflarestorage.com/...` URL.
   - Browser `PUT` returns `200 OK` (no CORS error, no `x-amz-server-side-encryption` header mismatch).
   - File appears inside the R2 bucket under `schools/{schoolId}/...`.
3. Preview and download the file via `GET /api/v1/files/{id}/download`.
4. Delete the test file and confirm it is removed from the bucket.
