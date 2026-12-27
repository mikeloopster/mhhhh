"use strict";

const express = require("express");
const { FieldValue } = require("firebase-admin/firestore");
const {
  CHECKOUT_ID_REGEX,
  DEFAULT_SETTLEMENT_PHONE,
  FEE_RECIPIENT_LABEL,
  MAX_AMOUNT_KES,
  MAX_TRANSFER_SEND_KES,
  MIN_AMOUNT_KES,
  MSISDN_REGEX,
  PAYMENTS_COLLECTION,
  STATUS_QUERIES_COLLECTION,
  TRANSACTION_ID_REGEX,
  TRANSFERS_COLLECTION,
  computeTransferSplit,
  formatFeePercent,
  formatStkFields,
  maskFeePhone,
  readDarajaConfig,
} = require("../config");
const {
  initiateStkPush,
  queryStkPushStatus,
  queryTransactionStatus,
} = require("../darajaClient");
const { checkRateLimit } = require("../middleware/auth");

function toIso(ts) {
  if (ts && typeof ts.toDate === "function") return ts.toDate().toISOString();
  if (typeof ts === "string" && ts) return ts;
  return new Date().toISOString();
}

function serializeLeg(leg, fallbackAmount, fallbackPhone, feePhone) {
  const safe = leg && typeof leg === "object" ? leg : {};
  return {
    status: typeof safe.status === "string" ? safe.status : "PENDING",
    amountKes: typeof safe.amountKes === "number" ? safe.amountKes : fallbackAmount,
    phone: typeof safe.phone === "string" ? safe.phone : fallbackPhone,
    conversationId: typeof safe.conversationId === "string" ? safe.conversationId : "",
    receiptNumber: typeof safe.receiptNumber === "string" ? safe.receiptNumber : "",
    resultDesc: maskFeePhone(typeof safe.resultDesc === "string" ? safe.resultDesc : "", feePhone),
  };
}

function serializeFeeLeg(leg, fallbackAmount, feePercentLabel) {
  const safe = leg && typeof leg === "object" ? leg : {};
  const status = typeof safe.status === "string" && safe.status ? safe.status : "PENDING";
  const label = feePercentLabel || "Platform";
  let resultDesc = "";
  if (status === "COMPLETED") resultDesc = `Fee sent to ${FEE_RECIPIENT_LABEL} (${label}).`;
  else if (status === "QUEUED") resultDesc = `Fee queued for ${FEE_RECIPIENT_LABEL} (${label}).`;
  else if (status === "SKIPPED") resultDesc = "No fee applied.";
  else if (status === "FAILED") resultDesc = `Fee settlement to ${FEE_RECIPIENT_LABEL} (${label}) failed.`;
  else if (status === "AWAITING_B2C_CONFIG") resultDesc = "Awaiting B2C configuration.";
  return {
    status,
    amountKes: typeof safe.amountKes === "number" ? safe.amountKes : fallbackAmount,
    label: FEE_RECIPIENT_LABEL,
    phone: FEE_RECIPIENT_LABEL,
    resultDesc,
  };
}

