"use strict";

const DARAJA_BASE_URLS = Object.freeze({
  sandbox: "https://sandbox.safaricom.co.ke",
  production: "https://api.safaricom.co.ke",
});

const ALLOWED_TRANSACTION_TYPES = new Set([
  "CustomerPayBillOnline",
  "CustomerBuyGoodsOnline",
]);

const ALLOWED_B2C_COMMANDS = new Set([
  "BusinessPayment",
  "SalaryPayment",
  "PromotionPayment",
]);

const MSISDN_REGEX = /^254[17]\d{8}$/;
const CHECKOUT_ID_REGEX = /^[a-zA-Z0-9_-]{6,120}$/;
const CONVERSATION_ID_REGEX = /^[a-zA-Z0-9_.-]{6,160}$/;
const TRANSACTION_ID_REGEX = /^[A-Z0-9]{6,20}$/;
const SHORTCODE_REGEX = /^\d{4,12}$/;
const CLOUD_RUN_HOST_REGEX = /^[a-z0-9][a-z0-9-]{0,120}\.run\.app$/;
const MIN_CALLBACK_SECRET_LENGTH = 24;
const MIN_AMOUNT_KES = 1;
const MAX_AMOUNT_KES = 250_000;
const MAX_TRANSFER_SEND_KES = 238_095;
const DEFAULT_SHORTCODE = "6080569";
const DEFAULT_PARTY_B = "7423034";
const DEFAULT_SETTLEMENT_PHONE = "254706555747";
const DEFAULT_PUBLIC_BASE_URL = "https://subtropical-chimingly-edwin.ngrok-free.dev";
const FEE_RECIPIENT_LABEL = "XMARKETS";
const FEE_SENT_LABEL = `Fee sent to ${FEE_RECIPIENT_LABEL}`;

const FEE_TIERS = Object.freeze([
  Object.freeze({ maxSendKes: 99, rate: 0.001, percent: 0.1, label: "0.1%" }),
  Object.freeze({ maxSendKes: 1_000, rate: 0.01, percent: 1, label: "1%" }),
  Object.freeze({ maxSendKes: 10_000, rate: 0.02, percent: 2, label: "2%" }),
  Object.freeze({ maxSendKes: MAX_TRANSFER_SEND_KES, rate: 0.05, percent: 5, label: "5%" }),
]);

const PAYMENTS_COLLECTION = "mpesa_payments";
const TRANSFERS_COLLECTION = "mpesa_transfers";
const B2C_LEGS_COLLECTION = "mpesa_b2c_legs";
const SETTLEMENT_LEGS_COLLECTION = "mpesa_settlement_legs";
const STATUS_QUERIES_COLLECTION = "mpesa_status_queries";
const ADMIN_EMAIL = "evansonmarechu@gmail.com";

function envFirst(...names) {
  for (const name of names) {
    const val = process.env[name];
    if (typeof val === "string" && val.trim().length > 0) {
      return val.trim();
    }
  }
  return "";
}

function parseStrictHttpsUrl(raw) {
  if (!raw) return null;
  try {
    const parsed = new URL(raw);
    if (
      parsed.protocol !== "https:" ||
      parsed.username ||
      parsed.password ||
      parsed.search ||
      parsed.hash
    ) {
      return null;
    }
    return parsed.toString().replace(/\/+$/, "");
  } catch {
    return null;
  }
}

function normalizeKenyanPhone(raw) {
  if (typeof raw !== "string" && typeof raw !== "number") return null;
  const cleaned = String(raw).trim().replace(/[\s\-()]/g, "");
  const digits = cleaned.startsWith("+") ? cleaned.slice(1) : cleaned;
  if (!/^\d+$/.test(digits)) return null;
  let normalized = "";
  if (digits.length === 12 && digits.startsWith("254")) {
    normalized = digits;
  } else if (digits.length === 10 && digits.startsWith("0")) {
    normalized = `254${digits.slice(1)}`;
  } else if (digits.length === 9 && (digits.startsWith("7") || digits.startsWith("1"))) {
    normalized = `254${digits}`;
  }
  return MSISDN_REGEX.test(normalized) ? normalized : null;
}

