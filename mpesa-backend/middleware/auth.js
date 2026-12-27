"use strict";

const crypto = require("node:crypto");

const RATE_LIMIT_WINDOW_MS = 60_000;
const RATE_LIMIT_MAX_REQUESTS = 10;
const rateLimitBuckets = new Map();

function timingSafeEqualString(left, right) {
  if (typeof left !== "string" || typeof right !== "string") return false;
  const leftBuf = Buffer.from(left, "utf8");
  const rightBuf = Buffer.from(right, "utf8");
  if (leftBuf.length !== rightBuf.length || leftBuf.length === 0) return false;
  return crypto.timingSafeEqual(leftBuf, rightBuf);
}

function checkRateLimit(uid) {
  const now = Date.now();
  const cutoff = now - RATE_LIMIT_WINDOW_MS;
  if (rateLimitBuckets.size > 5000) {
    for (const [key, timestamps] of rateLimitBuckets.entries()) {
      const recent = timestamps.filter((ts) => ts > cutoff);
      if (recent.length === 0) rateLimitBuckets.delete(key);
      else rateLimitBuckets.set(key, recent);
    }
  }
  const existing = (rateLimitBuckets.get(uid) || []).filter((ts) => ts > cutoff);
  if (existing.length >= RATE_LIMIT_MAX_REQUESTS) {
    rateLimitBuckets.set(uid, existing);
    return false;
  }
  existing.push(now);
  rateLimitBuckets.set(uid, existing);
  return true;
}

function createRequireFirebaseAuth(auth) {
  return async function requireFirebaseAuth(req, res, next) {
    const header = req.headers.authorization || "";
    if (!header.startsWith("Bearer ")) {
      return res.status(401).json({ error: "Missing Authorization bearer token." });
    }
    const idToken = header.slice("Bearer ".length).trim();
    if (!idToken || idToken.length > 8192) {
      return res.status(401).json({ error: "Invalid Authorization bearer token." });
    }
    try {
      const decoded = await auth.verifyIdToken(idToken);
      req.user = {
        uid: decoded.uid,
        email: typeof decoded.email === "string" ? decoded.email.trim().toLowerCase() : "",
        emailVerified: decoded.email_verified === true,
      };
      return next();
    } catch (err) {
      const code = err && typeof err.code === "string" ? err.code : "auth_error";
      const message = err && typeof err.message === "string" ? err.message : "";
      console.warn(`Firebase auth verification failed (${code}): ${message.slice(0, 180)}`);

      let clientError = `Invalid or expired Firebase sign-in token (${code}).`;
      if (code === "auth/id-token-expired" || code === "auth/id-token-revoked") {
        clientError = "Sign-in token expired. Please retry in the app.";
      } else if (
        /project|audience|issuer|aud|iss/i.test(message) ||
        code === "auth/argument-error"
      ) {
        clientError =
          "Sign-in token project mismatch. Set FIREBASE_PROJECT_ID=gen-lang-client-0216177962 on the backend server.";
      } else if (
        code === "app/no-app" ||
        code === "app/invalid-credential" ||
        /credential|default credentials|metadata/i.test(message)
      ) {
        clientError =
          "Backend Firebase Admin credentials missing. Set GOOGLE_APPLICATION_CREDENTIALS to the service account JSON for gen-lang-client-0216177962.";
      }

      return res.status(401).json({ error: clientError, code });
    }
  };
}

module.exports = {
  checkRateLimit,
  createRequireFirebaseAuth,
  timingSafeEqualString,
};
