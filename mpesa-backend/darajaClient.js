"use strict";

const {
  CHECKOUT_ID_REGEX,
  CONVERSATION_ID_REGEX,
  redactSecrets,
} = require("./config");

const INTEGER_STRING_REGEX = /^-?\d+$/;

let cachedOAuthToken = { cacheKey: "", token: "", expiresAtMs: 0 };

function clearOAuthTokenCache() {
  cachedOAuthToken = { cacheKey: "", token: "", expiresAtMs: 0 };
}

/** Formats current time in East Africa Time (UTC+3) as YYYYMMDDHHmmss for Daraja. */
function formatNairobiTimestamp() {
  const eatDate = new Date(Date.now() + 3 * 60 * 60 * 1000);
  const pad = (value) => String(value).padStart(2, "0");
  return (
    String(eatDate.getUTCFullYear()) +
    pad(eatDate.getUTCMonth() + 1) +
    pad(eatDate.getUTCDate()) +
    pad(eatDate.getUTCHours()) +
    pad(eatDate.getUTCMinutes()) +
    pad(eatDate.getUTCSeconds())
  );
}

function buildStkPassword(shortCode, passkey, timestamp) {
  return Buffer.from(`${shortCode}${passkey}${timestamp}`, "utf8").toString("base64");
}

function requireEndpoints(config) {
  if (!config || !config.endpoints) {
    throw new Error("Daraja environment endpoints are not configured.");
  }
  return config.endpoints;
}

async function getDarajaAccessTokenWithExpiry(config, { forceRefresh = false } = {}) {
  const endpoints = requireEndpoints(config);
  const now = Date.now();
  const cacheKey = `${config.environment}:${config.consumerKey}`;
  if (
    !forceRefresh &&
    cachedOAuthToken.token &&
    cachedOAuthToken.cacheKey === cacheKey &&
    cachedOAuthToken.expiresAtMs > now
  ) {
    const remainingSec = Math.max(1, Math.floor((cachedOAuthToken.expiresAtMs - now) / 1000));
    return { token: cachedOAuthToken.token, expiresInSec: remainingSec };
  }

  const basic = Buffer.from(`${config.consumerKey}:${config.consumerSecret}`, "utf8").toString(
    "base64"
  );
  const response = await fetch(endpoints.oauth, {
    method: "GET",
    headers: { Authorization: `Basic ${basic}`, Accept: "application/json" },
    redirect: "error",
    signal: AbortSignal.timeout(15_000),
  });

  if (!response.ok) {
    throw new Error(`Daraja OAuth request failed with HTTP ${response.status}.`);
  }
  const body = await response.json();
  const token = typeof body.access_token === "string" ? body.access_token.trim() : "";
  const parsedExpires = Number.parseInt(String(body.expires_in || "3599"), 10);
  const expiresInSec = Number.isFinite(parsedExpires) && parsedExpires > 0 ? parsedExpires : 3599;
  if (!token) {
    throw new Error("Daraja OAuth response did not contain an access token.");
  }

  const ttlMs = Math.max(60, expiresInSec - 120) * 1000;
  cachedOAuthToken = { cacheKey, token, expiresAtMs: now + ttlMs };
  return { token, expiresInSec };
}

async function getDarajaAccessToken(config) {
  const result = await getDarajaAccessTokenWithExpiry(config);
  return result.token;
}

