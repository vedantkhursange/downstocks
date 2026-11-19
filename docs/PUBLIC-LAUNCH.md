# DownStocks — Public Launch Plan

Goal: turn DownStocks from a one-person app on a Mac into a **free public website** where anyone
can sign up and learn trading with virtual money, like a real broker's app but with no real money,
no KYC and no real orders.

Status (2026-11-19, branch `feature/public-site`): multi-user accounts with OTP login, Postgres +
Flyway, the public pages, Kubernetes manifests and the CI pipeline are built and tested locally
(see `docs/DEPLOY.md`). Nothing has been bought, created, pushed or deployed. Prices below are rough, from web searches in Nov 2026, and
need checking on each provider's own pricing page before you pay for anything.

---

## 0. Decisions you need to make

| # | Decision | Options | My recommendation |
|---|----------|---------|-------------------|
| D1 | **Login methods** | (a) Email OTP + password, (b) also phone OTP by SMS, (c) also "Sign in with Google" | Beta: **email OTP + password**. Public launch: **add phone OTP** once DLT registration is done (see §1.3). Google sign-in is optional. |
| D2 | **Hosting** | (a) one small VPS, (b) Google Cloud Run + Cloud SQL, (c) Render / Railway / Fly | **(a) one VPS with 4 GB RAM** in India or Singapore. Cheapest, simplest, always on. |
| D3 | **Database** | (a) Postgres on the same VPS, (b) Neon / Supabase free tier, (c) Cloud SQL | Beta: **(a) on the same VPS** with nightly backups. Move to managed later if it grows. |
| D4 | **Domain name** | e.g. `downstocks.in`, `downstocks.com`, or a subdomain of a domain you already own | First check the name is free and not someone else's trademark. A `.in` is cheap (about ₹500–900 a year). |
| D5 | **Market data source** | (a) keep the free unofficial feeds (beta only), (b) licensed delayed data, (c) a broker or vendor API with redistribution rights | **Beta: (a) for invited friends only. Public launch: blocked until (b) or (c) is in writing.** See §5. This is the biggest decision. |
| D6 | **Auto-trader in the public version** | (a) leave it out, (b) per-user, off by default | **(a) leave it out** at first. It can look like the site trades or gives tips for people. |
| D7 | **Monthly budget** | | Beta about **₹1,000–2,500 a month**. Public launch with licensed data is likely **₹10,000+ a month** (see §8). |

---

## 1. Accounts: sign-up, login, OTP, and one account per person

### What exists today
- One login from properties (`downstocks.user` / `downstocks.password` in `auth/AuthService`).
- Login returns a random session token saved in the database (`SessionToken`), sent as `Authorization: Bearer`. That part can stay.
- **One shared account.** `Account.ID = 1`, and orders, trades, positions, funds, journal,
  watchlists and chart drawings all belong to that one account. On a public site everyone would
  see and trade the same money. This must change first.

