"use strict";

const express = require("express");
const { FieldValue } = require("firebase-admin/firestore");
const {
  ALLOWED_TRANSACTION_TYPES,
  CHECKOUT_ID_REGEX,
  FEE_RECIPIENT_LABEL,
  FEE_SENT_LABEL,
  MAX_AMOUNT_KES,
  MAX_TRANSFER_SEND_KES,
  MIN_AMOUNT_KES,
  MIN_CALLBACK_SECRET_LENGTH,
  PAYMENTS_COLLECTION,
  SHORTCODE_REGEX,
  computeTransferSplit,
  formatFeePercent,
  formatStkFields,
  maskFeePhone,
  normalizeKenyanPhone,
  readDarajaConfig,
  redactSecrets,
  resolveCloudRunBaseUrl,
} = require("../config");
const { initiateStkPush, queryStkPushStatus } = require("../darajaClient");
const { checkRateLimit, timingSafeEqualString } = require("../middleware/auth");
const { processStkCallback } = require("./callbackRoutes");

const INTEGER_STRING_REGEX = /^\d+$/;

function toIso(ts) {
  if (ts && typeof ts.toDate === "function") return ts.toDate().toISOString();
  if (typeof ts === "string" && ts) return ts;
  return new Date().toISOString();
}

function normalizePaymentStatus(raw) {
  const upper = typeof raw === "string" ? raw.trim().toUpperCase() : "PENDING";
  if (upper === "COMPLETED") return "completed";
  if (upper === "FAILED") return "failed";
  return "pending";
}

function parseWholeKesAmount(raw) {
  if (typeof raw === "number") {
    if (!Number.isFinite(raw) || !Number.isInteger(raw)) return null;
    return raw;
  }
  if (typeof raw === "string") {
    const trimmed = raw.trim();
    if (!INTEGER_STRING_REGEX.test(trimmed)) return null;
    const parsed = Number.parseInt(trimmed, 10);
    return Number.isSafeInteger(parsed) ? parsed : null;
  }
  return null;
}

function extractCallbackMetadata(stkCallback) {
  const items =
    stkCallback.CallbackMetadata && Array.isArray(stkCallback.CallbackMetadata.Item)
      ? stkCallback.CallbackMetadata.Item
      : [];
  const findItem = (name) => items.find((item) => item && item.Name === name)?.Value;
  const paidAmount = Number(findItem("Amount"));
  const receiptRaw = findItem("MpesaReceiptNumber");
  const mpesaReceiptNumber =
    typeof receiptRaw === "string" ? receiptRaw.trim().slice(0, 40) : "";
  return { paidAmount, mpesaReceiptNumber };
}

function serializePaymentResponse(checkoutRequestId, data) {
  const totalAmountKes = typeof data.amountKes === "number" ? data.amountKes : 0;
  const sendAmountKes =
    typeof data.sendAmountKes === "number" ? data.sendAmountKes : totalAmountKes;
  const feeAmountKes =
    typeof data.feeAmountKes === "number" ? data.feeAmountKes : Math.max(0, totalAmountKes - sendAmountKes);
  const feePercent = typeof data.feePercent === "number" ? data.feePercent : null;
  const feePercentLabel =
    typeof data.feePercentLabel === "string" && data.feePercentLabel.trim()
      ? data.feePercentLabel.trim()
      : feePercent !== null
      ? formatFeePercent(feePercent)
      : "";

  return {
    checkoutRequestId,
    merchantRequestId:
      typeof data.merchantRequestId === "string" ? data.merchantRequestId : "",
    phone: typeof data.phoneNumber === "string" ? data.phoneNumber : "",
    sendAmountKes,
    feeAmountKes,
    feePercent,
    feePercentLabel,
    totalAmountKes,
    feeRecipient: FEE_RECIPIENT_LABEL,
    feeLabel: FEE_SENT_LABEL,
    accountReference: typeof data.accountReference === "string" ? data.accountReference : "",
    transactionDesc: typeof data.transactionDesc === "string" ? data.transactionDesc : "",
    status: normalizePaymentStatus(data.status),
    mpesaReceiptNumber:
      typeof data.mpesaReceiptNumber === "string" ? data.mpesaReceiptNumber : "",
    resultCode: typeof data.resultCode === "number" ? data.resultCode : null,
    resultDesc: maskFeePhone(typeof data.resultDesc === "string" ? data.resultDesc : ""),
    customerMessage: maskFeePhone(
      typeof data.customerMessage === "string" ? data.customerMessage : ""
    ),
    environment: typeof data.environment === "string" ? data.environment : "production",
    updatedAt: toIso(data.updatedAt),
  };
}

