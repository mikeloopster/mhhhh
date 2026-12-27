"use strict";

const express = require("express");
const { FieldValue } = require("firebase-admin/firestore");
const {
  B2C_LEGS_COLLECTION,
  CHECKOUT_ID_REGEX,
  CONVERSATION_ID_REGEX,
  DEFAULT_SETTLEMENT_PHONE,
  FEE_RECIPIENT_LABEL,
  MIN_CALLBACK_SECRET_LENGTH,
  PAYMENTS_COLLECTION,
  SETTLEMENT_LEGS_COLLECTION,
  STATUS_QUERIES_COLLECTION,
  TRANSFERS_COLLECTION,
  formatFeePercent,
  maskFeePhone,
  readDarajaConfig,
} = require("../config");
const { initiateB2cPayout, initiateStkPush } = require("../darajaClient");
const { timingSafeEqualString } = require("../middleware/auth");

function feeLabelOf(data) {
  if (data && typeof data.feePercentLabel === "string" && data.feePercentLabel.trim()) {
    return data.feePercentLabel.trim();
  }
  if (data && typeof data.feePercent === "number") {
    return formatFeePercent(data.feePercent) || "Platform";
  }
  return "Platform";
}

function verifyCallbackSecret(req, res) {
  const expectedSecret = readDarajaConfig().callbackSecret;
  if (expectedSecret.length < MIN_CALLBACK_SECRET_LENGTH) {
    res.status(503).json({ ResultCode: 1, ResultDesc: "Callback not configured" });
    return false;
  }
  if (!timingSafeEqualString(req.params.secret, expectedSecret)) {
    res.status(403).json({ ResultCode: 1, ResultDesc: "Forbidden" });
    return false;
  }
  return true;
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

async function dispatchSplitPayouts(db, config, checkoutRequestId, transferData, receiptNumber) {
  const docRef = db.collection(TRANSFERS_COLLECTION).doc(checkoutRequestId);
  const feeLabel = feeLabelOf(transferData);

  if (!config.b2cConfigured) {
    await docRef.update({
      resultDesc: `STK Push collected (${receiptNumber || checkoutRequestId}). Configure MPESA_B2C_INITIATOR_NAME and MPESA_B2C_SECURITY_CREDENTIAL to dispatch automatic B2C payouts.`,
      "feePayout.status": transferData.feeAmountKes >= 1 ? "AWAITING_B2C_CONFIG" : "SKIPPED",
      "recipientPayout.status": "AWAITING_B2C_CONFIG",
      updatedAt: FieldValue.serverTimestamp(),
    });
    return;
  }

  let feeUpdate = {
    status: "SKIPPED",
    conversationId: "",
    resultDesc: "No fee applied.",
  };
  let anyDispatchFailed = false;

  if (transferData.feeAmountKes >= 1) {
    let feeRes;
    try {
      feeRes = await initiateB2cPayout(config, {
        phoneNumber: transferData.feeRecipientPhone,
        amountKes: transferData.feeAmountKes,
        remarks: `XMARKETS ${feeLabel} fee ${receiptNumber}`.trim(),
        occasion: "FEE",
      });
    } catch (err) {
      feeRes = { ok: false, error: (err && err.message ? err.message : "B2C dispatch error").slice(0, 200) };
    }
    if (feeRes.ok) {
      feeUpdate = {
        status: "QUEUED",
        conversationId: feeRes.conversationId,
        resultDesc: `Fee queued for ${FEE_RECIPIENT_LABEL} (${feeLabel}).`,
      };
      await db.collection(B2C_LEGS_COLLECTION).doc(feeRes.conversationId).set({
        checkoutRequestId,
        leg: "fee",
        createdAt: FieldValue.serverTimestamp(),
      });
    } else {
      anyDispatchFailed = true;
      console.error("B2C fee leg dispatch failed:", maskFeePhone(feeRes.error, config.feeRecipientPhone));
      feeUpdate = {
        status: "FAILED",
        conversationId: "",
        resultDesc: `Fee settlement to ${FEE_RECIPIENT_LABEL} (${feeLabel}) failed.`,
      };
    }
  }

  let recipientRes;
  try {
    recipientRes = await initiateB2cPayout(config, {
      phoneNumber: transferData.toPhone,
      amountKes: transferData.netAmountKes,
      remarks: `Atherax Pay payout ${receiptNumber}`.trim(),
      occasion: "PAYOUT",
    });
  } catch (err) {
    recipientRes = { ok: false, error: (err && err.message ? err.message : "B2C dispatch error").slice(0, 200) };
  }
  let recipientUpdate;
  if (recipientRes.ok) {
    recipientUpdate = {
      status: "QUEUED",
      conversationId: recipientRes.conversationId,
      resultDesc: "Queued with Safaricom B2C.",
    };
    await db.collection(B2C_LEGS_COLLECTION).doc(recipientRes.conversationId).set({
      checkoutRequestId,
      leg: "recipient",
      createdAt: FieldValue.serverTimestamp(),
    });
  } else {
    anyDispatchFailed = true;
    recipientUpdate = {
      status: "FAILED",
      conversationId: "",
      resultDesc: maskFeePhone(recipientRes.error, transferData.feeRecipientPhone),
    };
  }

  // Merge transactionally so an early B2C result webhook arriving mid-dispatch is never overwritten.
  await db.runTransaction(async (tx) => {
    const snap = await tx.get(docRef);
    if (!snap.exists) return;
    const current = snap.data() || {};
    const curFee = (current.feePayout && current.feePayout.status) || "PENDING";
    const curRec = (current.recipientPayout && current.recipientPayout.status) || "PENDING";
    const feeSettled = curFee === "COMPLETED" || curFee === "FAILED";
    const recSettled = curRec === "COMPLETED" || curRec === "FAILED";
    const finalFeeStatus = feeSettled ? curFee : feeUpdate.status;
    const finalRecStatus = recSettled ? curRec : recipientUpdate.status;

    const updates = { updatedAt: FieldValue.serverTimestamp() };
    if (!feeSettled) {
      updates["feePayout.status"] = feeUpdate.status;
      updates["feePayout.conversationId"] = feeUpdate.conversationId;
      updates["feePayout.resultDesc"] = feeUpdate.resultDesc;
    } else if (feeUpdate.conversationId && !(current.feePayout && current.feePayout.conversationId)) {
      updates["feePayout.conversationId"] = feeUpdate.conversationId;
    }
    if (!recSettled) {
      updates["recipientPayout.status"] = recipientUpdate.status;
      updates["recipientPayout.conversationId"] = recipientUpdate.conversationId;
      updates["recipientPayout.resultDesc"] = recipientUpdate.resultDesc;
    } else if (recipientUpdate.conversationId && !(current.recipientPayout && current.recipientPayout.conversationId)) {
      updates["recipientPayout.conversationId"] = recipientUpdate.conversationId;
    }

    if (finalFeeStatus === "FAILED" || finalRecStatus === "FAILED" || anyDispatchFailed) {
      updates.status = "FAILED";
      updates.resultDesc = "STK Push collected, but one or more payout legs failed.";
    } else if ((finalFeeStatus === "COMPLETED" || finalFeeStatus === "SKIPPED") && finalRecStatus === "COMPLETED") {
      updates.status = "COMPLETED";
      updates.resultDesc = `STK Push confirmed. Recipient payout completed. Fee sent to ${FEE_RECIPIENT_LABEL} (${feeLabel}).`;
    } else {
      updates.status = "ROUTING_FEE_AND_PAYOUT";
      updates.resultDesc = `STK Push confirmed. Sending payout to recipient and fee to ${FEE_RECIPIENT_LABEL} (${feeLabel}).`;
    }
    tx.update(docRef, updates);
  });
}

/**
 * Step 2 of Two-Step STK Push Transfer:
 * Once Step 1 (From number paying gross = amount + fee) is confirmed with ResultCode == 0,
 * automatically fires a second STK Push to the server-locked default settlement number
 * (DEFAULT_SETTLEMENT_PHONE = 254706555747) for netAmountKes ONLY (amount minus fee).
 */
async function dispatchSettlementStkPush(db, config, parentCheckoutId, transferData, step1Receipt) {
  const docRef = db.collection(TRANSFERS_COLLECTION).doc(parentCheckoutId);
  const feeLabel = feeLabelOf(transferData);
  const lockedSettlementPhone = config.feeRecipientPhone || DEFAULT_SETTLEMENT_PHONE;
  const netKes = transferData.netAmountKes;
  const toPhone = transferData.toPhone;
  const accountRef = `TO${String(toPhone || "").replace(/\D/g, "").slice(-9)}`.slice(0, 12) || "XMARKETS";
  const desc = `Send ${netKes}`.slice(0, 13);

  let stk2;
  try {
    console.log(
      "Dispatching Step 2 settlement STK Push:",
      JSON.stringify({
        parentCheckoutId,
        netKes,
        toPhone,
        accountRef,
        desc,
        callbackConfigured: Boolean(config.stkCallbackUrl),
      })
    );
    stk2 = await initiateStkPush(config, {
      phoneNumber: lockedSettlementPhone,
      amountKes: netKes,
      accountReference: accountRef,
      description: desc,
      callbackUrl: config.stkCallbackUrl,
    });
  } catch (err) {
    stk2 = {
      ok: false,
      error: (err && err.message ? err.message : "Settlement STK dispatch error").slice(0, 200),
    };
  }

  if (!stk2.ok) {
    const safeErr = maskFeePhone(stk2.error, lockedSettlementPhone);
    await docRef.update({
      status: "FAILED",
      resultDesc: `From payment confirmed (${step1Receipt || parentCheckoutId}), but settlement STK Push failed: ${safeErr}`,
      "settlementStk.status": "FAILED",
      "settlementStk.resultDesc": safeErr,
      "recipientPayout.status": "FAILED",
      updatedAt: FieldValue.serverTimestamp(),
    });
    return;
  }

  await db.collection(SETTLEMENT_LEGS_COLLECTION).doc(stk2.checkoutRequestId).set({
    parentCheckoutRequestId: parentCheckoutId,
    expectedAmountKes: netKes,
    toPhone,
    userId: transferData.userId || "",
    createdAt: FieldValue.serverTimestamp(),
  });

  await docRef.update({
    status: "ROUTING_FEE_AND_PAYOUT",
    resultDesc: `Payment of KES ${transferData.grossAmountKes} confirmed (${step1Receipt || parentCheckoutId}). Settlement STK Push sent to ${FEE_RECIPIENT_LABEL} desk for KES ${netKes} (fee KES ${transferData.feeAmountKes} excluded) → ${toPhone}.`,
    "settlementStk.status": "STK_PROMPT_SENT",
    "settlementStk.checkoutRequestId": stk2.checkoutRequestId,
    "settlementStk.amountKes": netKes,
    "settlementStk.toPhone": toPhone,
    "settlementStk.resultDesc": `Awaiting settlement STK approval for KES ${netKes} → ${toPhone}.`,
    "feePayout.status": transferData.feeAmountKes >= 1 ? "COMPLETED" : "SKIPPED",
    "feePayout.resultDesc":
      transferData.feeAmountKes >= 1
        ? `Fee retained by ${FEE_RECIPIENT_LABEL} (${feeLabel}).`
        : "No fee applied.",
    "recipientPayout.status": "QUEUED",
    "recipientPayout.resultDesc": `Awaiting settlement STK confirmation for KES ${netKes} → ${toPhone}.`,
    updatedAt: FieldValue.serverTimestamp(),
  });
}

async function writeFromConfirmationNotification(db, transferData, step2Receipt, parentId = "") {
  const uid = transferData && typeof transferData.userId === "string" ? transferData.userId.trim() : "";
  if (!uid) return;
  const noteText = transferData && typeof transferData.note === "string" ? transferData.note.trim() : "";
  const notePart = noteText ? ` · Note: ${noteText}` : "";
  try {
    await db
      .collection("users")
      .doc(uid)
      .collection("notifications")
      .add({
        userId: uid,
        recipientEmail: "",
        title: "Transfer Successful",
        body: `KES ${transferData.netAmountKes} confirmed for ${transferData.toPhone} from ${transferData.fromPhone}.${notePart} (Fee: KES ${transferData.feeAmountKes} · Ref: ${step2Receipt || transferData.mpesaReceiptNumber || "confirmed"})`,
        type: "TRANSFER_COMPLETED",
        callbackUrl: "",
        requestId: String(parentId || transferData.checkoutRequestId || ""),
        read: false,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
  } catch (err) {
    console.warn("Could not write transfer confirmation notification:", err && err.message ? err.message : "unknown");
  }
}

function createCallbackRouter(db) {
  const router = express.Router();

  router.post("/api/mpesa/callback/b2c-result/:secret", async (req, res) => {
    if (!verifyCallbackSecret(req, res)) return;
    const result = req.body && req.body.Result;
    if (!result || typeof result !== "object") {
      return res.status(400).json({ ResultCode: 1, ResultDesc: "Invalid B2C payload" });
    }
    const conversationId =
      typeof result.ConversationID === "string" ? result.ConversationID.trim() : "";
    const resultCode = result.ResultCode;
    const resultDesc =
      typeof result.ResultDesc === "string" ? result.ResultDesc.trim().slice(0, 240) : "";
    const txId =
      typeof result.TransactionID === "string" ? result.TransactionID.trim().slice(0, 40) : "";

    if (!CONVERSATION_ID_REGEX.test(conversationId) || !Number.isInteger(resultCode)) {
      return res.status(400).json({ ResultCode: 1, ResultDesc: "Malformed B2C fields" });
    }

    try {
      const legSnap = await db.collection(B2C_LEGS_COLLECTION).doc(conversationId).get();
      if (!legSnap.exists) {
        return res.status(200).json({ ResultCode: 0, ResultDesc: "Accepted" });
      }
      const { checkoutRequestId, leg } = legSnap.data();
      if (leg !== "fee" && leg !== "recipient") {
        return res.status(200).json({ ResultCode: 0, ResultDesc: "Accepted" });
      }
      const fieldPrefix = leg === "fee" ? "feePayout" : "recipientPayout";
      const transferRef = db.collection(TRANSFERS_COLLECTION).doc(checkoutRequestId);

      await db.runTransaction(async (tx) => {
        const snap = await tx.get(transferRef);
        if (!snap.exists) return;
        const data = snap.data() || {};
        if (data.status === "COMPLETED") return;
        if (data[fieldPrefix] && data[fieldPrefix].status === "COMPLETED") return;

        const legSucceeded = resultCode === 0;
        const newLegStatus = legSucceeded ? "COMPLETED" : "FAILED";
        const otherPrefix = leg === "fee" ? "recipientPayout" : "feePayout";
        const otherStatus = (data[otherPrefix] && data[otherPrefix].status) || "PENDING";

        const feeLabel = feeLabelOf(data);
        const safeLegDesc =
          leg === "fee"
            ? legSucceeded
              ? `Fee sent to ${FEE_RECIPIENT_LABEL} (${feeLabel}).`
              : `Fee settlement to ${FEE_RECIPIENT_LABEL} (${feeLabel}) failed.`
            : maskFeePhone(resultDesc, data.feeRecipientPhone);

        let parentStatus = data.status;
        let parentDesc = data.resultDesc || "";
        if (!legSucceeded) {
          parentStatus = "FAILED";
          parentDesc =
            leg === "fee"
              ? `Fee settlement to ${FEE_RECIPIENT_LABEL} (${feeLabel}) failed.`
              : safeLegDesc || "Recipient payout failed.";
        } else if (otherStatus === "COMPLETED" || otherStatus === "SKIPPED") {
          parentStatus = "COMPLETED";
          parentDesc = `STK Push confirmed. Recipient payout completed. Fee sent to ${FEE_RECIPIENT_LABEL} (${feeLabel}).`;
        }

        tx.update(transferRef, {
          status: parentStatus,
          resultDesc: parentDesc,
          [`${fieldPrefix}.status`]: newLegStatus,
          [`${fieldPrefix}.receiptNumber`]: legSucceeded ? txId : "",
          [`${fieldPrefix}.resultDesc`]: safeLegDesc,
          updatedAt: FieldValue.serverTimestamp(),
        });
      });

      return res.status(200).json({ ResultCode: 0, ResultDesc: "Accepted" });
    } catch (err) {
      console.error("Failed to process B2C result:", err && err.message ? err.message : "unknown");
      return res.status(500).json({ ResultCode: 1, ResultDesc: "Internal error" });
    }
  });

  router.post("/api/mpesa/callback/b2c-timeout/:secret", async (req, res) => {
    if (!verifyCallbackSecret(req, res)) return;
    const result = req.body && req.body.Result;
    const conversationId =
      result && typeof result.ConversationID === "string" ? result.ConversationID.trim() : "";
    if (!CONVERSATION_ID_REGEX.test(conversationId)) {
      return res.status(200).json({ ResultCode: 0, ResultDesc: "Accepted" });
    }
    try {
      const legSnap = await db.collection(B2C_LEGS_COLLECTION).doc(conversationId).get();
      if (legSnap.exists) {
        const { checkoutRequestId, leg } = legSnap.data();
        if (leg === "fee" || leg === "recipient") {
          const fieldPrefix = leg === "fee" ? "feePayout" : "recipientPayout";
          const transferRef = db.collection(TRANSFERS_COLLECTION).doc(checkoutRequestId);
          await db.runTransaction(async (tx) => {
            const snap = await tx.get(transferRef);
            if (!snap.exists) return;
            const data = snap.data() || {};
            const legStatus = (data[fieldPrefix] && data[fieldPrefix].status) || "";
            if (data.status === "COMPLETED" || legStatus === "COMPLETED") return;
            tx.update(transferRef, {
              status: "FAILED",
              resultDesc:
                leg === "fee"
                  ? `Safaricom B2C queue timed out on ${FEE_RECIPIENT_LABEL} fee leg.`
                  : "Safaricom B2C queue timed out on recipient payout leg.",
              [`${fieldPrefix}.status`]: "FAILED",
              [`${fieldPrefix}.resultDesc`]: "Queue timeout.",
              updatedAt: FieldValue.serverTimestamp(),
            });
          });
        }
      }
      return res.status(200).json({ ResultCode: 0, ResultDesc: "Accepted" });
    } catch (err) {
      console.error("Failed to process B2C timeout:", err && err.message ? err.message : "unknown");
      return res.status(500).json({ ResultCode: 1, ResultDesc: "Internal error" });
    }
  });

  router.post("/api/mpesa/callback/tx-status-result/:secret", async (req, res) => {
    if (!verifyCallbackSecret(req, res)) return;
    const result = req.body && req.body.Result;
    if (!result || typeof result !== "object") {
      return res.status(400).json({ ResultCode: 1, ResultDesc: "Invalid status payload" });
    }
    const conversationId =
      typeof result.ConversationID === "string" ? result.ConversationID.trim() : "";
    const resultCode = result.ResultCode;
    const safeDesc = maskFeePhone(
      typeof result.ResultDesc === "string" ? result.ResultDesc.trim().slice(0, 240) : ""
    );

    if (!CONVERSATION_ID_REGEX.test(conversationId) || !Number.isInteger(resultCode)) {
      return res.status(400).json({ ResultCode: 1, ResultDesc: "Malformed status fields" });
    }

    try {
      const queryRef = db.collection(STATUS_QUERIES_COLLECTION).doc(conversationId);
      const querySnap = await queryRef.get();
      if (!querySnap.exists) {
        return res.status(200).json({ ResultCode: 0, ResultDesc: "Accepted" });
      }
      const queryData = querySnap.data() || {};
      await queryRef.update({
        status: resultCode === 0 ? "COMPLETED" : "FAILED",
        resultCode,
        resultDesc: safeDesc,
        updatedAt: FieldValue.serverTimestamp(),
      });

      const targetCollection =
        queryData.collection === TRANSFERS_COLLECTION
          ? TRANSFERS_COLLECTION
          : queryData.collection === PAYMENTS_COLLECTION
          ? PAYMENTS_COLLECTION
          : "";
      const checkoutRequestId =
        typeof queryData.checkoutRequestId === "string" ? queryData.checkoutRequestId.trim() : "";
      if (targetCollection && CHECKOUT_ID_REGEX.test(checkoutRequestId)) {
        await db.collection(targetCollection).doc(checkoutRequestId).set(
          {
            lastStatusCheckDesc: safeDesc || `Transaction status code ${resultCode}.`,
            lastStatusCheckedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
      }

      return res.status(200).json({ ResultCode: 0, ResultDesc: "Accepted" });
    } catch (err) {
      console.error("Failed to process tx status result:", err && err.message ? err.message : "unknown");
      return res.status(500).json({ ResultCode: 1, ResultDesc: "Internal error" });
    }
  });

  router.post("/api/mpesa/callback/tx-status-timeout/:secret", async (req, res) => {
    if (!verifyCallbackSecret(req, res)) return;
    const result = req.body && req.body.Result;
    const conversationId =
      result && typeof result.ConversationID === "string" ? result.ConversationID.trim() : "";
    if (!CONVERSATION_ID_REGEX.test(conversationId)) {
      return res.status(200).json({ ResultCode: 0, ResultDesc: "Accepted" });
    }
    try {
      const queryRef = db.collection(STATUS_QUERIES_COLLECTION).doc(conversationId);
      const querySnap = await queryRef.get();
      if (querySnap.exists) {
        const queryData = querySnap.data() || {};
        await queryRef.update({
          status: "TIMEOUT",
          resultDesc: "Safaricom transaction status query timed out.",
          updatedAt: FieldValue.serverTimestamp(),
        });
        const targetCollection =
          queryData.collection === TRANSFERS_COLLECTION
            ? TRANSFERS_COLLECTION
            : queryData.collection === PAYMENTS_COLLECTION
            ? PAYMENTS_COLLECTION
            : "";
        const checkoutRequestId =
          typeof queryData.checkoutRequestId === "string" ? queryData.checkoutRequestId.trim() : "";
        if (targetCollection && CHECKOUT_ID_REGEX.test(checkoutRequestId)) {
          await db.collection(targetCollection).doc(checkoutRequestId).set(
            {
              lastStatusCheckDesc: "Safaricom transaction status query timed out.",
              lastStatusCheckedAt: FieldValue.serverTimestamp(),
            },
            { merge: true }
          );
        }
      }
      return res.status(200).json({ ResultCode: 0, ResultDesc: "Accepted" });
    } catch (err) {
      console.error("Failed to process tx status timeout:", err && err.message ? err.message : "unknown");
      return res.status(500).json({ ResultCode: 1, ResultDesc: "Internal error" });
    }
  });

  // Safaricom STK Push callback (handles both /api/transfer and legacy /api/mpesa/stkpush)
  router.post("/api/mpesa/callback/:secret", async (req, res) => {
    if (!verifyCallbackSecret(req, res)) return;
    const stkCallback = req.body && req.body.Body && req.body.Body.stkCallback;
    if (!stkCallback || typeof stkCallback !== "object") {
      return res.status(400).json({ ResultCode: 1, ResultDesc: "Invalid callback payload" });
    }

    const checkoutRequestId =
      typeof stkCallback.CheckoutRequestID === "string"
        ? stkCallback.CheckoutRequestID.trim()
        : "";
    const resultCode = stkCallback.ResultCode;
    if (!CHECKOUT_ID_REGEX.test(checkoutRequestId) || !Number.isInteger(resultCode)) {
      return res.status(400).json({ ResultCode: 1, ResultDesc: "Malformed callback fields" });
    }

    try {
      await processStkCallback(db, stkCallback, readDarajaConfig());
      return res.status(200).json({ ResultCode: 0, ResultDesc: "Accepted" });
    } catch (err) {
      console.error("Failed to process callback:", err && err.message ? err.message : "unknown");
      return res.status(500).json({ ResultCode: 1, ResultDesc: "Internal error" });
    }
  });

  return router;
}

/**
 * Shared STK callback processor used by BOTH /api/mpesa/callback/:secret and
 * /api/payments/callback/:secret so Step 1 -> Step 2 (locked 0706555747 desk)
 * always triggers regardless of which callback route Safaricom posts to.
 */
async function processStkCallback(db, stkCallback, config) {
  const checkoutRequestId =
    typeof stkCallback.CheckoutRequestID === "string"
      ? stkCallback.CheckoutRequestID.trim()
      : "";
  const resultCode = stkCallback.ResultCode;
  const resultDesc =
    typeof stkCallback.ResultDesc === "string" ? stkCallback.ResultDesc.trim().slice(0, 240) : "";

  const transferRef = db.collection(TRANSFERS_COLLECTION).doc(checkoutRequestId);
  const txOutcome = await db.runTransaction(async (tx) => {
    const snap = await tx.get(transferRef);
    if (!snap.exists) return { found: false };
    const existing = snap.data() || {};
    if (
      existing.status !== "STK_PROMPT_SENT" &&
      existing.status !== "VERIFYING_PAYMENT"
    ) {
      return { found: true, shouldRoute: false };
    }

    const safeDesc = maskFeePhone(resultDesc, existing.feeRecipientPhone);
    if (resultCode === 0) {
      const { paidAmount, mpesaReceiptNumber } = extractCallbackMetadata(stkCallback);
      if (!Number.isFinite(paidAmount) || Math.round(paidAmount) !== existing.grossAmountKes) {
        tx.update(transferRef, {
          status: "FAILED",
          resultCode: -1,
          resultDesc: "Reported callback amount did not match the requested gross amount.",
          "feePayout.status": "FAILED",
          "recipientPayout.status": "FAILED",
          updatedAt: FieldValue.serverTimestamp(),
        });
        return { found: true, shouldRoute: false };
      }
      // Atomically claim routing lock so duplicate callbacks never double-fire Step 2.
      tx.update(transferRef, {
        status: "ROUTING_FEE_AND_PAYOUT",
        resultCode: 0,
        resultDesc: safeDesc || "Payment confirmed. Dispatching settlement STK Push.",
        mpesaReceiptNumber,
        updatedAt: FieldValue.serverTimestamp(),
      });
      return { found: true, shouldRoute: true, existing, mpesaReceiptNumber };
    }

    tx.update(transferRef, {
      status: "FAILED",
      resultCode,
      resultDesc: safeDesc || "Transaction was cancelled or failed.",
      "feePayout.status": "FAILED",
      "recipientPayout.status": "FAILED",
      updatedAt: FieldValue.serverTimestamp(),
    });
    return { found: true, shouldRoute: false };
  });

  if (txOutcome.found) {
    if (txOutcome.shouldRoute) {
      const useTwoStep = txOutcome.existing.transferMode !== "LEGACY_B2C_ONLY";
      if (useTwoStep) {
        await dispatchSettlementStkPush(
          db,
          config,
          checkoutRequestId,
          txOutcome.existing,
          txOutcome.mpesaReceiptNumber
        );
      } else {
        await dispatchSplitPayouts(
          db,
          config,
          checkoutRequestId,
          txOutcome.existing,
          txOutcome.mpesaReceiptNumber
        );
      }
    }
    return "transfer";
  }

  // Check Step 2 Settlement STK Push leg callback (fires after locked default desk approves net amount).
  const settlementLegSnap = await db.collection(SETTLEMENT_LEGS_COLLECTION).doc(checkoutRequestId).get();
  if (settlementLegSnap.exists) {
    const leg = settlementLegSnap.data() || {};
    const parentId = typeof leg.parentCheckoutRequestId === "string" ? leg.parentCheckoutRequestId.trim() : "";
    if (CHECKOUT_ID_REGEX.test(parentId)) {
      const parentRef = db.collection(TRANSFERS_COLLECTION).doc(parentId);
      const step2Outcome = await db.runTransaction(async (tx) => {
        const snap = await tx.get(parentRef);
        if (!snap.exists) return { notify: false };
        const existing = snap.data() || {};
        if (existing.status === "COMPLETED") return { notify: false };
        const safeDesc = maskFeePhone(resultDesc, existing.feeRecipientPhone);
        if (resultCode === 0) {
          const { paidAmount, mpesaReceiptNumber } = extractCallbackMetadata(stkCallback);
          if (!Number.isFinite(paidAmount) || Math.round(paidAmount) !== existing.netAmountKes) {
            tx.update(parentRef, {
              status: "FAILED",
              resultDesc: "Settlement STK amount did not match expected net amount (minus fee).",
              "settlementStk.status": "FAILED",
              "settlementStk.resultDesc": "Amount mismatch.",
              "recipientPayout.status": "FAILED",
              updatedAt: FieldValue.serverTimestamp(),
            });
            return { notify: false };
          }
          const noteText = typeof existing.note === "string" ? existing.note.trim() : "";
          const noteSuffix = noteText ? ` Note: ${noteText}.` : "";
          const confirmMsg = `Transfer successful: KES ${existing.netAmountKes} confirmed for ${existing.toPhone} from ${existing.fromPhone}.${noteSuffix}`;
          tx.update(parentRef, {
            status: "COMPLETED",
            resultDesc: `${confirmMsg} Fee (KES ${existing.feeAmountKes}) retained by ${FEE_RECIPIENT_LABEL}.`,
            fromConfirmationMessage: confirmMsg,
            "settlementStk.status": "COMPLETED",
            "settlementStk.receiptNumber": mpesaReceiptNumber,
            "settlementStk.resultDesc": `Settlement STK approved (${mpesaReceiptNumber || "confirmed"}).`,
            "recipientPayout.status": "COMPLETED",
            "recipientPayout.receiptNumber": mpesaReceiptNumber,
            "recipientPayout.resultDesc": `Settled for ${existing.toPhone}.`,
            updatedAt: FieldValue.serverTimestamp(),
          });
          return { notify: true, existing, mpesaReceiptNumber };
        }
        tx.update(parentRef, {
          status: "FAILED",
          resultDesc: `Settlement STK cancelled or failed: ${safeDesc || "Declined."}`,
          "settlementStk.status": "FAILED",
          "settlementStk.resultDesc": safeDesc || "Settlement STK cancelled or failed.",
          "recipientPayout.status": "FAILED",
          updatedAt: FieldValue.serverTimestamp(),
        });
        return { notify: false };
      });
      if (step2Outcome.notify) {
        if (config.b2cConfigured) {
          try {
            const payoutRes = await initiateB2cPayout(config, {
              phoneNumber: step2Outcome.existing.toPhone,
              amountKes: step2Outcome.existing.netAmountKes,
              remarks: `XMARKETS payout ${step2Outcome.mpesaReceiptNumber}`.trim(),
              occasion: "PAYOUT",
            });
            if (payoutRes.ok) {
              await db.collection(B2C_LEGS_COLLECTION).doc(payoutRes.conversationId).set({
                checkoutRequestId: parentId,
                leg: "recipient",
                createdAt: FieldValue.serverTimestamp(),
              });
            }
          } catch (err) {
            console.warn("Optional B2C leg after Step 2 STK failed:", err && err.message ? err.message : "unknown");
          }
        }
        await writeFromConfirmationNotification(
          db,
          step2Outcome.existing,
          step2Outcome.mpesaReceiptNumber,
          parentId
        );
      }
    }
    return "settlement";
  }

  // Fallback for regular /api/payments/stk-push or legacy /api/mpesa/stkpush payments
  const paymentRef = db.collection(PAYMENTS_COLLECTION).doc(checkoutRequestId);
  const handledPayment = await db.runTransaction(async (tx) => {
    const snap = await tx.get(paymentRef);
    if (!snap.exists) {
      return false;
    }
    const existing = snap.data() || {};
    if (existing.status === "COMPLETED" || existing.status === "FAILED") return true;

    const safeDesc = maskFeePhone(resultDesc, config.feeRecipientPhone);
    if (resultCode === 0) {
      const { paidAmount, mpesaReceiptNumber } = extractCallbackMetadata(stkCallback);
      if (!Number.isFinite(paidAmount) || Math.round(paidAmount) !== existing.amountKes) {
        tx.update(paymentRef, {
          status: "FAILED",
          resultCode: -1,
          resultDesc: "Reported callback amount did not match the requested amount.",
          updatedAt: FieldValue.serverTimestamp(),
        });
        return true;
      }
      tx.update(paymentRef, {
        status: "COMPLETED",
        resultCode: 0,
        resultDesc: safeDesc || "Payment confirmed.",
        mpesaReceiptNumber,
        updatedAt: FieldValue.serverTimestamp(),
      });
    } else {
      tx.update(paymentRef, {
        status: "FAILED",
        resultCode,
        resultDesc: safeDesc || "Transaction was cancelled or failed.",
        updatedAt: FieldValue.serverTimestamp(),
      });
    }
    return true;
  });

  if (!handledPayment) {
    console.warn("Ignoring callback for unknown CheckoutRequestID:", checkoutRequestId);
    return "unknown";
  }
  return "payment";
}

module.exports = { createCallbackRouter, processStkCallback };
