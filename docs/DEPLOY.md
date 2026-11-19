# Running and deploying the public DownStocks

## 1. Run it on your Mac (no Docker needed)

```bash
cd frontend && npm ci && npx vite build      # builds the web app into the backend
cd ../backend && mvn spring-boot:test-run -Dspring-boot.run.main-class=com.downstocks.LocalDownStocks
```

- Opens on **http://localhost:8095** with its own PostgreSQL 16 (embedded, data in `.local-data/`, git-ignored).
- One-time codes are printed in the console (search for `One-time code`), so no mail server is needed.
- Sign up as `admin@localhost.test` to get the Admin page.
- Tests: `cd backend && mvn test` (starts a throwaway Postgres; covers that users can't see each other's data).

## 2. Environments

| | dev | prod (later) |
|---|---|---|
| Namespace | `downstocks-dev` | `downstocks-prod` |
| Address | http://130.210.4.172:30095 | your domain, HTTPS via Cloudflare Tunnel |
| Updates | automatically after every merge to `main` | only when you promote a tested image tag |

## 3. How a change reaches dev

```
PR → GitHub Actions: frontend typecheck/build + backend tests on a real Postgres
merge → Actions: Jib builds ghcr.io/vedantkhursange/downstocks:<commit> (arm64 + amd64), Trivy scans it,
        and a bot commit sets that tag in deploy/overlays/dev/kustomization.yaml
      → ArgoCD (already on the cluster) sees the commit and rolls the app in downstocks-dev
```
Rollback = revert the bot commit (or pick the previous tag) and ArgoCD rolls back.

## 4. One-time setup (each step needs your OK first)

1. **GitHub repo** `vedantkhursange/downstocks` (private), push `main`.
2. **Image access**: either make the `downstocks` package public on GitHub, or create a pull secret on the server:
   `sudo kubectl -n downstocks-dev create secret docker-registry ghcr-pull --docker-server=ghcr.io --docker-username=<you> --docker-password=<read:packages token>`
   and add `imagePullSecrets: [{name: ghcr-pull}]` to `deploy/base/app.yaml`.
3. **ArgoCD repo access** (private repo): add the repo in ArgoCD with a read-only deploy key.
4. **Secrets** (on the server, typed at the keyboard):
   `scp deploy/scripts/create-secrets.sh ubuntu@130.210.4.172:~ && ssh ubuntu@130.210.4.172 ./create-secrets.sh downstocks-dev`
   Use a Gmail **app password** (or Resend SMTP) for login-code emails.
5. **ArgoCD app**: `sudo kubectl apply -f deploy/argocd/downstocks-dev.yaml`
6. **Oracle firewall**: allow TCP **30095** in the VCN security list (and `iptables` on the node if it filters).

## 5. Safety rules for the shared server

- DownStocks lives only in `downstocks-dev`, with a ResourceQuota (max 2 CPU / 2 GiB), so it can't starve Orange Express.
- Never restart Jenkins or anything in `orangy-*`, `argocd`, `vault`.
- The node disk is ~80% full: images are ~160 MB; Postgres asks for 2 GiB, backups 1 GiB.
- Backups: nightly `pg_dump` (7 kept) in the `backups` volume. Copy them off the node regularly.