### 1.1 How it should work (like a real broker app)
1. **Logged-out visitors** see only a public landing page (what DownStocks is, "paper trading
   only" notice, Sign up / Log in buttons), plus the Terms and Privacy pages.
2. **Sign up**: enter **email or phone number**. We send a 6-digit **OTP**. After the code checks
   out they choose a display name and (for email) a password, and accept the Terms. The account
   gets its starting virtual funds (₹1,00,000, same as today).
3. **Log in**: either
   - email or phone + **OTP** (no password needed), or
   - email + **password** (BCrypt-hashed, never stored in plain text).
4. **Every** trading page and every `/api/...` call except sign-up, login, OTP and health
   **requires a logged-in session**. Nobody can place a trade without an account.
5. **Forgot password**: OTP to the email or phone on the account, then set a new password.
6. **Profile page**: change name and password, add or verify a second contact (phone or email),
   log out of all devices, **delete my account** (removes their data).
7. Sessions: same 30-day token as today, plus "log out everywhere". Use an HttpOnly cookie instead of
   `localStorage` so a malicious script can't steal it.

No KYC, PAN or bank details are ever collected. It is all virtual money.

### 1.2 OTP rules (to stop abuse and SMS bills)
- 6-digit code, valid 5 minutes, at most 5 wrong tries, then a new code is needed.
- Store only a **hash** of the code, never the code itself.
- Limit sends: about 1 per 60 seconds and 5 per hour per phone/email, plus a cap per IP address.
- Add a CAPTCHA (Cloudflare Turnstile is free) before sending an SMS. Bots love to trigger SMS
  to premium numbers ("SMS pumping") and you pay for each one.
- Same "code sent" message whether or not the account exists, so people can't probe who is
  signed up.

### 1.3 Sending the OTP

| Channel | Provider | Cost | Notes |
|---------|----------|------|-------|
| Email | Resend (free plan) | **₹0** up to 3,000 emails a month / 100 a day | Needs your domain's DNS records (SPF/DKIM). Amazon SES is about $0.10 per 1,000 emails if you outgrow it. |
| SMS (India) | MSG91 or similar Indian provider | about **₹0.16–0.25 per SMS + 18% GST** | **TRAI DLT registration is mandatory** for SMS in India: register yourself or your business, a 6-letter sender ID and the exact OTP message template. One-time fee about **₹5,900**. Approval can take days to weeks. Twilio works too but costs about twice as much in India. |

So: **email OTP is free and can ship in the beta. Phone OTP costs a little and needs the DLT
paperwork first.** The code will be written so SMS can be switched on later with no other changes.

### 1.4 Code changes (Step 2)
- New `User` entity: `id`, `email` (unique, nullable), `phone` (unique, nullable, E.164 format such
  as `+9198…`), `passwordHash` (BCrypt, nullable for OTP-only users), `displayName`,
  `emailVerified`, `phoneVerified`, `role` (USER / ADMIN), `createdAt`, `lastLoginAt`, `disabled`.
- New `OtpCode` entity (hashed code, target, purpose, expiry, attempts) and `OtpSender`
  interface with `EmailOtpSender` (Resend) and `SmsOtpSender` (MSG91) implementations, plus a
  console sender for local testing.
- `SessionToken.username` → `userId`. `AuthFilter` puts the `userId` on the request.
- Add `userId` to **every** per-user entity and scope every query and repository method to it:
  `Account` (one per user instead of `ID = 1`), `FundTxn`, `PaperOrder`, `Trade`,
  `JournalEntry`, `Watchlist`, `ChartDrawings` (key becomes `userId + instrumentKey`).
- The `MatchingEngine` keeps running once for everybody but fills each order into its owner's
  account. `Events` (toasts) are split per user so nobody sees another person's fills.
- **Shared** across users (fine, and cheaper): quotes, candles, instruments, option chains, scanner
  results. One server-side cache serves everyone, so 1,000 users watching RELIANCE cost one
  upstream fetch, not 1,000.
- Spring Security (BCrypt, CSRF, security headers) replaces the hand-written filter.
- Rate limiting (Bucket4j) on login, OTP, sign-up and order placement.
- Tests: user A can never read or change user B's orders, positions, funds, journal, watchlists
  or drawings, checked API by API.
- Frontend: landing page, sign-up / login / OTP / forgot-password screens, route guard (redirect
  to login), profile page, legal footer on every page.

### 1.5 Admin view
A small `/admin` page (role ADMIN only): user count, sign-ups per day, active users, disable a
user, reset a user's virtual funds, see market-data health and error counts. No viewing other
people's passwords (there are none to view; they are hashed).

---

## 1B. Database design: every person's own data

Each user has their own funds, orders, trades, positions, journal, watchlists and drawings.
Market data (instruments, quotes, candles) is **shared** by everyone and isn't stored per user.

### Tables and relations

```
users ─┬─< auth_identity      (email / phone, verified flag)       1 user : many logins
       ├─< otp_code           (hashed code, purpose, expiry, tries)
       ├─< session_token      (login sessions, one per device)
       ├── account            (cash, total added)                  1 user : exactly 1
       ├─< fund_txn           (add funds, charges, P&L, delivery)  ledger of cash moves
       ├─< paper_order ──< trade                                   1 order : many fills
       │        └── order_group (bracket / OCO: entry + SL + target share a group_id)
       ├─< journal_entry ── (optional link to order_group)
       ├─< watchlist ──< watchlist_item (instrument_key, position)
       ├─< chart_drawing      (unique: user_id + instrument_key)
       ├─< user_setting       (theme, default product, etc.)
       └─< audit_log          (login, password change, funds reset; for admin/support)

instrument (shared, refreshed daily from the instruments file; key = instrument_key)
   ↑ referenced by paper_order, trade, watchlist_item, chart_drawing, journal_entry
```
(`──<` means "one to many". `──` means "one to one" or "optional link".)

### Main tables (Postgres, created by Flyway migrations)

| Table | Key columns | Notes |
|-------|-------------|-------|
| `users` | `id` (bigint), `display_name`, `password_hash` (BCrypt, nullable), `role`, `status` (ACTIVE/DISABLED/DELETED), `created_at`, `last_login_at`, `terms_accepted_at` | The person. No KYC, PAN or bank data. |
| `auth_identity` | `id`, `user_id` → users, `type` (EMAIL/PHONE), `value` (lower-cased email or `+91…`), `verified_at` | **Unique (type, value).** One user can log in with both email and phone. |
| `otp_code` | `id`, `target`, `purpose` (SIGNUP/LOGIN/RESET/VERIFY), `code_hash`, `expires_at`, `attempts`, `consumed_at` | Deleted by a cleanup job after a day. |
| `session_token` | `token_hash` (PK), `user_id`, `created_at`, `expires_at`, `user_agent`, `ip` | Store a hash of the token, so a database leak doesn't leak logins. |
| `account` | `user_id` (PK, → users), `cash`, `total_added`, `created_at`, `version` | Replaces today's `Account.ID = 1`. `version` gives optimistic locking so two fills can't overwrite each other's cash update. |
| `fund_txn` | `id`, `user_id`, `time`, `kind`, `amount`, `balance_after`, `note` | Every cash change. The audit trail of the account. |
| `paper_order` | `id`, `user_id`, `instrument_key`, `side`, `product`, `order_type`, `status`, `qty`, `price`, `trigger_price`, `filled_qty`, `avg_price`, `stop_loss`, `target`, `group_id`, `amo`, `trade_date`, timestamps | Index `(user_id, trade_date)` and `(status)`. The matching engine scans open orders across all users. |
| `trade` | `id`, `user_id`, `order_id` → paper_order, `instrument_key`, `side`, `product`, `qty`, `price`, `charges`, `realised_pnl`, `time`, `trade_date` | Each fill. Index `(user_id, trade_date)`. |
| `journal_entry` | `id`, `user_id`, `group_id`, `instrument_key`, `setup`, `plan`, `entry/stop/target`, `qty`, `planned_risk`, `status`, `pnl`, `r_multiple`, `rules_followed`, `notes` | Same fields as today plus `user_id`. |
| `watchlist` / `watchlist_item` | `watchlist(id, user_id, name, position)`, `item(watchlist_id, instrument_key, position)` | Max lists and items per user enforced in the service (100 items, as today). |
| `chart_drawing` | `id`, `user_id`, `instrument_key`, `json` (JSONB), `updated_at` | **Unique (user_id, instrument_key).** |
| `audit_log` | `id`, `user_id`, `action`, `detail`, `ip`, `time` | Security events only, not every click. |

**Positions are not a table.** Like today, `PositionService` works them out from the user's
trades, so the numbers can never drift out of step. If that gets slow with many users, cache them in
memory per user.

### Data rules
- **Money columns become `NUMERIC(18,2)` / Java `BigDecimal`**. Today they are `double`, which
  can produce cents-rounding errors such as ₹0.30000000004. Prices use `NUMERIC(14,4)`.
- Every per-user table has `user_id NOT NULL REFERENCES users(id) ON DELETE CASCADE`, so "delete
  my account" removes all their data in one go.
- Foreign keys and unique constraints in the database itself, not just in Java.
- Order placement and fills run in one database transaction: order status, trade row, account cash
  and fund_txn either all change together or not at all.

### How data flows (same layers as a typical Spring production app)

```
React UI  ──HTTP + session cookie──▶  Controller (/api/...)       reads userId from the session, never from the request body
                                         │  request/response DTOs (records), validated with @Valid
                                         ▼
                                      Service                       business rules: margin check, charges, fills, OCO
                                         │  @Transactional
                                         ▼
                                      Repository (Spring Data JPA)  every method takes userId: findByUserIdAndId(...)
                                         ▼
                                      PostgreSQL (Flyway-managed schema)
```

- Controllers return **DTOs**, not JPA entities, so internal fields (like `user_id` and password
  hash) never leak to the browser.
- The **userId always comes from the logged-in session**. Asking for `/api/orders/42` when order
  42 belongs to someone else returns **404**, as if it didn't exist.
- Errors come back in one JSON shape (`{error, code}`), and the UI shows them as toasts like today.
- The UI keeps polling as it does now. The data it gets is just scoped to the logged-in user.

---

## 2. Database: H2 file → PostgreSQL

Today: H2 database in a file (`data/downstocks.mv.db`) with `ddl-auto=update`, which means
Hibernate changes tables on its own. That's fine for one person, risky for many.

- **PostgreSQL** is the standard choice, and Spring Boot supports it out of the box.
- **Flyway migrations**: every table change is a numbered SQL file (`V1__init.sql`,
  `V2__users.sql`, …) checked into git, so the database changes the same way everywhere.
  `ddl-auto` becomes `validate`.
- Tests run against a real Postgres via Testcontainers.
- **Backups**: nightly `pg_dump`, compressed and copied off the server (e.g. to Backblaze B2 or
  Cloudflare R2, a few rupees a month), keep 14 days, and test a restore once.

| Option | Cost | Good | Bad |
|--------|------|------|-----|
| Postgres on the same VPS | ₹0 extra | Simple, fast, no limits | You run backups yourself |
| Neon free tier | ₹0 | Managed, branching | About 1 GB storage per project; sleeps when idle (first query after a pause is slow) |
| Supabase free tier | ₹0 | Managed | Free projects pause after about a week without use, so not for a live site |
| Google Cloud SQL (smallest) | about ₹800–2,500 a month | Managed backups | Costs more for the same power |

**Your live H2 data stays where it is.** The public site starts with an empty database. Your
personal app keeps running unchanged on your Mac.

---

## 3. Hosting

### Decision (2026-11-19): build locally, then dev on the existing Oracle server, domain only at prod
1. **Finish everything locally first** (worktree, port 8095, own Postgres in a container).
2. **Dev environment** on the Oracle Cloud k3s node that already runs Orange Express, reached
   by IP: `http://130.210.4.172:<nodePort>`. ₹0 extra.
   - Node: ARM64 (aarch64), 2 cores, 11 GB RAM (about 7.5 GB free), disk 80% full (about 9 GB free).
     DownStocks needs about 1 GB RAM (app plus its own small Postgres), so it fits.
   - Own namespace `downstocks-dev` with CPU/memory **limits**, so it can never starve
     Orange Express. Its own Postgres with a persistent volume (not `emptyDir`).
   - NodePort **30095** (taken already: 30080/30081, 30300/30301, 30808, 30443, 31237). The Oracle
     security list must allow that port. **That's a change in your Oracle account, so I'll ask first.**
     Alternative: a second Cloudflare Tunnel hostname later, when there's a domain.
   - Dev is plain HTTP by IP, so the browser will say "Not secure". Fine for testing. No real
     passwords there.
3. **Production**: buy the domain, then HTTPS through Cloudflare (Tunnel, as Orange Express does) on the
   same node or a separate one if load grows.

### Pipeline: modern, fast, nothing to babysit (not the old Jenkins setup)

```
git push / PR ──▶ GitHub Actions
                   ├─ backend tests (JUnit + Testcontainers Postgres)   cached Maven repo
                   ├─ frontend typecheck + tests + Vite build           cached npm
                   ├─ security: Trivy image scan, Dependabot updates
                   └─ on merge to main:
                        Jib builds the image straight from Maven (no Dockerfile, no Docker daemon),
                        native linux/arm64, layered so a code-only change uploads ~1 MB
                        → push ghcr.io/<you>/downstocks:<git-sha>   (immutable tag per commit)
                        → bump the tag in deploy/overlays/dev/kustomization.yaml (bot commit)
                                     │
                 ArgoCD (already on the cluster) watches deploy/ ─▶ syncs namespace downstocks-dev
                   rolling update with readiness/liveness probes (Actuator), auto-rollback on failure
```

Why this is better than the Orange Express pipeline:
- **No Jenkins server** to run. (The Orange Express Jenkins keeps its jobs in `emptyDir`, so a
  pod restart wipes them.) GitHub Actions runners are free and nothing lives on your node.
- **One tag per commit** instead of a reused `dev-latest`: you always know what's running, and a
  rollback is "sync the previous commit" in ArgoCD.
- **Manifests in the same repo** (`deploy/`) instead of a git submodule with a token inside.
- **Jib** layers dependencies, resources and classes separately, so rebuilds are seconds, not
  minutes.
- **Secrets** are created on the cluster once (`kubectl create secret`, typed by you on the server),
  never in git or chat.
- Prod later = a `deploy/overlays/prod` folder with **manual** sync (a button you press).

### Two environments: dev → prod
| | dev (`downstocks-dev`) | prod (`downstocks-prod`, later) |
|---|---|---|
| Updates | automatically on every merge to `main` | only when you **promote** |
| Address | `http://130.210.4.172:30095` | your domain over HTTPS |
| Data | test data, can be reset | real users, nightly backups |
| Market data | free feeds, invite-only | licensed source (§5) |

**Promote** = copy the image tag that's been tested in dev into `deploy/overlays/prod`
(a small PR you approve), then press Sync in ArgoCD. It's the same image, not a rebuild, so what
you tested is exactly what goes live. Later changes start in dev again and get promoted the same way.
Each environment has its own database, secrets and config. Nothing is shared between them.

The app has **always-on background jobs**: the matching engine (every 1 s), quote poller (every
2 s), expiry checks, and the auto-trader. So it needs a server that **never sleeps**.
"Scale to zero" platforms (Cloud Run default, Render free tier) would freeze open orders.

| Option | Rough monthly cost | Notes |
|--------|------|-------|
| **VPS, 4 GB RAM** (DigitalOcean Bangalore, Hetzner Singapore, Vultr / Lightsail Mumbai) | about **$12–24** (₹1,000–2,100) | One machine runs Docker: the app, Postgres and a Caddy web server. Caddy gets free HTTPS certificates (Let's Encrypt) automatically. **Recommended.** DigitalOcean lists 2 GB at $12 and 4 GB at about $24. Hetzner raised prices in 2026, so check current rates. |
| Google Cloud Run (min instances = 1) + Cloud SQL | about ₹3,000–6,000 | Must set "always on" (min-instances 1, CPU always allocated). More moving parts. |
| Render / Railway / Fly | about $7–25 + database | Easy deploys. Free tiers sleep, so a paid always-on plan is needed. |

Common to all:
- **Dockerfile** (multi-stage: build the React app, build the jar, run on a slim Java 21 image).
- `docker-compose.yml` for the VPS: `app`, `postgres`, `caddy`.
- **CI** with GitHub Actions: on every PR run backend and frontend tests; on merge to `main` build the
  image. Deploys stay manual at first (one command).
- Secrets (database password, Resend key, SMS key) as environment variables on the server,
  never in git.
- Monitoring: a free uptime checker (UptimeRobot / Better Stack) plus app logs.
- India-region server (Mumbai/Bangalore) gives the lowest delay for Indian users. Singapore is fine too.

---

## 4. Domain, DNS and email

- Pick a name (D4). Check it's not a trademark, and **keep original branding**: own logo, colours
  and name, no copying of Upstox/Zerodha visuals.
- `.in` about ₹500–900 a year, `.com` about ₹900–1,300 a year. Any registrar works.
- Put DNS on **Cloudflare (free)**: DNS, basic DDoS protection, optional proxy.
- DNS records: `A` record → VPS IP. SPF + DKIM + DMARC for Resend so OTP emails don't land
  in spam.
- Use the same registrar/DNS setup as your orangeexpress.in site if you like that workflow.

---

## 5. Market data: the biggest risk

### What the app uses today (all unofficial, free, no contract)
- **Yahoo Finance v8 chart API**: live-ish quotes for stocks and indices, candles, scanner.
- **Upstox public historical/intraday candle API**: futures and options prices.
- **Upstox instruments file** (`NSE.json.gz`): the list of tradable instruments.

For you alone on your Mac, this is low-risk personal use. **Serving that data to the public is
different:**
- These endpoints have no public licence for re-display. Yahoo's terms forbid commercial
  re-use, and exchange data (NSE/BSE) carries its own redistribution rules on top.
- Rate limits: one server polling for many users will get blocked, and then the site breaks for
  everyone at once.
- **Being free doesn't change this.** Licensing is about *showing* exchange data to others,
  not about charging money.

### Options

| Option | Rough cost | Notes |
|--------|------|-------|
| **A. Keep current feeds, invite-only beta** | ₹0 | OK for a few friends for testing. Not for an open public site. |
| **B. NSE 15-minute delayed data licence** | NSE tariff sheets show about **₹90,000–1,10,000 a year** for the capital market segment per display medium (website and app are charged separately). F&O is extra. | Official and legal. Paper trading on 15-minute-old prices still works for learning. Matching would use the delayed price. Apply via NSE Data & Analytics. |
| **C. Authorised data vendor** (e.g. TrueData, Global Datafeeds, or similar NSE-licensed vendors) | Ask for a quote. Vendor fees plus exchange fees for public display often run **tens of thousands of rupees a month** for real time. Delayed is cheaper. | The vendor handles the exchange paperwork. You need a contract that **explicitly allows display on a public website**. |
| **D. Broker APIs** (Kite Connect ₹500/month, Dhan Data API about ₹499/month, Upstox API) | Cheap | These are for **your own** trading account. Their terms generally don't let you redistribute data to the public. Treat as **not allowed** unless the broker says yes in writing. |
| **E. End-of-day data only** | Low (NSE publishes bhavcopy files) | Practise on yesterday's close or a "replay" mode. Legal and simple, but less exciting. |
| Real-time NSE licence for an open website | Reported around ₹29 lakh a year for F&O (third-party figure, unverified) | Not realistic for a free site. |

**Do not scrape nseindia.com.** It's against their terms and they block it.

### Recommendation
1. Beta (friends only): option A, with clear "data may be delayed or wrong" notices.
2. Public launch: **email NSE Data & Analytics and 2–3 authorised vendors for a written quote for
   "15-minute delayed NSE equity + F&O, displayed on a free public education website and app".**
   Choose B/C based on the price. Option E is the fallback if the cost is too high.
3. The code gets a `MarketDataProvider` interface so the source can be swapped with a config
   change, plus a "delayed by N minutes" label in the UI.

---

## 6. Legal and safety

- On every page: **"Paper trading only. Virtual money. Not investment advice. DownStocks is not a
  broker and is not affiliated with NSE, BSE, SEBI, Upstox, Zerodha or any broker."**
- **Terms of Use** and **Privacy Policy** pages. India's **DPDP Act 2023** applies to the emails and phone
  numbers we store: say what we collect (email/phone, name, virtual trades), why, how long we
  keep it, and how to delete the account. Collect nothing else.
- **No stock tips, recommendations, "buy this" signals or performance promises.** In India,
  giving investment advice or research needs SEBI registration. The scanner stays a neutral
  tool ("stocks matching your filter"), not advice.
- Auto-trader: left out of the public version (D6). If it's added later: per user, off by default,
  clearly labelled as a virtual-money experiment.
- Leaderboards or prizes: avoid for now (prizes can turn it into a contest that needs its own rules).
- An age gate (18+, or "with parental consent") in the Terms.
- Have a lawyer glance at the Terms/Privacy before the public launch if possible.

---

## 7. Phased plan

### Phase A: Invite-only beta (a few friends)
1. Multi-user accounts: email OTP + password login, per-user data, tests (§1).
2. Postgres + Flyway, Dockerfile, docker-compose (§2, §3).
3. Local test in the worktree on port **8095** with its own data/database. The live app on 8090
   isn't touched.
4. GitHub repo + Actions + ArgoCD app for `downstocks-dev` on the existing Oracle node
   (**repo creation, push, opening the port and creating cluster secrets each need your yes first**).
5. Deploy dev by IP, invite friends with an **invite code** required at sign-up.
   Domain, Cloudflare and Resend come at the production step.
6. Auto-trader off, legal pages up, admin page, backups running.

### Phase B: Free public launch
1. Licensed market data in place (§5). **Launch is blocked on this.**
2. Phone OTP via SMS after DLT approval (§1.3), plus a CAPTCHA.
3. Remove the invite code, then add monitoring, alerts and a restore drill.
4. Optional later: Google sign-in, mobile-friendly polish, learning content (tutorials, glossary).

---

## 8. Rough monthly cost summary

| Item | Beta | Public |
|------|------|--------|
| VPS (4 GB) incl. Postgres | ₹1,000–2,100 | ₹2,000–4,000 (bigger box as users grow) |
| Domain | about ₹50–100 (yearly cost spread out) | same |
| Cloudflare DNS, Let's Encrypt HTTPS, Resend email (free tier), uptime checks | ₹0 | ₹0–1,800 (Resend paid tier if over 3,000 emails a month) |
| Backups storage | about ₹50 | about ₹100 |
| SMS OTP | not used | about ₹0.2–0.3 per SMS (1,000 logins ≈ ₹250) + ₹5,900 one-time DLT |
| Market data | ₹0 (unofficial, invite-only) | **₹8,000+ a month** for delayed data (NSE about ₹1 lakh/yr per segment per medium), more for real time. Get quotes. |
| **Total** | **about ₹1,100–2,300 a month** | **about ₹10,000–15,000+ a month**, mostly data |

---

## Sources (Nov 2026 searches, verify before paying)
- NSE 15-min delayed data tariff: https://nsearchives.nseindia.com/web/sites/default/files/inline-files/Download15mindelayeddatatariff.pdf
- NSE paid real-time data: https://www.nseindia.in/static/market-data/real-time-data-subscription
- TrueData (authorised vendor): https://www.truedata.in/
- Market data commercial use explainer: https://sentisense.ai/blog/market-data-api-commercial-use/
- Upstox API overview: https://upstox.com/developer/api-documentation/api-overview/
- Kite Connect pricing: https://support.zerodha.com/category/trading-and-markets/general-kite/kite-api/articles/kite-connect-api-faqs
- Zerodha API charges 2026: https://cernoquant.com/blog/zerodha-api-charges
- DigitalOcean droplet pricing: https://www.digitalocean.com/pricing/droplets
- Hetzner 2026 price changes: https://findstack.com/resources/hetzner-price-increase-2026
- Neon free plan: https://neon.com/faqs/free-plan-limits-and-quotas
- Neon vs Supabase free plans: https://neon.com/guides/neon-vs-supabase-free-plan
- Resend free tier: https://resend.com/blog/new-free-tier
- Amazon SES pricing: https://aws.amazon.com/ses/pricing/
- SMS OTP cost in India and DLT: https://signops.dev/blog/sms-otp-cost-india/
- SMS OTP pricing India: https://www.messagecentral.com/en-in/blog/sms-otp-pricing-india
- MSG91 pricing 2026: https://uniquedigitaloutreach.in/msg91-vs-udo-sms-pricing-full-cost-comparison/
- DLT registration guide: https://productgrowth.in/insights/consumer/sms-dlt-registration-india/