/**
 * Derives an HTTPS base URL on Google Cloud Run only when K_SERVICE is set and
 * forwarded headers strictly match a *.run.app HTTPS host (prevents Host spoofing).
 */
function resolveCloudRunBaseUrl(req) {
  if (!process.env.K_SERVICE || !req || !req.headers) return null;
  const proto = String(req.headers["x-forwarded-proto"] || "")
    .split(",")[0]
    .trim()
    .toLowerCase();
  if (proto !== "https") return null;
  const host = String(req.headers["x-forwarded-host"] || req.headers.host || "")
    .split(",")[0]
    .trim()
    .toLowerCase();
  if (!CLOUD_RUN_HOST_REGEX.test(host)) return null;
  return `https://${host}`;
}

function getDarajaEndpoints(baseUrl) {
  const root = typeof baseUrl === "string" ? baseUrl.replace(/\/+$/, "") : "";
  if (!root) return null;
  return Object.freeze({
    oauth: `${root}/oauth/v1/generate?grant_type=client_credentials`,
    stkPush: `${root}/mpesa/stkpush/v1/processrequest`,
    stkPushQuery: `${root}/mpesa/stkpushquery/v1/query`,
    b2cPayout: `${root}/mpesa/b2c/v1/paymentrequest`,
    transactionStatus: `${root}/mpesa/transactionstatus/v1/query`,
  });
}

/**
 * Reads all Safaricom Daraja credentials and routing settings strictly from server environment
 * variables (`process.env`). Defaults to production Buy Goods (`CustomerBuyGoodsOnline`).
 */
