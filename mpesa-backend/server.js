"use strict";

const express = require("express");
const { applicationDefault, getApps, initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore } = require("firebase-admin/firestore");
const { FEE_SENT_LABEL, readDarajaConfig } = require("./config");
const { createRequireFirebaseAuth } = require("./middleware/auth");
const { createCallbackRouter } = require("./routes/callbackRoutes");
const { createPaymentsRouter } = require("./routes/paymentsRoutes");
const { createTransferRouter } = require("./routes/transferRoutes");
const { createVendorRouter } = require("./routes/vendorRoutes");

const firebaseProjectId = (process.env.FIREBASE_PROJECT_ID || "gen-lang-client-0216177962").trim();
const firestoreDatabaseId = (
  process.env.FIRESTORE_DATABASE_ID ||
  "ai-studio-android-xmarkets-32669b3b-71c2-47f0-b5fb-151c30257585"
).trim();

const firebaseApp =
  getApps().length > 0
    ? getApps()[0]
    : initializeApp({
        credential: applicationDefault(),
        projectId: firebaseProjectId,
      });

const auth = getAuth(firebaseApp);
const db = getFirestore(firebaseApp, firestoreDatabaseId);
const requireFirebaseAuth = createRequireFirebaseAuth(auth);

const DEFAULT_ALLOWED_ORIGINS = [
  "https://x-markets.co.ke",
  "https://www.x-markets.co.ke",
  "https://subtropical-chimingly-edwin.ngrok-free.dev",
];

function parseAllowedOrigin(raw) {
  const trimmed = String(raw || "").trim();
  if (!trimmed || trimmed === "*") return null;
  try {
    const parsed = new URL(trimmed);
    const isHttps = parsed.protocol === "https:" && Boolean(parsed.hostname);
    const isLocalHttp =
      parsed.protocol === "http:" &&
      (parsed.hostname === "localhost" || parsed.hostname === "127.0.0.1");
    if (!isHttps && !isLocalHttp) return null;
    return parsed.origin;
  } catch {
    return null;
  }
}

const allowedOrigins = new Set(DEFAULT_ALLOWED_ORIGINS);
for (const entry of (process.env.ALLOWED_ORIGIN || "").split(",")) {
  const valid = parseAllowedOrigin(entry);
  if (valid) allowedOrigins.add(valid);
}

function isOriginAllowed(origin) {
  if (typeof origin !== "string" || !origin) return false;
  if (allowedOrigins.has(origin)) return true;
  try {
    const parsed = new URL(origin);
    const host = parsed.hostname.toLowerCase();
    if (
      parsed.protocol === "https:" &&
      (host.endsWith(".vercel.app") ||
        host.endsWith(".pages.dev") ||
        host.endsWith(".netlify.app") ||
        host.endsWith(".web.app") ||
        host.endsWith(".x-markets.co.ke"))
    ) {
      return true;
    }
    if (
      (parsed.protocol === "http:" || parsed.protocol === "https:") &&
      (host === "localhost" || host === "127.0.0.1")
    ) {
      return true;
    }
  } catch {
    return false;
  }
  return false;
}