async function initiateStkPush(
  config,
  { phoneNumber, amountKes, accountReference, description, callbackUrl }
) {
  const endpoints = requireEndpoints(config);
  const accessToken = await getDarajaAccessToken(config);
  const timestamp = formatNairobiTimestamp();
  const password = buildStkPassword(config.shortCode, config.passkey, timestamp);

  const safeAccountRef = String(accountReference || "XMARKETSPAY")
    .replace(/[^a-zA-Z0-9 ]/g, "")
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, 12) || "XMARKETS";
  const safeDesc = String(description || "XMARKETS Pay")
    .replace(/[^\x20-\x7E]/g, "")
    .replace(/[<>&"'`]/g, "")
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, 13) || "XMARKETS Pay";
  const resolvedCallbackUrl = callbackUrl || config.stkCallbackUrl;

  const payload = {
    BusinessShortCode: config.shortCode,
    Password: password,
    Timestamp: timestamp,
    TransactionType: config.transactionType,
    Amount: amountKes,
    PartyA: phoneNumber,
    PartyB: config.partyB,
    PhoneNumber: phoneNumber,
    CallBackURL: resolvedCallbackUrl,
    AccountReference: safeAccountRef,
    TransactionDesc: safeDesc,
  };

  const response = await fetch(endpoints.stkPush, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      "Content-Type": "application/json",
      Accept: "application/json",
    },
    body: JSON.stringify(payload),
    redirect: "error",
    signal: AbortSignal.timeout(20_000),
  });

  const body = await response.json().catch(() => ({}));
  if (!response.ok || String(body.ResponseCode || "") !== "0") {
    const rawMsg =
      typeof body.errorMessage === "string"
        ? body.errorMessage
        : typeof body.ResponseDescription === "string"
        ? body.ResponseDescription
        : `Safaricom rejected STK Push (HTTP ${response.status}).`;
    const safeError = redactSecrets(rawMsg, config).slice(0, 240);
    console.error(
      "STK Push rejected:",
      JSON.stringify({
        env: config.environment,
        httpStatus: response.status,
        errorCode: body.errorCode || "",
        responseCode: body.ResponseCode || "",
        shortCode: config.shortCode,
        partyB: config.partyB,
        amountKes,
        accountReference: safeAccountRef,
        transactionDesc: safeDesc,
        callbackUrl: redactSecrets(resolvedCallbackUrl, config),
        error: safeError,
      })
    );
    return { ok: false, error: safeError };
  }

  const checkoutRequestId =
    typeof body.CheckoutRequestID === "string" ? body.CheckoutRequestID.trim() : "";
  if (!CHECKOUT_ID_REGEX.test(checkoutRequestId)) {
    return { ok: false, error: "Safaricom did not return a valid CheckoutRequestID." };
  }

  return {
    ok: true,
    checkoutRequestId,
    merchantRequestId:
      typeof body.MerchantRequestID === "string" ? body.MerchantRequestID.trim().slice(0, 120) : "",
    customerMessage:
      typeof body.CustomerMessage === "string" && body.CustomerMessage.trim()
        ? body.CustomerMessage.trim().slice(0, 240)
        : "Check your phone and enter your M-Pesa PIN to complete payment.",
  };
}

async function queryStkPushStatus(config, { checkoutRequestId }) {
  const endpoints = requireEndpoints(config);
  const accessToken = await getDarajaAccessToken(config);
  const timestamp = formatNairobiTimestamp();
  const password = buildStkPassword(config.shortCode, config.passkey, timestamp);

  const payload = {
    BusinessShortCode: config.shortCode,
    Password: password,
    Timestamp: timestamp,
    CheckoutRequestID: checkoutRequestId,
  };

  const response = await fetch(endpoints.stkPushQuery, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      "Content-Type": "application/json",
      Accept: "application/json",
    },
    body: JSON.stringify(payload),
    redirect: "error",
    signal: AbortSignal.timeout(20_000),
  });

  const body = await response.json().catch(() => ({}));
  if (!response.ok || String(body.ResponseCode || "") !== "0") {
    const errorCode = typeof body.errorCode === "string" ? body.errorCode.trim() : "";
    const rawMsg =
      typeof body.errorMessage === "string"
        ? body.errorMessage
        : typeof body.ResponseDescription === "string"
        ? body.ResponseDescription
        : `STK Push query returned HTTP ${response.status}.`;
    return {
      ok: false,
      pending: errorCode === "500.001.1001",
      resultCode: null,
      resultDesc: "",
      responseDescription: redactSecrets(rawMsg, config).slice(0, 240),
    };
  }

  const rawCode =
    body.ResultCode !== undefined && body.ResultCode !== null
      ? String(body.ResultCode).trim()
      : "";
  const resultCode = INTEGER_STRING_REGEX.test(rawCode) ? Number.parseInt(rawCode, 10) : null;
  const resultDesc =
    typeof body.ResultDesc === "string" ? redactSecrets(body.ResultDesc.trim(), config).slice(0, 240) : "";
  const responseDescription =
    typeof body.ResponseDescription === "string"
      ? redactSecrets(body.ResponseDescription.trim(), config).slice(0, 240)
      : "";

  return {
    ok: true,
    pending: !Number.isInteger(resultCode),
    resultCode: Number.isInteger(resultCode) ? resultCode : null,
    resultDesc,
    responseDescription,
  };
}