function readDarajaConfig() {
  const envRaw = envFirst("MPESA_ENV", "DARAJA_ENV").toLowerCase();
  const resolvedEnvKey = envRaw || "production";
  const environment = Object.prototype.hasOwnProperty.call(DARAJA_BASE_URLS, resolvedEnvKey)
    ? resolvedEnvKey
    : "";
  const consumerKey = envFirst("MPESA_CONSUMER_KEY", "DARAJA_CONSUMER_KEY");
  const consumerSecret = envFirst("MPESA_CONSUMER_SECRET", "DARAJA_CONSUMER_SECRET");
  const explicitShortCode = envFirst("MPESA_SHORTCODE", "DARAJA_SHORTCODE");
  const explicitPartyB = envFirst("MPESA_PARTY_B", "DARAJA_PARTY_B");
  const shortCode = explicitShortCode || DEFAULT_SHORTCODE;
  const partyB = explicitPartyB || (explicitShortCode ? explicitShortCode : DEFAULT_PARTY_B);
  const transactionType =
    envFirst("MPESA_TRANSACTION_TYPE", "DARAJA_TRANSACTION_TYPE") || "CustomerBuyGoodsOnline";
  const passkey = envFirst("MPESA_PASSKEY", "DARAJA_PASSKEY");

  const callbackSecret = envFirst("CALLBACK_SECRET", "MPESA_CALLBACK_TOKEN");
  // Server-locked default settlement & fee number (never accepted from client requests).
  const feeRecipientPhone = envFirst("FEE_RECIPIENT_PHONE") || DEFAULT_SETTLEMENT_PHONE;

  const callbackUrlRaw = envFirst("MPESA_CALLBACK_URL");
  const publicBaseRaw = envFirst("PUBLIC_BASE_URL") || DEFAULT_PUBLIC_BASE_URL;
  const explicitCallbackUrl = parseStrictHttpsUrl(callbackUrlRaw);
  const publicBaseUrl = parseStrictHttpsUrl(publicBaseRaw);
  const callbackBaseUrl = explicitCallbackUrl
    ? explicitCallbackUrl.endsWith("/api/payments/callback")
      ? `${explicitCallbackUrl.slice(0, -"/api/payments/callback".length)}/api/mpesa/callback`
      : explicitCallbackUrl
    : publicBaseUrl
    ? `${publicBaseUrl}/api/mpesa/callback`
    : null;
  const paymentsCallbackBaseUrl = explicitCallbackUrl
    ? explicitCallbackUrl.endsWith("/api/mpesa/callback")
      ? `${explicitCallbackUrl.slice(0, -"/api/mpesa/callback".length)}/api/payments/callback`
      : explicitCallbackUrl
    : publicBaseUrl
    ? `${publicBaseUrl}/api/payments/callback`
    : null;

  const b2cShortCode = envFirst("MPESA_B2C_SHORTCODE") || shortCode;
  const b2cInitiatorName = envFirst("MPESA_B2C_INITIATOR_NAME");
  const b2cSecurityCredential = envFirst("MPESA_B2C_SECURITY_CREDENTIAL");
  const b2cCommandId = envFirst("MPESA_B2C_COMMAND_ID") || "BusinessPayment";
  const b2cResultOverride = parseStrictHttpsUrl(envFirst("MPESA_B2C_RESULT_URL"));
  const b2cTimeoutOverride = parseStrictHttpsUrl(envFirst("MPESA_B2C_TIMEOUT_URL"));
  const txStatusResultOverride = parseStrictHttpsUrl(envFirst("MPESA_TX_STATUS_RESULT_URL"));
  const txStatusTimeoutOverride = parseStrictHttpsUrl(envFirst("MPESA_TX_STATUS_TIMEOUT_URL"));

  const missingOrInvalid = [];
  if (!environment) missingOrInvalid.push("MPESA_ENV (must be sandbox or production)");
  if (!consumerKey) missingOrInvalid.push("MPESA_CONSUMER_KEY");
  if (!consumerSecret) missingOrInvalid.push("MPESA_CONSUMER_SECRET");
  if (!SHORTCODE_REGEX.test(shortCode)) missingOrInvalid.push("MPESA_SHORTCODE");
  if (!SHORTCODE_REGEX.test(partyB)) missingOrInvalid.push("MPESA_PARTY_B");
  if (!ALLOWED_TRANSACTION_TYPES.has(transactionType)) {
    missingOrInvalid.push("MPESA_TRANSACTION_TYPE");
  }
  if (!passkey) missingOrInvalid.push("MPESA_PASSKEY");
  if (!MSISDN_REGEX.test(feeRecipientPhone)) {
    missingOrInvalid.push("FEE_RECIPIENT_PHONE (must match 2547XXXXXXXX or 2541XXXXXXXX)");
  }
  if (callbackSecret.length < MIN_CALLBACK_SECRET_LENGTH) {
    missingOrInvalid.push("CALLBACK_SECRET (minimum 24 characters)");
  }
  if (!callbackBaseUrl) {
    missingOrInvalid.push("MPESA_CALLBACK_URL (must be https:// without query/fragment)");
  }

  const b2cConfigured = Boolean(
    SHORTCODE_REGEX.test(b2cShortCode) &&
      b2cInitiatorName &&
      b2cSecurityCredential &&
      ALLOWED_B2C_COMMANDS.has(b2cCommandId) &&
      callbackBaseUrl &&
      callbackSecret.length >= MIN_CALLBACK_SECRET_LENGTH
  );

  const encodedSecret = callbackSecret ? encodeURIComponent(callbackSecret) : "";
  const baseUrl = environment ? DARAJA_BASE_URLS[environment] : "";
  const endpoints = getDarajaEndpoints(baseUrl);

  const readinessChecks = Object.freeze({
    consumerKey: Boolean(consumerKey),
    consumerSecret: Boolean(consumerSecret),
    passkey: Boolean(passkey),
    shortCode: SHORTCODE_REGEX.test(shortCode),
    partyB: SHORTCODE_REGEX.test(partyB),
    transactionType: ALLOWED_TRANSACTION_TYPES.has(transactionType),
    callbackUrl: Boolean(callbackBaseUrl),
    callbackSecret: callbackSecret.length >= MIN_CALLBACK_SECRET_LENGTH,
    b2cInitiator: Boolean(b2cInitiatorName),
    b2cSecurityCredential: Boolean(b2cSecurityCredential),
    feeRecipientPhone: MSISDN_REGEX.test(feeRecipientPhone),
  });

  return {
    environment: environment || "invalid",
    baseUrl,
    endpoints,
    consumerKey,
    consumerSecret,
    shortCode,
    partyB,
    transactionType,
    passkey,
    callbackSecret,
    callbackBaseUrl: callbackBaseUrl || "",
    paymentsCallbackBaseUrl: paymentsCallbackBaseUrl || "",
    stkCallbackUrl: callbackBaseUrl && encodedSecret ? `${callbackBaseUrl}/${encodedSecret}` : "",
    feeRecipientPhone,
    b2cShortCode,
    b2cInitiatorName,
    b2cSecurityCredential,
    b2cCommandId: ALLOWED_B2C_COMMANDS.has(b2cCommandId) ? b2cCommandId : "BusinessPayment",
    b2cResultUrl:
      b2cResultOverride ||
      (callbackBaseUrl && encodedSecret ? `${callbackBaseUrl}/b2c-result/${encodedSecret}` : ""),
    b2cTimeoutUrl:
      b2cTimeoutOverride ||
      (callbackBaseUrl && encodedSecret ? `${callbackBaseUrl}/b2c-timeout/${encodedSecret}` : ""),
    txStatusResultUrl:
      txStatusResultOverride ||
      (callbackBaseUrl && encodedSecret
        ? `${callbackBaseUrl}/tx-status-result/${encodedSecret}`
        : ""),
    txStatusTimeoutUrl:
      txStatusTimeoutOverride ||
      (callbackBaseUrl && encodedSecret
        ? `${callbackBaseUrl}/tx-status-timeout/${encodedSecret}`
        : ""),
    b2cConfigured,
    readinessChecks,
    missingOrInvalid,
  };
}

