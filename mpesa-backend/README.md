# XMARKETS / Atherax Pay M-Pesa Backend

Modular Node.js HTTPS service for Safaricom Daraja STK Push collection, status queries, and additive tiered fee routing. Recipients receive the full entered whole-shilling amount; the fee is added on top of the M-Pesa STK Push and routed server-side to `FEE_RECIPIENT_PHONE` (always labeled `XMARKETS` in client responses). All Daraja credentials are read strictly from server environment variables (`process.env`) and are never stored in Firestore or returned to clients.

## Tiered Additive Fee Schedule

- **Under KES 100** (1–99): **0.1%** (rounds to KES 0 on M-Pesa's whole-shilling rail)
- **KES 100 – 1,000**: **1%**
- **KES 1,001 – 10,000**: **2%**
- **Above KES 10,000** (10,001 – 238,095): **5%** (maximum total charge KES 250,000 including fee)

## Safaricom Daraja Endpoints

When `MPESA_ENV=production` (default), requests go to `https://api.safaricom.co.ke` (or `https://sandbox.safaricom.co.ke` when `MPESA_ENV=sandbox`):

- **OAuth Token:** `/oauth/v1/generate?grant_type=client_credentials`
- **STK Push:** `/mpesa/stkpush/v1/processrequest`
- **STK Push Query:** `/mpesa/stkpushquery/v1/query`
- **B2C Payout:** `/mpesa/b2c/v1/paymentrequest`
- **Transaction Status:** `/mpesa/transactionstatus/v1/query`

## Folder Structure

- `server.js` — Express entrypoint, allowlisted CORS & security headers, Firebase Admin init, dark HTML status page (`GET /`), `GET /health`, and `GET /healthz`.
- `config.js` — Reads & validates `MPESA_*` strictly from `process.env` (with non-secret production defaults `6080569`, `7423034`, `CustomerBuyGoodsOnline`), Kenyan phone normalization, Daraja endpoint map, boolean readiness checks, and tiered fee split rounding.
- `darajaClient.js` — Daraja OAuth token cache, `Africa/Nairobi` (UTC+3) timestamps, STK Push, STK Push Query, B2C payout, and Transaction Status requests with redirect blocking and secret redaction.
- `middleware/auth.js` — Firebase ID token verification (including `email` and `emailVerified`), per-user rate limiter, and constant-time secret comparison.
- `routes/vendorRoutes.js` — `/api/vendor/status`, verified-admin-only read-only `/api/vendor/readiness`, and `/api/vendor/token` (one-tap bearer key refresh for Vendor Path without returning raw tokens or keys).
- `routes/paymentsRoutes.js` — `POST /api/payments/stk-push`, `POST /api/payments/callback/:secret` (duplicate-safe with amount check and redacted payload logging), and `GET /api/payments/status/:checkoutRequestId` (supports optional `?query=true` STK Push Query).
- `routes/transferRoutes.js` — `/api/transfer`, `/api/transfer/:checkoutRequestId`, `/api/transfers`, `/api/mpesa/stkpush`, `/api/mpesa/status/:checkoutRequestId`, `/api/mpesa/stkpush/query`, and `/api/mpesa/transaction-status`.
- `routes/callbackRoutes.js` — `/api/mpesa/callback/:secret`, `/api/mpesa/callback/b2c-result/:secret`, `/api/mpesa/callback/b2c-timeout/:secret`, `/api/mpesa/callback/tx-status-result/:secret`, and `/api/mpesa/callback/tx-status-timeout/:secret`.

## Environment Variables

See `.env.example`:

- `MPESA_ENV` — `production` (default) or `sandbox`
- `MPESA_SHORTCODE` — `6080569` (Store / `BusinessShortCode`, also used in STK password)
- `MPESA_PARTY_B` — `7423034` (Buy Goods Till Number)
- `MPESA_TRANSACTION_TYPE` — `CustomerBuyGoodsOnline` (default) or `CustomerPayBillOnline`
- `MPESA_CONSUMER_KEY` — Daraja Consumer Key (set strictly in server env / Secret Manager)
- `MPESA_CONSUMER_SECRET` — Daraja Consumer Secret (set strictly in server env / Secret Manager)
- `MPESA_PASSKEY` — Lipa na M-Pesa Online Passkey (set strictly in server env / Secret Manager)
- `MPESA_CALLBACK_URL` — Public HTTPS base callback URL, e.g. `https://your-backend-domain/api/payments/callback` (both `/api/payments/callback/:secret` and `/api/mpesa/callback/:secret` are automatically wired; you may also set `PUBLIC_BASE_URL` or rely on the Cloud Run `*.run.app` fallback)
- `CALLBACK_SECRET` (or `MPESA_CALLBACK_TOKEN`) — Random token (`openssl rand -hex 32`, minimum 24 chars) appended to callback URLs sent to Safaricom (required; bare `/api/payments/callback` returns `403`)
- `FEE_RECIPIENT_PHONE` — `254706555747` (server-only B2C destination for the platform fee; API responses always mask it to `XMARKETS`)
- `MPESA_B2C_SHORTCODE` — Optional B2C PayBill shortcode (defaults to `MPESA_SHORTCODE`)
- `MPESA_B2C_INITIATOR_NAME` — Safaricom B2C API operator username (required for automatic B2C split payouts and Transaction Status queries)
- `MPESA_B2C_SECURITY_CREDENTIAL` — RSA-encrypted initiator password using Safaricom's public certificate
- `MPESA_B2C_COMMAND_ID` — `BusinessPayment` (default), `SalaryPayment`, or `PromotionPayment`
- `MPESA_TX_STATUS_RESULT_URL` / `MPESA_TX_STATUS_TIMEOUT_URL` — Optional HTTPS overrides for Transaction Status callbacks
- `FIREBASE_PROJECT_ID` — `gen-lang-client-0216177962`
- `FIRESTORE_DATABASE_ID` — `ai-studio-android-xmarkets-32669b3b-71c2-47f0-b5fb-151c30257585`
- `ALLOWED_ORIGIN` — Comma-separated extra browser origins (`https://x-markets.co.ke` and `https://www.x-markets.co.ke` are allowed by default; wildcards `*` are ignored on `/api/*`; native Android clients do not need CORS)

> If `MPESA_B2C_INITIATOR_NAME` and `MPESA_B2C_SECURITY_CREDENTIAL` are not set yet, confirmed STK Push payments stay at `ROUTING_FEE_AND_PAYOUT` with legs marked `AWAITING_B2C_CONFIG` instead of falsely marking payouts completed.

## Deploy / Redeploy to Google Cloud Run

```bash
gcloud config set project gen-lang-client-0216177962

gcloud run deploy xmarkets-mpesa-backend \
  --source . \
  --region europe-west1 \
  --allow-unauthenticated \
  --set-env-vars "MPESA_ENV=production,MPESA_SHORTCODE=6080569,MPESA_PARTY_B=7423034,MPESA_TRANSACTION_TYPE=CustomerBuyGoodsOnline,FEE_RECIPIENT_PHONE=254706555747,FIREBASE_PROJECT_ID=gen-lang-client-0216177962,FIRESTORE_DATABASE_ID=ai-studio-android-xmarkets-32669b3b-71c2-47f0-b5fb-151c30257585"
```

Store secrets (`MPESA_CONSUMER_KEY`, `MPESA_CONSUMER_SECRET`, `MPESA_PASSKEY`, `CALLBACK_SECRET`, and `MPESA_B2C_SECURITY_CREDENTIAL`) in **Google Cloud Secret Manager** and attach them with `--set-secrets`, then set `MPESA_CALLBACK_URL`:

```bash
gcloud run services update xmarkets-mpesa-backend \
  --region europe-west1 \
  --set-secrets "MPESA_CONSUMER_KEY=mpesa-consumer-key:latest,MPESA_CONSUMER_SECRET=mpesa-consumer-secret:latest,MPESA_PASSKEY=mpesa-passkey:latest,CALLBACK_SECRET=mpesa-callback-secret:latest" \
  --update-env-vars "MPESA_CALLBACK_URL=https://YOUR-SERVICE-URL.run.app/api/payments/callback"
```

### Alternative: Publish from a Web/Node.js App

Because the main repository is an Android project (building an APK/AAB), to publish directly inside Google AI Studio you can copy this `mpesa-backend/` folder into a separate Web/Node.js AI Studio app, configure the secret environment variables (`MPESA_CONSUMER_KEY`, `MPESA_CONSUMER_SECRET`, `MPESA_PASSKEY`, `CALLBACK_SECRET`) in its Secrets panel, and click **Publish**. Never hardcode live Daraja credentials into source files.

After deploying, open the service root URL (`/`) or `/health` to confirm it is live, then paste `https://YOUR-SERVICE-URL` into the **Admin Vendor Server** card (**Shared Vendor Server URL (HTTPS)**) inside the Android app or **Live Payment Backend URL** (Developer Path).