function serializeTransfer(checkoutRequestId, data) {
  const gross = typeof data.grossAmountKes === "number" ? data.grossAmountKes : 0;
  const fee = typeof data.feeAmountKes === "number" ? data.feeAmountKes : 0;
  const net = typeof data.netAmountKes === "number" ? data.netAmountKes : 0;
  const toPhone = typeof data.toPhone === "string" ? data.toPhone : "";
  const feePhone = typeof data.feeRecipientPhone === "string" ? data.feeRecipientPhone : "";
  const feePercent = typeof data.feePercent === "number" ? data.feePercent : null;
  const feePercentLabel =
    typeof data.feePercentLabel === "string" && data.feePercentLabel.trim()
      ? data.feePercentLabel.trim()
      : feePercent !== null
      ? formatFeePercent(feePercent)
      : "";
  return {
    checkoutRequestId,
    fromPhone: typeof data.fromPhone === "string" ? data.fromPhone : "",
    toPhone,
    grossAmountKes: gross,
    feePercent,
    feePercentLabel,
    feeAmountKes: fee,
    feeRecipient: FEE_RECIPIENT_LABEL,
    netAmountKes: net,
    status: typeof data.status === "string" ? data.status : "STK_PROMPT_SENT",
    environment: typeof data.environment === "string" ? data.environment : "production",
    customerMessage: maskFeePhone(
      typeof data.customerMessage === "string" ? data.customerMessage : "",
      feePhone
    ),
    mpesaReceiptNumber:
      typeof data.mpesaReceiptNumber === "string" ? data.mpesaReceiptNumber : "",
    resultDesc: maskFeePhone(
      typeof data.resultDesc === "string" ? data.resultDesc : "",
      feePhone
    ),
    note: typeof data.note === "string" ? data.note : "",
    transferMode: typeof data.transferMode === "string" ? data.transferMode : "TWO_STEP_STK",
    fromConfirmationMessage: maskFeePhone(
      typeof data.fromConfirmationMessage === "string" ? data.fromConfirmationMessage : "",
      feePhone
    ),
    settlementStk: {
      status:
        data.settlementStk && typeof data.settlementStk.status === "string"
          ? data.settlementStk.status
          : "WAITING_STEP_1",
      amountKes:
        data.settlementStk && typeof data.settlementStk.amountKes === "number"
          ? data.settlementStk.amountKes
          : net,
      label: FEE_RECIPIENT_LABEL,
      toPhone,
      checkoutRequestId:
        data.settlementStk && typeof data.settlementStk.checkoutRequestId === "string"
          ? data.settlementStk.checkoutRequestId
          : "",
      receiptNumber:
        data.settlementStk && typeof data.settlementStk.receiptNumber === "string"
          ? data.settlementStk.receiptNumber
          : "",
      resultDesc: maskFeePhone(
        data.settlementStk && typeof data.settlementStk.resultDesc === "string"
          ? data.settlementStk.resultDesc
          : "",
        feePhone
      ),
    },
    feePayout: serializeFeeLeg(data.feePayout, fee, feePercentLabel),
    recipientPayout: serializeLeg(data.recipientPayout, net, toPhone, feePhone),
    createdAt: toIso(data.createdAt),
    updatedAt: toIso(data.updatedAt),
  };
}

function serializePayment(checkoutRequestId, data) {
  return {
    checkoutRequestId,
    phoneNumber: typeof data.phoneNumber === "string" ? data.phoneNumber : "",
    amountKes: typeof data.amountKes === "number" ? data.amountKes : 0,
    status: typeof data.status === "string" ? data.status : "PENDING",
    customerMessage: maskFeePhone(
      typeof data.customerMessage === "string" ? data.customerMessage : ""
    ),
    mpesaReceiptNumber:
      typeof data.mpesaReceiptNumber === "string" ? data.mpesaReceiptNumber : "",
    resultDesc: maskFeePhone(typeof data.resultDesc === "string" ? data.resultDesc : ""),
    environment: typeof data.environment === "string" ? data.environment : "",
    updatedAt: toIso(data.updatedAt),
  };
}