function getFeeTier(sendKes) {
  for (const tier of FEE_TIERS) {
    if (sendKes <= tier.maxSendKes) return tier;
  }
  return FEE_TIERS[FEE_TIERS.length - 1];
}

function formatFeePercent(percent) {
  if (typeof percent !== "number" || !Number.isFinite(percent) || percent <= 0) {
    return "";
  }
  if (Number.isInteger(percent)) {
    return `${percent}%`;
  }
  return `${Number(percent.toFixed(2))}%`;
}

/**
 * Additive tiered fee split: recipient receives the full whole-KES `sendKes`,
 * and M-Pesa STK Push collects `grossKes = sendKes + feeKes`.
 * - Under KES 100: 0.1% (rounds to KES 0 on M-Pesa's whole-shilling rail)
 * - KES 100–1,000: 1%
 * - KES 1,001–10,000: 2%
 * - Above KES 10,000 (up to 238,095): 5%
 */
function computeTransferSplit(sendKes) {
  const tier = getFeeTier(sendKes);
  const exactFee = sendKes * tier.rate;
  const feeKes = Math.max(0, Math.round(exactFee));
  const grossKes = sendKes + feeKes;
  return {
    sendKes,
    netKes: sendKes,
    feeRate: tier.rate,
    feePercent: tier.percent,
    feePercentLabel: tier.label,
    feeKes,
    grossKes,
  };
}