function createPaymentsRouter(db, requireFirebaseAuth) {
  const router = express.Router();

  // Trigger STK Push with server-computed additive tiered fee-on-top.
  router.post("/api/payments/stk-push", requireFirebaseAuth, async (req, res) => {
    if (!checkRateLimit(`payments_stk:${req.user.uid}`)) {
      return res.status(429).json({
        error: "Too many payment prompts requested. Please wait a minute and try again.",
      });
    }

    const config = readDarajaConfig();
    const cloudRunBase = resolveCloudRunBaseUrl(req);
    const effectiveCallbackBase =
      config.paymentsCallbackBaseUrl ||
      (cloudRunBase ? `${cloudRunBase}/api/payments/callback` : "");

    const missing = [];
    if (!config.endpoints) missing.push("MPESA_ENV");
    if (!config.consumerKey) missing.push("MPESA_CONSUMER_KEY");
    if (!config.consumerSecret) missing.push("MPESA_CONSUMER_SECRET");
    if (!config.passkey) missing.push("MPESA_PASSKEY");
    if (!SHORTCODE_REGEX.test(config.shortCode)) missing.push("MPESA_SHORTCODE");
    if (!SHORTCODE_REGEX.test(config.partyB)) missing.push("MPESA_PARTY_B");
    if (!ALLOWED_TRANSACTION_TYPES.has(config.transactionType)) {
      missing.push("MPESA_TRANSACTION_TYPE");
    }
    if (config.callbackSecret.length < MIN_CALLBACK_SECRET_LENGTH) {
      missing.push("CALLBACK_SECRET");
    }
    if (!effectiveCallbackBase) missing.push("MPESA_CALLBACK_URL");

    if (missing.length > 0) {
      console.error("Payments STK Push configuration incomplete:", missing.join(", "));
      return res.status(503).json({
        error: "Payment backend is not fully configured on the server yet.",
      });
    }

    const body = req.body && typeof req.body === "object" ? req.body : {};
    const phoneNumber = normalizeKenyanPhone(
      body.phone !== undefined ? body.phone : body.phoneNumber
    );
    if (!phoneNumber) {
      return res.status(400).json({
        error: "phone must be a valid Kenyan M-Pesa number (2547XXXXXXXX or 2541XXXXXXXX).",
      });
    }

    const sendKes = parseWholeKesAmount(body.amount);
    if (sendKes === null || sendKes < MIN_AMOUNT_KES || sendKes > MAX_TRANSFER_SEND_KES) {
      return res.status(400).json({
        error: `amount must be a whole number between ${MIN_AMOUNT_KES} and ${MAX_TRANSFER_SEND_KES} KES.`,
      });
    }

    const split = computeTransferSplit(sendKes);
    if (split.grossKes > MAX_AMOUNT_KES) {
      return res.status(400).json({
        error: `Total charge including fee cannot exceed ${MAX_AMOUNT_KES} KES.`,
      });
    }

    const rawDescInput =
      typeof body.note === "string" && body.note.trim()
        ? body.note
        : typeof body.transactionDesc === "string"
        ? body.transactionDesc
        : "";
    const { note, accountReference, transactionDesc } = formatStkFields(
      rawDescInput,
      body.accountReference || "XMARKETSPAY",
      "XMARKETS Pay"
    );

    const callbackUrl = `${effectiveCallbackBase}/${encodeURIComponent(config.callbackSecret)}`;

    try {
      const stk = await initiateStkPush(config, {
        phoneNumber,
        amountKes: split.grossKes,
        accountReference,
        description: transactionDesc,
        callbackUrl,
      });
      if (!stk.ok) {
        return res.status(502).json({ error: maskFeePhone(stk.error, config.feeRecipientPhone) });
      }

      const nowMs = Date.now();
      const record = {
        userId: req.user.uid,
        checkoutRequestId: stk.checkoutRequestId,
        merchantRequestId: stk.merchantRequestId,
        phoneNumber,
        sendAmountKes: split.sendKes,
        feeAmountKes: split.feeKes,
        feePercent: split.feePercent,
        feePercentLabel: split.feePercentLabel,
        feeLabel: FEE_SENT_LABEL,
        amountKes: split.grossKes,
        accountReference,
        transactionDesc,
        note,
        environment: config.environment,
        status: "PENDING",
        customerMessage: stk.customerMessage,
        mpesaReceiptNumber: "",
        resultCode: null,
        resultDesc: "",
        createdAtMs: nowMs,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      };

      await db.collection(PAYMENTS_COLLECTION).doc(stk.checkoutRequestId).create(record);
      return res.status(200).json(
        serializePaymentResponse(stk.checkoutRequestId, {
          ...record,
          updatedAt: new Date(nowMs).toISOString(),
        })
      );
    } catch (err) {
      console.error(
        "Failed to initiate /api/payments/stk-push:",
        redactSecrets(err && err.message ? err.message : "unknown", config)
      );
      return res.status(502).json({ error: "Could not complete request with Safaricom." });
    }
  });

  // Reject unauthenticated bare callback requests without the shared secret segment.
  router.post("/api/payments/callback", (_req, res) => {
    return res.status(403).json({
      ResultCode: 1,
      ResultDesc: "Forbidden: missing callback secret.",
    });
  });

  // Safaricom STK Push callback handler with duplicate protection and amount verification.
  router.post("/api/payments/callback/:secret", async (req, res) => {
    const config = readDarajaConfig();
    const expectedSecret = config.callbackSecret;
    if (expectedSecret.length < MIN_CALLBACK_SECRET_LENGTH) {
      return res.status(503).json({ ResultCode: 1, ResultDesc: "Callback not configured" });
    }
    if (!timingSafeEqualString(req.params.secret, expectedSecret)) {
      return res.status(403).json({ ResultCode: 1, ResultDesc: "Forbidden" });
    }
    try {
      const safeRaw = redactSecrets(JSON.stringify(req.body || {}), config).slice(0, 2000);
      console.log("Payments STK callback received:", safeRaw);
    } catch {
      console.log("Payments STK callback received: [unserializable payload]");
    }

    const stkCallback = req.body && req.body.Body && req.body.Body.stkCallback;
    if (!stkCallback || typeof stkCallback !== "object") {
      return res.status(400).json({ ResultCode: 1, ResultDesc: "Invalid callback payload" });
    }

    const checkoutRequestId =
      typeof stkCallback.CheckoutRequestID === "string"
        ? stkCallback.CheckoutRequestID.trim()
        : "";
    const resultCode = stkCallback.ResultCode;
    const resultDesc =
      typeof stkCallback.ResultDesc === "string" ? stkCallback.ResultDesc.trim().slice(0, 240) : "";

    if (!CHECKOUT_ID_REGEX.test(checkoutRequestId) || !Number.isInteger(resultCode)) {
      return res.status(400).json({ ResultCode: 1, ResultDesc: "Malformed callback fields" });
    }

    try {
      await processStkCallback(db, stkCallback, config);
      return res.status(200).json({ ResultCode: 0, ResultDesc: "Accepted" });
    } catch (err) {
      console.error(
        "Failed to process payments callback:",
        redactSecrets(err && err.message ? err.message : "unknown", config)
      );
      return res.status(500).json({ ResultCode: 1, ResultDesc: "Internal error" });
    }
  });

  // Read current payment status for the authenticated owner, with optional STK Push Query.
  router.get("/api/payments/status/:checkoutRequestId", requireFirebaseAuth, async (req, res) => {
    if (!checkRateLimit(`payments_status:${req.user.uid}`)) {
      return res.status(429).json({
        error: "Too many status requests. Please wait a minute and try again.",
      });
    }

    const checkoutRequestId =
      typeof req.params.checkoutRequestId === "string" ? req.params.checkoutRequestId.trim() : "";
    if (!CHECKOUT_ID_REGEX.test(checkoutRequestId)) {
      return res.status(400).json({ error: "Invalid CheckoutRequestID." });
    }

    try {
      const paymentRef = db.collection(PAYMENTS_COLLECTION).doc(checkoutRequestId);
      const snap = await paymentRef.get();
      if (!snap.exists || snap.data()?.userId !== req.user.uid) {
        return res.status(404).json({ error: "Payment record not found." });
      }
      const existing = snap.data() || {};

      const shouldQuery =
        req.query.query === "true" ||
        req.query.query === "1" ||
        req.query.refresh === "true" ||
        req.query.refresh === "1";

      let stkQuery;
      if (shouldQuery && existing.status === "PENDING") {
        const config = readDarajaConfig();
        if (
          config.endpoints &&
          config.consumerKey &&
          config.consumerSecret &&
          config.passkey &&
          SHORTCODE_REGEX.test(config.shortCode)
        ) {
          stkQuery = await queryStkPushStatus(config, { checkoutRequestId });
          if (stkQuery.ok && Number.isInteger(stkQuery.resultCode)) {
            await db.runTransaction(async (tx) => {
              const currentSnap = await tx.get(paymentRef);
              if (!currentSnap.exists) return;
              const current = currentSnap.data() || {};
              if (current.status !== "PENDING") return;
              if (stkQuery.resultCode === 0) {
                // Keep pending until the verified Safaricom callback delivers the receipt & amount.
                tx.update(paymentRef, {
                  resultDesc: "Payment confirmed by Safaricom. Awaiting callback receipt.",
                  updatedAt: FieldValue.serverTimestamp(),
                });
              } else {
                tx.update(paymentRef, {
                  status: "FAILED",
                  resultCode: stkQuery.resultCode,
                  resultDesc: maskFeePhone(
                    stkQuery.resultDesc || "Transaction was cancelled or failed.",
                    config.feeRecipientPhone
                  ),
                  updatedAt: FieldValue.serverTimestamp(),
                });
              }
            });
          }
          const refreshed = await paymentRef.get();
          const payload = serializePaymentResponse(checkoutRequestId, refreshed.data() || existing);
          return res.status(200).json({ ...payload, stkQuery });
        }
      }

      return res.status(200).json(serializePaymentResponse(checkoutRequestId, existing));
    } catch (err) {
      console.error(
        "Failed to load payment status:",
        err && err.message ? err.message : "unknown"
      );
      return res.status(500).json({ error: "Could not retrieve payment status." });
    }
  });

  return router;
}

module.exports = { createPaymentsRouter, normalizePaymentStatus, parseWholeKesAmount };