function escapeHtml(value) {
  return String(value == null ? "" : value)
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

function renderStatusPage(config) {
  const stkReady = config.missingOrInvalid.length === 0;
  const envLabel = escapeHtml(config.environment);
  const shortCode = escapeHtml(config.shortCode);
  const partyB = escapeHtml(config.partyB);
  const txType = escapeHtml(config.transactionType);
  const feeLabel = escapeHtml(FEE_SENT_LABEL);
  const stkBadgeClass = stkReady ? "ok" : "warn";
  const stkBadgeText = stkReady ? "Ready" : "Env vars required";
  const b2cBadgeClass = config.b2cConfigured ? "ok" : "muted";
  const b2cBadgeText = config.b2cConfigured ? "Ready" : "Not configured";

  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>XMARKETS / Atherax Pay Backend</title>
  <style>
    :root { color-scheme: light; }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
      background: radial-gradient(circle at top right, rgba(29,78,216,0.07), transparent 45%), #f6f7f9;
      color: #0f172a;
      padding: 28px 18px 48px;
      line-height: 1.5;
    }
    .wrap { max-width: 760px; margin: 0 auto; display: grid; gap: 18px; }
    .card {
      background: #ffffff;
      border: 1px solid #dce3ec;
      border-radius: 18px;
      padding: 20px 22px;
      box-shadow: 0 1px 2px rgba(15,23,42,0.04);
    }
    h1 { margin: 0 0 6px; font-size: 1.45rem; letter-spacing: -0.02em; color: #0f172a; }
    h2 { margin: 0 0 12px; font-size: 1.02rem; color: #1d4ed8; }
    p { margin: 0; color: #475569; font-size: 0.94rem; }
    .pill {
      display: inline-block;
      padding: 3px 10px;
      border-radius: 999px;
      font-size: 0.78rem;
      font-weight: 700;
      vertical-align: middle;
    }
    .ok { background: #ccfbf1; color: #115e59; border: 1px solid rgba(15,118,110,0.28); }
    .warn { background: #fef3c7; color: #92400e; border: 1px solid #fcd34d; }
    .muted { background: #eef2f6; color: #475569; border: 1px solid #dce3ec; }
    .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(210px, 1fr)); gap: 12px; }
    .kv { background: #f6f7f9; border: 1px solid #dce3ec; border-radius: 12px; padding: 12px; }
    .k { font-size: 0.76rem; color: #64748b; text-transform: uppercase; letter-spacing: 0.04em; }
    .v { font-size: 0.98rem; font-weight: 600; margin-top: 3px; word-break: break-word; color: #0f172a; }
    ul { list-style: none; padding: 0; margin: 0; display: grid; gap: 8px; }
    li {
      background: #f6f7f9;
      border: 1px solid #dce3ec;
      border-radius: 10px;
      padding: 9px 12px;
      font-size: 0.88rem;
      display: flex;
      flex-wrap: wrap;
      gap: 8px;
      align-items: center;
    }
    code {
      font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
      font-size: 0.84rem;
      color: #a7f3d0;
    }
    .method {
      font-size: 0.72rem;
      font-weight: 700;
      padding: 2px 7px;
      border-radius: 6px;
      background: rgba(16,185,129,0.2);
      color: #6ee7b7;
    }
    .note { font-size: 0.82rem; color: #7e8b9b; margin-top: 10px; }
  </style>
</head>
<body>
  <main class="wrap">
    <section class="card">
      <h1>XMARKETS / Atherax Pay <span class="pill ok">Online</span></h1>
      <p>Safaricom Daraja HTTPS payment service for <strong>x-markets.co.ke</strong> and the Atherax Pay Android app. All API credentials stay strictly in server environment variables.</p>
    </section>

    <section class="card">
      <h2>Active Configuration (Non-Secret)</h2>
      <div class="grid">
        <div class="kv"><div class="k">Environment</div><div class="v">${envLabel}</div></div>
        <div class="kv"><div class="k">STK Push Readiness</div><div class="v"><span class="pill ${stkBadgeClass}">${stkBadgeText}</span></div></div>
        <div class="kv"><div class="k">B2C Payout Readiness</div><div class="v"><span class="pill ${b2cBadgeClass}">${b2cBadgeText}</span></div></div>
        <div class="kv"><div class="k">Store / Shortcode</div><div class="v">${shortCode}</div></div>
        <div class="kv"><div class="k">Till / PartyB</div><div class="v">${partyB}</div></div>
        <div class="kv"><div class="k">Transaction Type</div><div class="v">${txType}</div></div>
        <div class="kv"><div class="k">Fee Label</div><div class="v">${feeLabel}</div></div>
        <div class="kv"><div class="k">Callback Paths</div><div class="v"><code>/api/payments/callback/:secret</code></div></div>
      </div>
      <p class="note">Tiered fee-on-top: under KES 100 (0.1%), KES 100&ndash;1,000 (1%), KES 1,001&ndash;10,000 (2%), above KES 10,000 (5%).</p>
    </section>

    <section class="card">
      <h2>Active Endpoints</h2>
      <ul>
        <li><span class="method">GET</span><code>/health</code><span>&mdash; Service health &amp; environment status</span></li>
        <li><span class="method">GET</span><code>/healthz</code><span>&mdash; Android readiness probe</span></li>
        <li><span class="method">POST</span><code>/api/payments/stk-push</code><span>&mdash; Trigger STK Push (Firebase auth required)</span></li>
        <li><span class="method">POST</span><code>/api/payments/callback/:secret</code><span>&mdash; Safaricom STK callback webhook</span></li>
        <li><span class="method">GET</span><code>/api/payments/status/:checkoutRequestId</code><span>&mdash; Payment status &amp; optional <code>?query=true</code></span></li>
        <li><span class="method">POST</span><code>/api/transfer</code><span>&mdash; Send &amp; Transfer with split payout routing</span></li>
        <li><span class="method">GET</span><code>/api/transfers</code><span>&mdash; Authenticated user transfer receipts</span></li>
        <li><span class="method">POST</span><code>/api/mpesa/callback/:secret</code><span>&mdash; Transfer &amp; legacy STK callback webhook</span></li>
        <li><span class="method">GET</span><code>/api/status</code><span>&mdash; Public non-secret backend status</span></li>
        <li><span class="method">GET</span><code>/api/vendor/status</code><span>&mdash; Vendor backend readiness check</span></li>
        <li><span class="method">GET</span><code>/api/admin/overview</code><span>&mdash; Admin readiness overview (admin auth required)</span></li>
      </ul>
    </section>
  </main>
</body>
</html>`;
}

const app = express();
app.disable("x-powered-by");

app.use((req, res, next) => {
  res.setHeader("X-Content-Type-Options", "nosniff");
  res.setHeader("Referrer-Policy", "no-referrer");
  if (req.path.startsWith("/api/")) {
    res.setHeader("Cache-Control", "no-store");
  }
  const origin = req.headers.origin;
  if (isOriginAllowed(origin)) {
    res.setHeader("Access-Control-Allow-Origin", origin);
    res.setHeader("Vary", "Origin");
    res.setHeader("Access-Control-Allow-Methods", "GET,POST,OPTIONS");
    res.setHeader(
      "Access-Control-Allow-Headers",
      "Authorization,Content-Type,Accept,ngrok-skip-browser-warning"
    );
  }
  if (req.method === "OPTIONS") {
    return res.status(204).end();
  }
  return next();
});

app.use(express.json({ limit: "32kb" }));

app.get("/", (_req, res) => {
  const config = readDarajaConfig();
  res.setHeader(
    "Content-Security-Policy",
    "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
  );
  res.setHeader("Cache-Control", "no-store");
  res.status(200).type("html").send(renderStatusPage(config));
});

app.get("/health", (req, res) => {
  if (!res.getHeader("Access-Control-Allow-Origin") && !req.headers.authorization) {
    res.setHeader("Access-Control-Allow-Origin", "*");
  }
  const config = readDarajaConfig();
  res.status(200).json({
    status: "ok",
    env: config.environment,
    stkConfigured: config.missingOrInvalid.length === 0,
    b2cConfigured: config.b2cConfigured,
  });
});

app.get("/healthz", (req, res) => {
  if (!res.getHeader("Access-Control-Allow-Origin") && !req.headers.authorization) {
    res.setHeader("Access-Control-Allow-Origin", "*");
  }
  const config = readDarajaConfig();
  res.status(200).json({
    ok: true,
    environment: config.environment,
    stkConfigured: config.missingOrInvalid.length === 0,
    b2cConfigured: config.b2cConfigured,
  });
});

app.use(createVendorRouter(requireFirebaseAuth));
app.use(createPaymentsRouter(db, requireFirebaseAuth));
app.use(createTransferRouter(db, requireFirebaseAuth));
app.use(createCallbackRouter(db));

app.use((err, _req, res, _next) => {
  if (err && err.type === "entity.parse.failed") {
    return res.status(400).json({ error: "Invalid JSON request body." });
  }
  console.error("Unhandled server error:", err && err.message ? err.message : "unknown");
  return res.status(500).json({ error: "Internal server error." });
});

app.use((req, res) => {
  res.status(404).json({
    error: `API endpoint not found (${req.method} ${req.path}).`,
    method: req.method,
    path: req.path,
  });
});

if (require.main === module) {
  const parsedPort = Number.parseInt(process.env.PORT || "8080", 10);
  const listenPort =
    Number.isFinite(parsedPort) && parsedPort > 0 && parsedPort <= 65535 ? parsedPort : 8080;
  const config = readDarajaConfig();
  if (config.missingOrInvalid.length > 0) {
    console.warn("Starting with incomplete Daraja config:", config.missingOrInvalid.join(", "));
  }
  const lockedHost = "subtropical-chimingly-edwin.ngrok-free.dev";
  if (config.callbackBaseUrl && !config.callbackBaseUrl.includes(lockedHost)) {
    console.warn(
      `WARNING: MPESA_CALLBACK_URL (${config.callbackBaseUrl}) does not match locked endpoint https://${lockedHost}.`
    );
  }
  if (firebaseProjectId !== "gen-lang-client-0216177962") {
    console.warn(
      `WARNING: FIREBASE_PROJECT_ID (${firebaseProjectId}) does not match app project gen-lang-client-0216177962.`
    );
  }
  if (!process.env.GOOGLE_APPLICATION_CREDENTIALS && !process.env.K_SERVICE) {
    console.warn(
      "WARNING: GOOGLE_APPLICATION_CREDENTIALS is not set. Firebase token verification (HTTP 401) will fail unless Application Default Credentials are configured."
    );
  }
  app.listen(listenPort, () => {
    console.log(
      `XMARKETS M-Pesa backend listening on port ${listenPort} (env=${config.environment}, project=${firebaseProjectId}, callback=${config.paymentsCallbackBaseUrl}, b2c=${config.b2cConfigured})`
    );
  });
}

module.exports = { app, escapeHtml, parseAllowedOrigin, renderStatusPage };