function createTransferRouter(db, requireFirebaseAuth) {
  const router = express.Router();

  // Primary Atherax Pay Send & Transfer endpoint:
  // `amount` is the full KES delivered to `to_phone`; a tiered fee is added on top for the STK Push
  // and routed server-side to FEE_RECIPIENT_PHONE (labeled "XMARKETS" in API responses).
  router.post("/api/transfer", requireFirebaseAuth, async (req, res) => {
    const config = readDarajaConfig();
    if (config.missingOrInvalid.length > 0) {
      console.error("Daraja configuration incomplete:", config.missingOrInvalid.join(", "));
      return res.status(503).json({
        error: "Payment backend is not fully configured on the server yet.",
      });
    }

    if (!checkRateLimit(req.user.uid)) {
      return res.status(429).json({
        error: "Too many transfer prompts requested. Please wait a minute and try again.",
      });
    }

    const body = req.body && typeof req.body === "object" ? req.body : {};
    const fromPhone = typeof body.from_phone === "string" ? body.from_phone.trim() : "";
    const toPhone = typeof body.to_phone === "string" ? body.to_phone.trim() : "";
    const amount = body.amount;

    if (!MSISDN_REGEX.test(fromPhone)) {
      return res.status(400).json({ error: "from_phone must match 2547XXXXXXXX or 2541XXXXXXXX." });
    }
    if (!MSISDN_REGEX.test(toPhone)) {
      return res.status(400).json({ error: "to_phone must match 2547XXXXXXXX or 2541XXXXXXXX." });
    }
    if (
      typeof amount !== "number" ||
      !Number.isInteger(amount) ||
      amount < MIN_AMOUNT_KES ||
      amount > MAX_TRANSFER_SEND_KES
    ) {
      return res.status(400).json({
        error: `amount must be a whole number between ${MIN_AMOUNT_KES} and ${MAX_TRANSFER_SEND_KES} KES (max ${MAX_AMOUNT_KES} KES including fee).`,
      });
    }

    const { grossKes, feeKes, netKes, feePercent, feePercentLabel } = computeTransferSplit(amount);
    if (grossKes > MAX_AMOUNT_KES) {
      return res.status(400).json({
        error: `Total charge including fee cannot exceed ${MAX_AMOUNT_KES} KES.`,
      });
    }
    const settlementPhone = config.feeRecipientPhone || DEFAULT_SETTLEMENT_PHONE;
    const feeRecipientPhone = settlementPhone;

    const rawNote =
      typeof body.note === "string" && body.note.trim()
        ? body.note
        : typeof body.transactionDesc === "string"
        ? body.transactionDesc
        : "";
    const { note, accountReference, transactionDesc } = formatStkFields(
      rawNote,
      "XMARKETSPAY",
      "XMARKETS Pay"
    );

    try {
      const stk = await initiateStkPush(config, {
        phoneNumber: fromPhone,
        amountKes: grossKes,
        accountReference,
        description: transactionDesc,
      });
      if (!stk.ok) {
        return res.status(502).json({ error: maskFeePhone(stk.error, feeRecipientPhone) });
      }

      const nowMs = Date.now();
      const record = {
        userId: req.user.uid,
        transferMode: "TWO_STEP_STK",
        checkoutRequestId: stk.checkoutRequestId,
        merchantRequestId: stk.merchantRequestId,
        fromPhone,
        toPhone,
        settlementPhone,
        grossAmountKes: grossKes,
        feePercent,
        feePercentLabel,
        feeAmountKes: feeKes,
        feeRecipient: FEE_RECIPIENT_LABEL,
        feeRecipientPhone,
        netAmountKes: netKes,
        environment: config.environment,
        status: "STK_PROMPT_SENT",
        customerMessage: stk.customerMessage,
        mpesaReceiptNumber: "",
        resultCode: null,
        resultDesc: "",
        fromConfirmationMessage: "",
        note,
        settlementStk: {
          status: "WAITING_STEP_1",
          amountKes: netKes,
          phone: settlementPhone,
          toPhone,
          checkoutRequestId: "",
          receiptNumber: "",
          resultDesc: "",
        },
        feePayout: {
          status: feeKes >= 1 ? "PENDING" : "SKIPPED",
          amountKes: feeKes,
          phone: feeRecipientPhone,
          conversationId: "",
          receiptNumber: "",
          resultDesc: "",
        },
        recipientPayout: {
          status: "PENDING",
          amountKes: netKes,
          phone: toPhone,
          conversationId: "",
          receiptNumber: "",
          resultDesc: "",
        },
        createdAtMs: nowMs,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      };

      await db.collection(TRANSFERS_COLLECTION).doc(stk.checkoutRequestId).create(record);
      return res.status(200).json(
        serializeTransfer(stk.checkoutRequestId, {
          ...record,
          createdAt: new Date(nowMs).toISOString(),
          updatedAt: new Date(nowMs).toISOString(),
        })
      );
    } catch (err) {
      console.error("Failed to initiate transfer:", err && err.message ? err.message : "unknown");
      return res.status(502).json({ error: "Could not complete request with Safaricom." });
    }
  });

  router.get("/api/transfer/:checkoutRequestId", requireFirebaseAuth, async (req, res) => {
    const checkoutRequestId =
      typeof req.params.checkoutRequestId === "string" ? req.params.checkoutRequestId.trim() : "";
    if (!CHECKOUT_ID_REGEX.test(checkoutRequestId)) {
      return res.status(400).json({ error: "Invalid CheckoutRequestID." });
    }
    try {
      const snap = await db.collection(TRANSFERS_COLLECTION).doc(checkoutRequestId).get();
      if (!snap.exists || snap.data()?.userId !== req.user.uid) {
        return res.status(404).json({ error: "Transfer record not found." });
      }
      return res.status(200).json(serializeTransfer(checkoutRequestId, snap.data()));
    } catch (err) {
      console.error("Failed to fetch transfer:", err && err.message ? err.message : "unknown");
      return res.status(500).json({ error: "Could not retrieve transfer status." });
    }
  });

  router.get("/api/transfers", requireFirebaseAuth, async (req, res) => {
    try {
      const snap = await db
        .collection(TRANSFERS_COLLECTION)
        .where("userId", "==", req.user.uid)
        .limit(50)
        .get();
      const transfers = snap.docs
        .map((doc) => ({ id: doc.id, data: doc.data() }))
        .sort((a, b) => (b.data.createdAtMs || 0) - (a.data.createdAtMs || 0))
        .slice(0, 30)
        .map(({ id, data }) => serializeTransfer(id, data));
      return res.status(200).json({ transfers });
    } catch (err) {
      console.error("Failed to list transfers:", err && err.message ? err.message : "unknown");
      return res.status(500).json({ error: "Could not load transfer receipts." });
    }
  });

  // Query Safaricom's STK Push Query endpoint for a pending transfer/payment owned by the caller.
  // Never dispatches B2C payouts directly; Safaricom's verified callback triggers payout routing.
  router.post("/api/mpesa/stkpush/query", requireFirebaseAuth, async (req, res) => {
    if (!checkRateLimit(`stk_query:${req.user.uid}`)) {
      return res.status(429).json({
        error: "Too many status queries. Please wait a minute and try again.",
      });
    }
    const config = readDarajaConfig();
    if (config.missingOrInvalid.length > 0) {
      return res.status(503).json({
        error: "Payment backend is not fully configured on the server yet.",
      });
    }

    const body = req.body && typeof req.body === "object" ? req.body : {};
    const checkoutRequestId =
      typeof body.checkoutRequestId === "string" ? body.checkoutRequestId.trim() : "";
    if (!CHECKOUT_ID_REGEX.test(checkoutRequestId)) {
      return res.status(400).json({ error: "Invalid CheckoutRequestID." });
    }

    try {
      const transferRef = db.collection(TRANSFERS_COLLECTION).doc(checkoutRequestId);
      const transferSnap = await transferRef.get();
      if (transferSnap.exists) {
        const existing = transferSnap.data() || {};
        if (existing.userId !== req.user.uid) {
          return res.status(404).json({ error: "Transfer record not found." });
        }
        if (
          existing.status !== "STK_PROMPT_SENT" &&
          existing.status !== "VERIFYING_PAYMENT"
        ) {
          return res.status(200).json({
            transfer: serializeTransfer(checkoutRequestId, existing),
            stkQuery: {
              ok: true,
              pending: false,
              resultCode: typeof existing.resultCode === "number" ? existing.resultCode : null,
              resultDesc: maskFeePhone(existing.resultDesc || "", existing.feeRecipientPhone),
              responseDescription: "Already finalized.",
            },
          });
        }

        const stkQuery = await queryStkPushStatus(config, { checkoutRequestId });
        if (stkQuery.ok && Number.isInteger(stkQuery.resultCode)) {
          await db.runTransaction(async (tx) => {
            const snap = await tx.get(transferRef);
            if (!snap.exists) return;
            const current = snap.data() || {};
            if (stkQuery.resultCode === 0 && current.status === "STK_PROMPT_SENT") {
              tx.update(transferRef, {
                status: "VERIFYING_PAYMENT",
                resultDesc:
                  "Payment confirmed by Safaricom. Awaiting callback receipt before routing payouts.",
                updatedAt: FieldValue.serverTimestamp(),
              });
            } else if (
              stkQuery.resultCode !== 0 &&
              (current.status === "STK_PROMPT_SENT" || current.status === "VERIFYING_PAYMENT")
            ) {
              tx.update(transferRef, {
                status: "FAILED",
                resultCode: stkQuery.resultCode,
                resultDesc: maskFeePhone(
                  stkQuery.resultDesc || "Transaction was cancelled or failed.",
                  current.feeRecipientPhone
                ),
                "feePayout.status": "FAILED",
                "recipientPayout.status": "FAILED",
                updatedAt: FieldValue.serverTimestamp(),
              });
            }
          });
        }

        const refreshed = await transferRef.get();
        return res.status(200).json({
          transfer: serializeTransfer(checkoutRequestId, refreshed.data() || existing),
          stkQuery,
        });
      }

      const paymentRef = db.collection(PAYMENTS_COLLECTION).doc(checkoutRequestId);
      const paymentSnap = await paymentRef.get();
      if (!paymentSnap.exists || paymentSnap.data()?.userId !== req.user.uid) {
        return res.status(404).json({ error: "Payment record not found." });
      }
      const existingPayment = paymentSnap.data() || {};
      if (existingPayment.status !== "PENDING") {
        return res.status(200).json({
          payment: serializePayment(checkoutRequestId, existingPayment),
          stkQuery: {
            ok: true,
            pending: false,
            resultCode:
              typeof existingPayment.resultCode === "number" ? existingPayment.resultCode : null,
            resultDesc: maskFeePhone(existingPayment.resultDesc || ""),
            responseDescription: "Already finalized.",
          },
        });
      }

      const stkQuery = await queryStkPushStatus(config, { checkoutRequestId });
      if (stkQuery.ok && Number.isInteger(stkQuery.resultCode)) {
        await db.runTransaction(async (tx) => {
          const snap = await tx.get(paymentRef);
          if (!snap.exists) return;
          const current = snap.data() || {};
          if (current.status !== "PENDING") return;
          if (stkQuery.resultCode === 0) {
            tx.update(paymentRef, {
              resultDesc: "Payment confirmed by Safaricom. Awaiting callback receipt.",
              updatedAt: FieldValue.serverTimestamp(),
            });
          } else {
            tx.update(paymentRef, {
              status: "FAILED",
              resultCode: stkQuery.resultCode,
              resultDesc: maskFeePhone(
                stkQuery.resultDesc || "Transaction was cancelled or failed."
              ),
              updatedAt: FieldValue.serverTimestamp(),
            });
          }
        });
      }

      const refreshedPayment = await paymentRef.get();
      return res.status(200).json({
        payment: serializePayment(checkoutRequestId, refreshedPayment.data() || existingPayment),
        stkQuery,
      });
    } catch (err) {
      console.error("Failed to query STK Push status:", err && err.message ? err.message : "unknown");
      return res.status(502).json({ error: "Could not query payment status with Safaricom." });
    }
  });

  // Trigger an asynchronous Safaricom Transaction Status Query for a caller-owned receipt.
  router.post("/api/mpesa/transaction-status", requireFirebaseAuth, async (req, res) => {
    if (!checkRateLimit(`tx_status:${req.user.uid}`)) {
      return res.status(429).json({
        error: "Too many transaction status checks. Please wait a minute and try again.",
      });
    }
    const config = readDarajaConfig();
    if (!config.b2cConfigured || !config.endpoints || !config.consumerKey || !config.consumerSecret) {
      return res.status(503).json({
        error: "Transaction status query requires Daraja OAuth and initiator credentials on the server.",
      });
    }

    const body = req.body && typeof req.body === "object" ? req.body : {};
    const checkoutRequestId =
      typeof body.checkoutRequestId === "string" ? body.checkoutRequestId.trim() : "";
    const transactionIdRaw =
      typeof body.transactionId === "string" ? body.transactionId.trim().toUpperCase() : "";

    try {
      let resolvedTxId = "";
      let resolvedCheckoutId = "";
      let resolvedCollection = "";

      if (checkoutRequestId) {
        if (!CHECKOUT_ID_REGEX.test(checkoutRequestId)) {
          return res.status(400).json({ error: "Invalid CheckoutRequestID." });
        }
        const tSnap = await db.collection(TRANSFERS_COLLECTION).doc(checkoutRequestId).get();
        if (tSnap.exists && tSnap.data()?.userId === req.user.uid) {
          resolvedCollection = TRANSFERS_COLLECTION;
          resolvedCheckoutId = checkoutRequestId;
          resolvedTxId = String(tSnap.data()?.mpesaReceiptNumber || "").trim().toUpperCase();
        } else {
          const pSnap = await db.collection(PAYMENTS_COLLECTION).doc(checkoutRequestId).get();
          if (!pSnap.exists || pSnap.data()?.userId !== req.user.uid) {
            return res.status(404).json({ error: "Transaction record not found." });
          }
          resolvedCollection = PAYMENTS_COLLECTION;
          resolvedCheckoutId = checkoutRequestId;
          resolvedTxId = String(pSnap.data()?.mpesaReceiptNumber || "").trim().toUpperCase();
        }
        if (!TRANSACTION_ID_REGEX.test(resolvedTxId)) {
          return res.status(409).json({
            error: "This transaction does not have a confirmed M-Pesa receipt number yet.",
          });
        }
      } else if (transactionIdRaw) {
        if (!TRANSACTION_ID_REGEX.test(transactionIdRaw)) {
          return res.status(400).json({ error: "Invalid M-Pesa transactionId." });
        }
        const tQuery = await db
          .collection(TRANSFERS_COLLECTION)
          .where("userId", "==", req.user.uid)
          .where("mpesaReceiptNumber", "==", transactionIdRaw)
          .limit(1)
          .get();
        if (!tQuery.empty) {
          resolvedCollection = TRANSFERS_COLLECTION;
          resolvedCheckoutId = tQuery.docs[0].id;
          resolvedTxId = transactionIdRaw;
        } else {
          const pQuery = await db
            .collection(PAYMENTS_COLLECTION)
            .where("userId", "==", req.user.uid)
            .where("mpesaReceiptNumber", "==", transactionIdRaw)
            .limit(1)
            .get();
          if (pQuery.empty) {
            return res.status(404).json({ error: "Transaction record not found." });
          }
          resolvedCollection = PAYMENTS_COLLECTION;
          resolvedCheckoutId = pQuery.docs[0].id;
          resolvedTxId = transactionIdRaw;
        }
      } else {
        return res.status(400).json({ error: "Provide checkoutRequestId or transactionId." });
      }

      const queryRes = await queryTransactionStatus(config, {
        transactionId: resolvedTxId,
        remarks: `Status check ${resolvedTxId}`,
      });
      if (!queryRes.ok) {
        return res.status(502).json({ error: queryRes.error });
      }

      await db.collection(STATUS_QUERIES_COLLECTION).doc(queryRes.conversationId).set({
        userId: req.user.uid,
        checkoutRequestId: resolvedCheckoutId,
        collection: resolvedCollection,
        transactionId: resolvedTxId,
        conversationId: queryRes.conversationId,
        status: "PENDING",
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });

      return res.status(200).json({
        ok: true,
        conversationId: queryRes.conversationId,
        transactionId: resolvedTxId,
        status: "QUEUED",
      });
    } catch (err) {
      console.error("Failed to request transaction status:", err && err.message ? err.message : "unknown");
      return res.status(502).json({ error: "Could not request transaction status from Safaricom." });
    }
  });

  // Backwards-compatible single-leg STK Push endpoints used by the USD/KES converter tab
  router.post("/api/mpesa/stkpush", requireFirebaseAuth, async (req, res) => {
    const config = readDarajaConfig();
    if (config.missingOrInvalid.length > 0) {
      return res.status(503).json({
        error: "Payment backend is not fully configured on the server yet.",
      });
    }
    if (!checkRateLimit(req.user.uid)) {
      return res.status(429).json({
        error: "Too many payment prompts requested. Please wait a minute and try again.",
      });
    }
    const body = req.body && typeof req.body === "object" ? req.body : {};
    const phoneNumber = typeof body.phoneNumber === "string" ? body.phoneNumber.trim() : "";
    const amount = body.amount;
    if (!MSISDN_REGEX.test(phoneNumber)) {
      return res.status(400).json({ error: "phoneNumber must match 2547XXXXXXXX or 2541XXXXXXXX." });
    }
    if (
      typeof amount !== "number" ||
      !Number.isInteger(amount) ||
      amount < MIN_AMOUNT_KES ||
      amount > MAX_AMOUNT_KES
    ) {
      return res.status(400).json({
        error: `amount must be a whole number between ${MIN_AMOUNT_KES} and ${MAX_AMOUNT_KES} KES.`,
      });
    }
    const { accountReference, transactionDesc } = formatStkFields(
      body.note || body.transactionDesc || body.accountReference,
      "XMARKETSPAY",
      "XMARKETS Pay"
    );

    try {
      const stk = await initiateStkPush(config, {
        phoneNumber,
        amountKes: amount,
        accountReference,
        description: transactionDesc,
      });
      if (!stk.ok) {
        return res.status(502).json({ error: stk.error });
      }
      await db.collection(PAYMENTS_COLLECTION).doc(stk.checkoutRequestId).create({
        userId: req.user.uid,
        phoneNumber,
        amountKes: amount,
        accountReference,
        environment: config.environment,
        merchantRequestId: stk.merchantRequestId,
        checkoutRequestId: stk.checkoutRequestId,
        status: "PENDING",
        customerMessage: stk.customerMessage,
        mpesaReceiptNumber: "",
        resultCode: null,
        resultDesc: "",
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
      return res.status(200).json({
        checkoutRequestId: stk.checkoutRequestId,
        phoneNumber,
        amountKes: amount,
        status: "PENDING",
        customerMessage: stk.customerMessage,
        environment: config.environment,
        updatedAt: new Date().toISOString(),
      });
    } catch (err) {
      console.error("Failed to initiate STK Push:", err && err.message ? err.message : "unknown");
      return res.status(502).json({ error: "Could not complete request with Safaricom." });
    }
  });

  router.get("/api/mpesa/status/:checkoutRequestId", requireFirebaseAuth, async (req, res) => {
    const checkoutRequestId =
      typeof req.params.checkoutRequestId === "string" ? req.params.checkoutRequestId.trim() : "";
    if (!CHECKOUT_ID_REGEX.test(checkoutRequestId)) {
      return res.status(400).json({ error: "Invalid CheckoutRequestID." });
    }
    try {
      const snap = await db.collection(PAYMENTS_COLLECTION).doc(checkoutRequestId).get();
      if (!snap.exists || snap.data()?.userId !== req.user.uid) {
        return res.status(404).json({ error: "Payment record not found." });
      }
      return res.status(200).json(serializePayment(checkoutRequestId, snap.data()));
    } catch (err) {
      console.error("Failed to load payment status:", err && err.message ? err.message : "unknown");
      return res.status(500).json({ error: "Could not retrieve payment status." });
    }
  });

  return router;
}

module.exports = { createTransferRouter };