function maskFeePhone(text, feeRecipientPhone) {
  let out = String(text || "");
  const normalized =
    typeof feeRecipientPhone === "string" && feeRecipientPhone.trim()
      ? feeRecipientPhone.trim()
      : envFirst("FEE_RECIPIENT_PHONE") || DEFAULT_SETTLEMENT_PHONE;
  const variants = [`+${normalized}`, normalized];
  if (normalized.startsWith("254") && normalized.length === 12) {
    variants.push(`0${normalized.slice(3)}`);
  }
  variants.sort((a, b) => b.length - a.length);
  for (const variant of variants) {
    if (variant.length >= 9) {
      out = out.split(variant).join(FEE_RECIPIENT_LABEL);
    }
  }
  return out;
}

function redactSecrets(text, config) {
  let out = maskFeePhone(text, config && config.feeRecipientPhone);
  const sensitive = [
    config && config.callbackSecret,
    config && config.callbackSecret ? encodeURIComponent(config.callbackSecret) : "",
    config && config.consumerKey,
    config && config.consumerSecret,
    config && config.passkey,
    config && config.b2cSecurityCredential,
  ].filter((item) => typeof item === "string" && item.length >= 6);
  for (const secret of sensitive) {
    out = out.split(secret).join("[redacted]");
  }
  return out;
}

function sanitizeNote(raw) {
  return String(raw || "")
    .replace(/[^\x20-\x7E]/g, "")
    .replace(/[<>&"'`]/g, "")
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, 64);
}

/**
 * Formats Safaricom Daraja STK Push text fields within Safaricom's hard API limits:
 * - AccountReference: max 12 characters (alphanumeric & spaces — displayed on M-Pesa phone prompt)
 * - TransactionDesc: max 13 characters (printable ASCII)
 * Full user note (up to 64 chars) is preserved separately for Firestore receipts.
 */
function formatStkFields(rawNote, fallbackRef = "XMARKETSPAY", fallbackDesc = "XMARKETS Pay") {
  const note = sanitizeNote(rawNote);
  const cleanRefSource = note.replace(/[^a-zA-Z0-9 ]/g, "").replace(/\s+/g, " ").trim();
  const cleanFallbackRef = String(fallbackRef || "XMARKETSPAY")
    .replace(/[^a-zA-Z0-9 ]/g, "")
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, 12) || "XMARKETS";
  const cleanFallbackDesc = String(fallbackDesc || "XMARKETS Pay")
    .replace(/[^\x20-\x7E]/g, "")
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, 13) || "XMARKETS Pay";
  const accountReference = (cleanRefSource || cleanFallbackRef).slice(0, 12).trim() || cleanFallbackRef;
  const transactionDesc = (note || cleanFallbackDesc).slice(0, 13).trim() || cleanFallbackDesc;
  return { note, accountReference, transactionDesc };
}

module.exports = {
  ADMIN_EMAIL,
  ALLOWED_TRANSACTION_TYPES,
  B2C_LEGS_COLLECTION,
  CHECKOUT_ID_REGEX,
  CONVERSATION_ID_REGEX,
  DARAJA_BASE_URLS,
  DEFAULT_PARTY_B,
  DEFAULT_PUBLIC_BASE_URL,
  DEFAULT_SETTLEMENT_PHONE,
  DEFAULT_SHORTCODE,
  FEE_RECIPIENT_LABEL,
  FEE_SENT_LABEL,
  FEE_TIERS,
  MAX_AMOUNT_KES,
  MAX_TRANSFER_SEND_KES,
  MIN_AMOUNT_KES,
  MIN_CALLBACK_SECRET_LENGTH,
  MSISDN_REGEX,
  PAYMENTS_COLLECTION,
  SETTLEMENT_LEGS_COLLECTION,
  SHORTCODE_REGEX,
  STATUS_QUERIES_COLLECTION,
  TRANSACTION_ID_REGEX,
  TRANSFERS_COLLECTION,
  computeTransferSplit,
  formatFeePercent,
  formatStkFields,
  getDarajaEndpoints,
  getFeeTier,
  maskFeePhone,
  normalizeKenyanPhone,
  parseStrictHttpsUrl,
  readDarajaConfig,
  redactSecrets,
  resolveCloudRunBaseUrl,
  sanitizeNote,
};
