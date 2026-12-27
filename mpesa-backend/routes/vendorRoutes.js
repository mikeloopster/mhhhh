"use strict";

const express = require("express");
const { ADMIN_EMAIL, readDarajaConfig } = require("../config");
const { getDarajaAccessTokenWithExpiry } = require("../darajaClient");
const { checkRateLimit } = require("../middleware/auth");

function requireAdmin(req, res, next) {
  if (
    !req.user ||
    req.user.emailVerified !== true ||
    typeof req.user.email !== "string" ||
    req.user.email.toLowerCase() !== ADMIN_EMAIL
  ) {
    return res.status(403).json({
      error: "Only the verified XMARKETS admin account can view server readiness details.",
    });
  }
  return next();
}

function createVendorRouter(requireFirebaseAuth) {
  const router = express.Router();

  // Public non-secret service status alias (mirrors /health + non-secret routing metadata).
  router.get("/api/status", (req, res) => {
    if (!res.getHeader("Access-Control-Allow-Origin") && !req.headers.authorization) {
      res.setHeader("Access-Control-Allow-Origin", "*");
    }
    const cfg = readDarajaConfig();
    const configured = Boolean(cfg.consumerKey && cfg.consumerSecret);
    const stkConfigured = cfg.missingOrInvalid.length === 0;
    return res.status(200).json({
      status: "ok",
      ok: true,
      env: cfg.environment,
      environment: cfg.environment,
      configured,
      stkConfigured,
      b2cConfigured: cfg.b2cConfigured,
      source: configured ? "env" : "none",
      shortCode: cfg.shortCode,
      partyB: cfg.partyB,
      transactionType: cfg.transactionType,
    });
  });

  // Status visible to any signed-in user (never exposes any secret or fee phone).
  router.get("/api/vendor/status", requireFirebaseAuth, (_req, res) => {
    const cfg = readDarajaConfig();
    const configured = Boolean(cfg.consumerKey && cfg.consumerSecret);
    const stkConfigured = cfg.missingOrInvalid.length === 0;
    return res.status(200).json({
      configured,
      stkConfigured,
      b2cConfigured: cfg.b2cConfigured,
      source: configured ? "env" : "none",
      environment: cfg.environment,
      shortCode: cfg.shortCode,
      partyB: cfg.partyB,
      transactionType: cfg.transactionType,
    });
  });

  // Admin-only read-only checklist of server environment variables (never returns secret strings).
  function sendAdminReadiness(_req, res) {
    const cfg = readDarajaConfig();
    return res.status(200).json({
      environment: cfg.environment,
      env: cfg.environment,
      shortCode: cfg.shortCode,
      partyB: cfg.partyB,
      transactionType: cfg.transactionType,
      stkConfigured: cfg.missingOrInvalid.length === 0,
      b2cConfigured: cfg.b2cConfigured,
      checks: cfg.readinessChecks,
      missingCount: cfg.missingOrInvalid.length,
    });
  }
  router.get("/api/vendor/readiness", requireFirebaseAuth, requireAdmin, sendAdminReadiness);
  router.get("/api/admin/overview", requireFirebaseAuth, requireAdmin, sendAdminReadiness);

  // One-tap server-side bearer key refresh for Vendor Path users.
  // Never returns raw Daraja OAuth tokens or underlying access keys.
  async function handleGenerateBearerToken(req, res) {
    if (!checkRateLimit(`vendor_token:${req.user.uid}`)) {
      return res.status(429).json({
        error: "Too many bearer key requests. Please wait a minute and try again.",
      });
    }
    try {
      const cfg = readDarajaConfig();
      if (!cfg.consumerKey || !cfg.consumerSecret || !cfg.endpoints) {
        return res.status(503).json({
          error: "Server Daraja environment variables have not been configured yet.",
        });
      }
      const { token, expiresInSec } = await getDarajaAccessTokenWithExpiry(cfg, {
        forceRefresh: true,
      });
      const suffix = token.length >= 4 ? token.slice(-4) : "****";
      return res.status(200).json({
        ready: true,
        environment: cfg.environment,
        expiresInSec,
        tokenPreview: `••••${suffix}`,
      });
    } catch (err) {
      console.error("Failed to generate vendor token:", err && err.message ? err.message : "unknown");
      return res.status(502).json({
        error: "Could not generate bearer key from Safaricom. Verify the server Daraja keys.",
      });
    }
  }
  router.post("/api/vendor/token", requireFirebaseAuth, handleGenerateBearerToken);
  router.post("/api/admin/daraja-token", requireFirebaseAuth, handleGenerateBearerToken);

  return router;
}

module.exports = { createVendorRouter };