async function initiateB2cPayout(config, { phoneNumber, amountKes, remarks, occasion }) {
  const endpoints = requireEndpoints(config);
  const accessToken = await getDarajaAccessToken(config);
  const payload = {
    InitiatorName: config.b2cInitiatorName,
    SecurityCredential: config.b2cSecurityCredential,
    CommandID: config.b2cCommandId,
    Amount: amountKes,
    PartyA: config.b2cShortCode,
    PartyB: phoneNumber,
    Remarks: String(remarks || "Atherax Pay Payout").slice(0, 100),
    QueueTimeOutURL: config.b2cTimeoutUrl,
    ResultURL: config.b2cResultUrl,
    Occasion: String(occasion || "XMARKETS").slice(0, 100),
  };

  const response = await fetch(endpoints.b2cPayout, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      "Content-Type": "application/json",
      Accept: "application/json",
    },
    body: JSON.stringify(payload),
    redirect: "error",
    signal: AbortSignal.timeout(20_000),
  });

  const body = await response.json().catch(() => ({}));
  if (!response.ok || String(body.ResponseCode || "") !== "0") {
    const rawMsg =
      typeof body.errorMessage === "string"
        ? body.errorMessage
        : typeof body.ResponseDescription === "string"
        ? body.ResponseDescription
        : `Safaricom rejected B2C payout (HTTP ${response.status}).`;
    return { ok: false, error: redactSecrets(rawMsg, config).slice(0, 240) };
  }

  const conversationId =
    typeof body.ConversationID === "string" ? body.ConversationID.trim() : "";
  if (!CONVERSATION_ID_REGEX.test(conversationId)) {
    return { ok: false, error: "Safaricom did not return a valid B2C ConversationID." };
  }

  return {
    ok: true,
    conversationId,
    originatorConversationId:
      typeof body.OriginatorConversationID === "string"
        ? body.OriginatorConversationID.trim().slice(0, 160)
        : "",
  };
}

async function queryTransactionStatus(config, { transactionId, originalConversationId, remarks }) {
  const endpoints = requireEndpoints(config);
  const accessToken = await getDarajaAccessToken(config);
  const payload = {
    Initiator: config.b2cInitiatorName,
    SecurityCredential: config.b2cSecurityCredential,
    CommandID: "TransactionStatusQuery",
    TransactionID: transactionId,
    PartyA: config.b2cShortCode,
    IdentifierType: "4",
    ResultURL: config.txStatusResultUrl,
    QueueTimeOutURL: config.txStatusTimeoutUrl,
    Remarks: String(remarks || "Atherax Pay status check").slice(0, 100),
    Occasion: "STATUS",
  };
  if (
    typeof originalConversationId === "string" &&
    CONVERSATION_ID_REGEX.test(originalConversationId.trim())
  ) {
    payload.OriginalConversationID = originalConversationId.trim();
  }

  const response = await fetch(endpoints.transactionStatus, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      "Content-Type": "application/json",
      Accept: "application/json",
    },
    body: JSON.stringify(payload),
    redirect: "error",
    signal: AbortSignal.timeout(20_000),
  });

  const body = await response.json().catch(() => ({}));
  if (!response.ok || String(body.ResponseCode || "") !== "0") {
    const rawMsg =
      typeof body.errorMessage === "string"
        ? body.errorMessage
        : typeof body.ResponseDescription === "string"
        ? body.ResponseDescription
        : `Safaricom rejected transaction status query (HTTP ${response.status}).`;
    return { ok: false, error: redactSecrets(rawMsg, config).slice(0, 240) };
  }

  const conversationId =
    typeof body.ConversationID === "string" ? body.ConversationID.trim() : "";
  if (!CONVERSATION_ID_REGEX.test(conversationId)) {
    return { ok: false, error: "Safaricom did not return a valid status ConversationID." };
  }

  return {
    ok: true,
    conversationId,
    originatorConversationId:
      typeof body.OriginatorConversationID === "string"
        ? body.OriginatorConversationID.trim().slice(0, 160)
        : "",
    responseDescription:
      typeof body.ResponseDescription === "string"
        ? redactSecrets(body.ResponseDescription.trim(), config).slice(0, 240)
        : "Transaction status query accepted.",
  };
}

module.exports = {
  clearOAuthTokenCache,
  formatNairobiTimestamp,
  getDarajaAccessTokenWithExpiry,
  initiateB2cPayout,
  initiateStkPush,
  queryStkPushStatus,
  queryTransactionStatus,
};
