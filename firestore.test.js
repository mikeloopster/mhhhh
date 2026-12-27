const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot read or write any XMARKETS collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection(`users/${ALICE_UID}/conversions`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/api_runs`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/market_notes`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/daraja_profiles`).get());

  await assertFails(
    unauthDb.collection(`users/${ALICE_UID}/conversions`).doc("conv_1").set({
      userId: ALICE_UID,
      usdAmount: 10.0,
      feePercent: 2.0,
      feeUsd: 0.2,
      netUsd: 9.8,
      rateKes: 129.5,
      kesAmount: 1269.1,
      sourceLabel: "Atherax Pay",
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Owner can create, list, update, and delete ConversionRecord; cross-user and ghost fields rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  // Valid create (no @DocumentId `id` field)
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/conversions`).doc("conv_1").set({
      userId: ALICE_UID,
      usdAmount: 100.0,
      feePercent: 2.0,
      feeUsd: 2.0,
      netUsd: 98.0,
      rateKes: 129.5,
      kesAmount: 12691.0,
      sourceLabel: "Atherax Pay",
      createdAt: created,
      updatedAt: created,
    })
  );

  // List own conversions succeeds
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/conversions`).get());

  // Partial update preserving createdAt succeeds
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/conversions`).doc("conv_1").update({
      sourceLabel: "Google Search Rate",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user read & write rejected
  await assertFails(bobDb.collection(`users/${ALICE_UID}/conversions`).doc("conv_1").get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/conversions`).get());
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/conversions`).doc("conv_1").update({
      sourceLabel: "Hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Ghost `id` field rejected
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/conversions`).doc("conv_2").set({
      id: "conv_2",
      userId: ALICE_UID,
      usdAmount: 10.0,
      feePercent: 2.0,
      feeUsd: 0.2,
      netUsd: 9.8,
      rateKes: 129.5,
      kesAmount: 1269.1,
      sourceLabel: "Atherax Pay",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Below $0.10 minimum rejected
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/conversions`).doc("conv_3").set({
      userId: ALICE_UID,
      usdAmount: 0.05,
      feePercent: 2.0,
      feeUsd: 0.001,
      netUsd: 0.049,
      rateKes: 129.5,
      kesAmount: 6.34,
      sourceLabel: "Atherax Pay",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Tampered future timestamp rejected
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/conversions`).doc("conv_4").set({
      userId: ALICE_UID,
      usdAmount: 10.0,
      feePercent: 2.0,
      feeUsd: 0.2,
      netUsd: 9.8,
      rateKes: 129.5,
      kesAmount: 1269.1,
      sourceLabel: "Atherax Pay",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/conversions`).doc("conv_1").delete());
});

test("Owner can create and list ApiRunRecord, MarketNote, and DarajaProfile", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/api_runs`).doc("run_1").set({
      userId: ALICE_UID,
      endpointName: "Initiate a Lipa na M-Pesa Online Payment",
      category: "M-Pesa Core",
      httpMethod: "POST",
      url: "https://sandbox.safaricom.co.ke/mpesa/stkpush/v1/processrequest",
      requestPayload: "{\"Amount\": 1}",
      responsePayload: "{\"ResponseCode\": \"0\"}",
      statusCode: 200,
      latencyMs: 320,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Invalid HTTP method rejected
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/api_runs`).doc("run_bad").set({
      userId: ALICE_UID,
      endpointName: "Bad Method",
      category: "M-Pesa Core",
      httpMethod: "DELETE",
      url: "https://sandbox.safaricom.co.ke/test",
      requestPayload: "{}",
      responsePayload: "{}",
      statusCode: 200,
      latencyMs: 100,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/market_notes`).doc("note_1").set({
      userId: ALICE_UID,
      query: "Live USD/KES exchange rate",
      summary: "USD/KES is trading around 129.50 KES.",
      sources: ["centralbank.go.ke | https://www.centralbank.go.ke"],
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/daraja_profiles`).doc("default").set({
      userId: ALICE_UID,
      shortCode: "174379",
      testMsisdn: "254708374149",
      callbackUrl: "https://mydomain.com/path",
      vpnGroup: "1-555162310488_VPN",
      defaultRateKes: 129.5,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Cross-user isolation on all 3 collections
  await assertFails(bobDb.collection(`users/${ALICE_UID}/api_runs`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/market_notes`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/daraja_profiles`).doc("default").get());
});

test("DarajaProfile backendUrl enforces public HTTPS URL and preserves legacy updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const profileRef = aliceDb.collection(`users/${ALICE_UID}/daraja_profiles`).doc("default");

  // Legacy doc without backendUrl can still be created
  await assertSucceeds(
    profileRef.set({
      userId: ALICE_UID,
      shortCode: "174379",
      testMsisdn: "254708374149",
      callbackUrl: "https://mydomain.com/path",
      vpnGroup: "1-555162310488_VPN",
      defaultRateKes: 129.5,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid partial update adding a public HTTPS backendUrl succeeds
  await assertSucceeds(
    profileRef.update({
      backendUrl: "https://xmarkets-mpesa-abc123.a.run.app",
      updatedAt: new Date(Date.now() - 3000),
    })
  );

  // Clearing backendUrl back to empty string (sandbox mode) succeeds
  await assertSucceeds(
    profileRef.update({
      backendUrl: "",
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Plaintext HTTP, localhost, private IP, query strings, and oversized URLs fail
  await assertFails(
    profileRef.update({
      backendUrl: "http://xmarkets-mpesa.example.com",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    profileRef.update({
      backendUrl: "https://localhost:8443",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    profileRef.update({
      backendUrl: "https://192.168.1.10",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    profileRef.update({
      backendUrl: "https://172.16.0.5/pay",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    profileRef.update({
      backendUrl: "https://xmarkets-mpesa.example.com?token=abc",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    profileRef.update({
      backendUrl: "https://xmarkets.example.com/" + "a".repeat(280),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Create with explicit backendUrl mirroring Kotlin repository succeeds
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/daraja_profiles`).doc("live_test").set({
      userId: ALICE_UID,
      shortCode: "174379",
      testMsisdn: "254708374149",
      callbackUrl: "https://mydomain.com/path",
      vpnGroup: "1-555162310488_VPN",
      defaultRateKes: 129.5,
      backendUrl: "https://pay.xmarkets.example.com",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Server-only mpesa_payments collection cannot be read or forged by clients
  await assertFails(aliceDb.collection("mpesa_payments").get());
  await assertFails(
    aliceDb.collection("mpesa_payments").doc("ws_CO_123456").set({
      userId: ALICE_UID,
      status: "COMPLETED",
      amountKes: 100,
    })
  );
});

test("SimulatedTransfer receipts allow only SIMULATED owner creates and block live/tampered writes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);
  const baseTransfer = {
    userId: ALICE_UID,
    mode: "SIMULATED",
    checkoutRequestId: "SIM_CO_12345678",
    fromPhone: "254712345678",
    toPhone: "254798765432",
    feeRecipient: "XMARKETS",
    grossAmountKes: 1020,
    feeAmountKes: 20,
    netAmountKes: 1000,
    status: "COMPLETED",
    mpesaReceiptNumber: "SIM1234567",
    resultDesc: "Simulated ResultCode 0 callback.",
    feePayoutStatus: "COMPLETED",
    recipientPayoutStatus: "COMPLETED",
    createdAt: now,
    updatedAt: now,
  };

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/transfers`).doc("tr_1").set(baseTransfer)
  );
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/transfers`).get());

  // Cross-user isolation
  await assertFails(bobDb.collection(`users/${ALICE_UID}/transfers`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/transfers`).doc("tr_1").delete());

  // Immutable receipts (updates forbidden)
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/transfers`).doc("tr_1").update({
      status: "FAILED",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Forged LIVE mode rejected
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/transfers`).doc("tr_live").set({
      ...baseTransfer,
      mode: "LIVE",
    })
  );

  // Non-XMARKETS feeRecipient rejected
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/transfers`).doc("tr_fee_label").set({
      ...baseTransfer,
      feeRecipient: "254700000000",
    })
  );

  // Mismatched split sum rejected
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/transfers`).doc("tr_math").set({
      ...baseTransfer,
      feeAmountKes: 10,
      netAmountKes: 1000,
    })
  );

  // Invalid phone rejected
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/transfers`).doc("tr_phone").set({
      ...baseTransfer,
      toPhone: "0712345678",
    })
  );

  // Exceeding tiered 5% max send cap (238,095) rejected
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/transfers`).doc("tr_over_cap").set({
      ...baseTransfer,
      netAmountKes: 238096,
      feeAmountKes: 0,
      grossAmountKes: 238096,
    })
  );

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/transfers`).doc("tr_1").delete());

  // Server-only live collections are strictly denied to clients
  await assertFails(aliceDb.collection("mpesa_transfers").get());
  await assertFails(aliceDb.collection("mpesa_b2c_legs").get());
  await assertFails(aliceDb.collection("mpesa_admin_config").doc("vendor_daraja").get());
  await assertFails(
    aliceDb.collection("mpesa_transfers").doc("ws_CO_999").set({
      userId: ALICE_UID,
      status: "COMPLETED",
    })
  );
});

test("UserSecuritySettings allows owner get/create/update on settings only, blocks delete and cross-user", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);
  const ref = aliceDb.collection(`users/${ALICE_UID}/security`).doc("settings");
  const validDoc = {
    userId: ALICE_UID,
    pinHash: "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    pinSalt: "BBBBBBBBBBBBBBBBBBBBBB==",
    pinIterations: 100000,
    appPath: "UNSET",
    createdAt: now,
    updatedAt: now,
  };

  await assertSucceeds(ref.set(validDoc));
  await assertSucceeds(ref.get());

  // Update appPath succeeds
  await assertSucceeds(
    ref.update({
      appPath: "VENDOR",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Invalid appPath and weak iterations fail
  await assertFails(ref.update({ appPath: "ADMIN", updatedAt: new Date(Date.now() - 400) }));
  await assertFails(ref.update({ pinIterations: 1000, updatedAt: new Date(Date.now() - 400) }));

  // Wrong docId, delete, and cross-user access fail
  await assertFails(aliceDb.collection(`users/${ALICE_UID}/security`).doc("other").set(validDoc));
  await assertFails(ref.delete());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/security`).doc("settings").get());
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/security`).doc("settings").update({
      appPath: "DEVELOPER",
      updatedAt: new Date(Date.now() - 200),
    })
  );
});

test("app_config/vendor_public is readable by signed-in users and writable only by verified admin email", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const unverifiedAdminDb = testEnv.authenticatedContext("admin_unverified", {
    email: "evansonmarechu@gmail.com",
    email_verified: false,
  }).firestore();
  const adminDb = testEnv.authenticatedContext("admin_verified", {
    email: "evansonmarechu@gmail.com",
    email_verified: true,
  }).firestore();
  const now = new Date(Date.now() - 1000);

  // Non-admin & unverified admin cannot write
  await assertFails(
    aliceDb.collection("app_config").doc("vendor_public").set({
      vendorBackendUrl: "https://vendor.x-markets.co.ke",
      updatedAt: now,
    })
  );
  await assertFails(
    unverifiedAdminDb.collection("app_config").doc("vendor_public").set({
      vendorBackendUrl: "https://vendor.x-markets.co.ke",
      updatedAt: now,
    })
  );

  // Verified admin can write valid public HTTPS URL + defaultCallbackUrl
  await assertSucceeds(
    adminDb.collection("app_config").doc("vendor_public").set({
      vendorBackendUrl: "https://vendor.x-markets.co.ke",
      defaultCallbackUrl: "https://vendor.x-markets.co.ke/api/mpesa/callback",
      updatedAt: now,
    })
  );

  // Verified admin cannot write private/HTTP URLs or ghost fields
  await assertFails(
    adminDb.collection("app_config").doc("vendor_public").set({
      vendorBackendUrl: "http://vendor.x-markets.co.ke",
      updatedAt: now,
    })
  );
  await assertFails(
    adminDb.collection("app_config").doc("vendor_public").set({
      vendorBackendUrl: "https://vendor.x-markets.co.ke",
      defaultCallbackUrl: "http://vendor.x-markets.co.ke/api/mpesa/callback",
      updatedAt: now,
    })
  );
  await assertFails(
    adminDb.collection("app_config").doc("vendor_public").set({
      vendorBackendUrl: "https://vendor.x-markets.co.ke",
      secretKey: "leaked",
      updatedAt: now,
    })
  );

  // Signed-in non-admin can read vendor_public; unauthenticated cannot
  await assertSucceeds(aliceDb.collection("app_config").doc("vendor_public").get());
  await assertFails(unauthDb.collection("app_config").doc("vendor_public").get());

  // Even verified admin cannot read/write server-only mpesa_admin_config directly from client SDK
  await assertFails(adminDb.collection("mpesa_admin_config").doc("vendor_daraja").get());
  await assertFails(
    adminDb.collection("mpesa_admin_config").doc("vendor_daraja").set({
      data: "forged",
    })
  );
});

