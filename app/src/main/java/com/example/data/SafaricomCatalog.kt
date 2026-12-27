package com.example.data

const val DEFAULT_PRODUCTION_SHORTCODE = "6080569"
const val DEFAULT_PRODUCTION_PARTY_B = "7423034"
const val DEFAULT_TRANSACTION_TYPE = "CustomerBuyGoodsOnline"
const val DEFAULT_BACKEND_BASE_URL = "https://subtropical-chimingly-edwin.ngrok-free.dev"
const val DEFAULT_CALLBACK_URL = "$DEFAULT_BACKEND_BASE_URL/api/mpesa/callback"

enum class DarajaEnvironment(
    val wireName: String,
    val label: String,
    val host: String,
    val baseUrl: String
) {
    PRODUCTION(
        wireName = "production",
        label = "Production",
        host = "api.safaricom.co.ke",
        baseUrl = "https://api.safaricom.co.ke"
    ),
    SANDBOX(
        wireName = "sandbox",
        label = "Sandbox",
        host = "sandbox.safaricom.co.ke",
        baseUrl = "https://sandbox.safaricom.co.ke"
    )
}

enum class SafaricomCategory(val label: String) {
    ALL("All"),
    OAUTH("OAuth"),
    MPESA_CORE("M-Pesa Core"),
    RATIBA("M-Pesa Ratiba"),
    VERIFICATION("KYC & IMSI"),
    PULL_AND_IOT("Pull & IoT")
}

data class SafaricomEndpoint(
    val id: String,
    val name: String,
    val category: SafaricomCategory,
    val method: String,
    val url: String,
    val summary: String,
    val defaultPayload: String,
    val requiresIoTHeaders: Boolean = false,
    val supportsStkHelper: Boolean = false
)

fun SafaricomEndpoint.urlFor(env: DarajaEnvironment): String {
    return url.replace("https://sandbox.safaricom.co.ke", env.baseUrl)
}

object SafaricomCatalog {
    val endpoints: List<SafaricomEndpoint> = listOf(
        SafaricomEndpoint(
            id = "oauth_token",
            name = "Generate OAuth Access Token",
            category = SafaricomCategory.OAUTH,
            method = "GET",
            url = "https://sandbox.safaricom.co.ke/oauth/v1/generate?grant_type=client_credentials",
            summary = "Authenticate with Basic Auth (Consumer Key & Secret) to mint a Daraja Bearer token.",
            defaultPayload = ""
        ),
        SafaricomEndpoint(
            id = "stk_push",
            name = "Lipa na M-Pesa STK Push",
            category = SafaricomCategory.MPESA_CORE,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/mpesa/stkpush/v1/processrequest",
            summary = "Prompt customer phone with an M-Pesa PIN push checkout request.",
            defaultPayload = """
                {
                  "BusinessShortCode": "6080569",
                  "Password": "{{STK_PASSWORD}}",
                  "Timestamp": "{{TIMESTAMP}}",
                  "TransactionType": "CustomerBuyGoodsOnline",
                  "Amount": 1,
                  "PartyA": 254708374149,
                  "PartyB": 7423034,
                  "PhoneNumber": 254708374149,
                  "CallBackURL": "$DEFAULT_CALLBACK_URL",
                  "AccountReference": "XMARKETS-PAY",
                  "TransactionDesc": "Atherax Pay Settlement"
                }
            """.trimIndent(),
            supportsStkHelper = true
        ),
        SafaricomEndpoint(
            id = "stk_query",
            name = "STK Push Status Query",
            category = SafaricomCategory.MPESA_CORE,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/mpesa/stkpushquery/v1/query",
            summary = "Check status of a previously initiated Lipa na M-Pesa Online STK Push.",
            defaultPayload = """
                {
                  "BusinessShortCode": "6080569",
                  "Password": "{{STK_PASSWORD}}",
                  "Timestamp": "{{TIMESTAMP}}",
                  "CheckoutRequestID": "ws_CO_260520211133524545"
                }
            """.trimIndent(),
            supportsStkHelper = true
        ),
        SafaricomEndpoint(
            id = "c2b_register",
            name = "C2B Register Confirmation & Validation",
            category = SafaricomCategory.MPESA_CORE,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/mpesa/c2b/v1/registerurl",
            summary = "Register validation and confirmation callback URLs for C2B PayBill/Till.",
            defaultPayload = """
                {
                  "ShortCode": "600981",
                  "ResponseType": "Completed",
                  "ConfirmationURL": "https://mydomain.com/confirmation",
                  "ValidationURL": "https://mydomain.com/validation"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "c2b_simulate",
            name = "Simulate C2B Payment",
            category = SafaricomCategory.MPESA_CORE,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/mpesa/c2b/v1/simulate",
            summary = "Simulate an incoming Customer-to-Business M-Pesa payment in sandbox.",
            defaultPayload = """
                {
                  "ShortCode": "600981",
                  "CommandID": "CustomerPayBillOnline",
                  "Amount": "100",
                  "Msisdn": "254708374149",
                  "BillRefNumber": "XMK001"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "b2c_payment",
            name = "B2C Payment Request",
            category = SafaricomCategory.MPESA_CORE,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/mpesa/b2c/v1/paymentrequest",
            summary = "Send Business-to-Customer payout (Salary, BusinessPayment, PromotionPayment).",
            defaultPayload = """
                {
                  "InitiatorName": "testapi",
                  "SecurityCredential": "<encrypted_credential>",
                  "CommandID": "BusinessPayment",
                  "Amount": "100",
                  "PartyA": "600981",
                  "PartyB": "254708374149",
                  "Remarks": "XMARKETS Payout",
                  "QueueTimeOutURL": "https://mydomain.com/timeout",
                  "ResultURL": "https://mydomain.com/result",
                  "Occasion": "Settlement"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "b2pochi_payment",
            name = "B2Pochi Payment Request",
            category = SafaricomCategory.MPESA_CORE,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/mpesa/b2c/v1/paymentrequest",
            summary = "Disburse funds directly to a customer's M-Pesa Pochi wallet.",
            defaultPayload = """
                {
                  "OriginatorConversationID": "xmk-pochi-001",
                  "InitiatorName": "testapi",
                  "SecurityCredential": "<encrypted_credential>",
                  "CommandID": "BusinessPayToPochi",
                  "Amount": "100",
                  "PartyA": "600981",
                  "PartyB": "254708374149",
                  "Remarks": "Pochi disbursement",
                  "QueueTimeOutURL": "https://mydomain.com/timeout",
                  "ResultURL": "https://mydomain.com/result",
                  "Occasion": "Merchant"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "b2b_payment",
            name = "B2B Payment Request",
            category = SafaricomCategory.MPESA_CORE,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/mpesa/b2b/v1/paymentrequest",
            summary = "Transfer funds between two Safaricom M-Pesa business shortcodes.",
            defaultPayload = """
                {
                  "Initiator": "testapi",
                  "SecurityCredential": "<encrypted_credential>",
                  "CommandID": "BusinessPayBill",
                  "SenderIdentifierType": "4",
                  "RecieverIdentifierType": "4",
                  "Amount": "200",
                  "PartyA": "600981",
                  "PartyB": "600000",
                  "AccountReference": "XMK-B2B",
                  "Remarks": "B2B settlement",
                  "QueueTimeOutURL": "https://mydomain.com/timeout",
                  "ResultURL": "https://mydomain.com/result"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "account_balance",
            name = "Account Balance Query",
            category = SafaricomCategory.MPESA_CORE,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/mpesa/accountbalance/v1/query",
            summary = "Query M-Pesa PayBill or Till utility and working account balances.",
            defaultPayload = """
                {
                  "Initiator": "testapi",
                  "SecurityCredential": "<encrypted_credential>",
                  "CommandID": "AccountBalance",
                  "PartyA": "600981",
                  "IdentifierType": "4",
                  "Remarks": "Balance check",
                  "QueueTimeOutURL": "https://mydomain.com/timeout",
                  "ResultURL": "https://mydomain.com/result"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "tx_status",
            name = "Transaction Status Query",
            category = SafaricomCategory.MPESA_CORE,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/mpesa/transactionstatus/v1/query",
            summary = "Verify status of a completed or pending M-Pesa transaction.",
            defaultPayload = """
                {
                  "Initiator": "testapi",
                  "SecurityCredential": "<encrypted_credential>",
                  "CommandID": "TransactionStatusQuery",
                  "TransactionID": "OEI2AK4Q16",
                  "PartyA": "6080569",
                  "IdentifierType": "4",
                  "ResultURL": "$DEFAULT_CALLBACK_URL/tx-status-result",
                  "QueueTimeOutURL": "$DEFAULT_CALLBACK_URL/tx-status-timeout",
                  "Remarks": "Status check",
                  "Occasion": "STATUS"
                }
            """.trimIndent(),
            supportsStkHelper = false
        ),
        SafaricomEndpoint(
            id = "reversal",
            name = "Reverse M-Pesa Transaction",
            category = SafaricomCategory.MPESA_CORE,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/mpesa/reversal/v1/request",
            summary = "Initiate a reversal for a prior M-Pesa C2B or B2B transaction.",
            defaultPayload = """
                {
                  "Initiator": "testapi",
                  "SecurityCredential": "<encrypted_credential>",
                  "CommandID": "TransactionReversal",
                  "TransactionID": "OEI2AK4Q16",
                  "Amount": "100",
                  "ReceiverParty": "600981",
                  "RecieverIdentifierType": "4",
                  "ResultURL": "https://mydomain.com/result",
                  "QueueTimeOutURL": "https://mydomain.com/timeout",
                  "Remarks": "Duplicate charge",
                  "Occasion": "Reversal"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "ratiba_paybill",
            name = "M-Pesa Ratiba Standing Order (Paybill)",
            category = SafaricomCategory.RATIBA,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/standingorder/v1/createStandingOrderExternal",
            summary = "Create an automated recurring M-Pesa Ratiba PayBill standing order.",
            defaultPayload = """
                {
                  "StandingOrderName": "XMARKETS AutoSave",
                  "BusinessShortCode": "174379",
                  "CustomStoId": "STO001",
                  "TransactionType": "Standing Order Customer Pay Bill",
                  "Amount": "500",
                  "PartyA": "254708374149",
                  "ReceiverPartyIdentifierType": "4",
                  "CallBackURL": "https://mydomain.com/ratiba",
                  "AccountReference": "XMARKETS",
                  "TransactionDesc": "Monthly recurring payment",
                  "Frequency": "4",
                  "StartDate": "20261220",
                  "EndDate": "20271220"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "ratiba_till",
            name = "M-Pesa Ratiba Standing Order (Buy Goods)",
            category = SafaricomCategory.RATIBA,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/standingorder/v1/createStandingOrderExternal",
            summary = "Create an automated recurring M-Pesa Ratiba Buy Goods merchant standing order.",
            defaultPayload = """
                {
                  "StandingOrderName": "Merchant Subscription",
                  "BusinessShortCode": "300584",
                  "CustomStoId": "STO002",
                  "TransactionType": "Standing Order Customer Pay Merchant",
                  "Amount": "250",
                  "PartyA": "254708374149",
                  "ReceiverPartyIdentifierType": "2",
                  "CallBackURL": "https://mydomain.com/ratiba",
                  "AccountReference": "ATHERAX",
                  "TransactionDesc": "Merchant recurring plan",
                  "Frequency": "4",
                  "StartDate": "20261220",
                  "EndDate": "20271220"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "b2b_hakikisha",
            name = "B2B Hakikisha (Query Org Info)",
            category = SafaricomCategory.VERIFICATION,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/sfcverify/v1/query/info",
            summary = "Verify organization / PayBill / Till name before executing a B2B transfer.",
            defaultPayload = """
                {
                  "IdentifierType": "4",
                  "Identifier": "174379"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "b2c_hakikisha",
            name = "B2C Hakikisha Recipient Check",
            category = SafaricomCategory.VERIFICATION,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/mpesa/b2c/hakikisha/v1/hakikisha",
            summary = "Verify recipient MSISDN account details prior to B2C payout.",
            defaultPayload = """
                {
                  "header": {
                    "requestID": "req-hakikisha-001",
                    "timestamp": "{{TIMESTAMP}}"
                  },
                  "body": {
                    "msisdn": "254708374149",
                    "shortcode": "600981"
                  }
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "kyc_validate_id",
            name = "Mobile Number KYC Validation",
            category = SafaricomCategory.VERIFICATION,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/v1/KYC-validation/validateID",
            summary = "Validate MSISDN against national ID / passport for KYC onboarding.",
            defaultPayload = """
                {
                  "requestRefID": "kyc-ref-001",
                  "shortCode": "600981",
                  "msisdn": "254708374149",
                  "idType": "01",
                  "idNumber": "12345678"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "imsi_v1",
            name = "IMSI V1 - CheckATI",
            category = SafaricomCategory.VERIFICATION,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/imsi/v1/checkATI",
            summary = "Check subscriber IMSI status for SIM swap fraud prevention.",
            defaultPayload = """
                {
                  "customerNumber": "254708374149"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "imsi_v2_lookup",
            name = "IMSI V2 - Lookup",
            category = SafaricomCategory.VERIFICATION,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/imsi-lookup/v1/checkATI",
            summary = "Query IMSI lookup endpoint for latest SIM change telemetry.",
            defaultPayload = """
                {
                  "customerNumber": "254708374149"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "swap_check_ati",
            name = "SWAP CheckATI V2",
            category = SafaricomCategory.VERIFICATION,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/imsi/v2/checkATI",
            summary = "Check recent SIM swap activity via IMSI V2 CheckATI.",
            defaultPayload = """
                {
                  "customerNumber": "254708374149"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "age_on_network",
            name = "Age On Network",
            category = SafaricomCategory.VERIFICATION,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/registration/lookup/v1/checkATI",
            summary = "Check subscriber tenure / age on the Safaricom network.",
            defaultPayload = """
                {
                  "customerNumber": "254708374149"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "pull_register",
            name = "Pull API - Register URL",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/pulltransactions/v1/register",
            summary = "Register shortcode and nominated number for Pull Transactions API.",
            defaultPayload = """
                {
                  "ShortCode": "600981",
                  "RequestType": "Pull",
                  "NominatedNumber": "254708374149",
                  "CallBackURL": "https://mydomain.com/pull"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "pull_query",
            name = "Pull API - Query Transactions",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/pulltransactions/v1/query",
            summary = "Pull missed M-Pesa transactions within a date window.",
            defaultPayload = """
                {
                  "ShortCode": "600981",
                  "StartDate": "2026-12-01 08:00:00",
                  "EndDate": "2026-12-15 18:00:00",
                  "OffSetValue": "0"
                }
            """.trimIndent()
        ),
        SafaricomEndpoint(
            id = "iot_all_sims",
            name = "IoT All SIMs",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/simportal/v1/allsims",
            summary = "List IoT SIM cards registered under a VPN group.",
            defaultPayload = """
                {
                  "vpnGroup": ["1-555162310488_VPN"],
                  "startAtIndex": "0",
                  "pageSize": "10",
                  "username": "darajasandbox@safaricom.co.ke"
                }
            """.trimIndent(),
            requiresIoTHeaders = true
        ),
        SafaricomEndpoint(
            id = "iot_lifecycle",
            name = "IoT Query Lifecycle Status",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/simportal/v1/queryLifeCycleStatus",
            summary = "Query provisioning lifecycle state of an IoT SIM.",
            defaultPayload = """
                {
                  "msisdn": "0110100606",
                  "vpnGroup": "1-555162310488_VPN",
                  "username": "darajasandbox@safaricom.co.ke"
                }
            """.trimIndent(),
            requiresIoTHeaders = true
        ),
        SafaricomEndpoint(
            id = "iot_customer_info",
            name = "IoT Query Customer Info",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/simportal/v1/querycustomerinfo",
            summary = "Retrieve IoT subscriber account & asset details.",
            defaultPayload = """
                {
                  "msisdn": "0110100606",
                  "vpnGroup": "1-555162310488_VPN",
                  "username": "darajasandbox@safaricom.co.ke"
                }
            """.trimIndent(),
            requiresIoTHeaders = true
        ),
        SafaricomEndpoint(
            id = "iot_sim_activation",
            name = "IoT SIM Activation",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/simportal/v1/simactivation",
            summary = "Activate an IoT SIM in the specified VPN group.",
            defaultPayload = """
                {
                  "msisdn": "0110100606",
                  "vpnGroup": "1-555162310488_VPN",
                  "username": "darajasandbox@safaricom.co.ke"
                }
            """.trimIndent(),
            requiresIoTHeaders = true
        ),
        SafaricomEndpoint(
            id = "iot_activation_trends",
            name = "IoT Activation Trends",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/simportal/v1/getactivationtrends",
            summary = "Retrieve IoT SIM activation metrics over a date range.",
            defaultPayload = """
                {
                  "vpnGroup": "1-555162310488_VPN",
                  "startDate": "2026-12-01",
                  "stopDate": "2026-12-15",
                  "username": "darajasandbox@safaricom.co.ke"
                }
            """.trimIndent(),
            requiresIoTHeaders = true
        ),
        SafaricomEndpoint(
            id = "iot_rename_asset",
            name = "IoT Rename Asset",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/simportal/v1/renameasset",
            summary = "Assign a human-readable asset label to an IoT SIM.",
            defaultPayload = """
                {
                  "msisdn": "0110100606",
                  "vpnGroup": "1-555162310488_VPN",
                  "username": "darajasandbox@safaricom.co.ke",
                  "assetName": "Molo-Gateway-01"
                }
            """.trimIndent(),
            requiresIoTHeaders = true
        ),
        SafaricomEndpoint(
            id = "iot_location_info",
            name = "IoT Get Location Info",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/simportal/v1/getlocationinfo",
            summary = "Fetch cell-tower location telemetry for an IoT SIM.",
            defaultPayload = """
                {
                  "msisdn": "0110100606",
                  "vpnGroup": "1-555162310488_VPN",
                  "username": "darajasandbox@safaricom.co.ke"
                }
            """.trimIndent(),
            requiresIoTHeaders = true
        ),
        SafaricomEndpoint(
            id = "iot_suspend_sub",
            name = "IoT Suspend / Unsuspend Sub",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/simportal/v1/suspend_unsuspend_sub",
            summary = "Suspend or resume connectivity on an IoT SIM subscription.",
            defaultPayload = """
                {
                  "msisdn": "0110100606",
                  "username": "darajasandbox@safaricom.co.ke",
                  "vpnGroup": "1-555162310488_VPN",
                  "product": "IoT_Data",
                  "operation": "suspend"
                }
            """.trimIndent(),
            requiresIoTHeaders = true
        ),
        SafaricomEndpoint(
            id = "iot_get_all_messages",
            name = "IoT Get All Messages",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/simportal/v1/getallmessages?pageNo=1&pageSize=10",
            summary = "Fetch paginated IoT SMS messaging threads for a VPN group.",
            defaultPayload = """
                {
                  "vpnGroup": "1-555162310488_VPN"
                }
            """.trimIndent(),
            requiresIoTHeaders = true
        ),
        SafaricomEndpoint(
            id = "iot_search_messages",
            name = "IoT Search Messages",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/simportal/v1/searchmessages?pageNo=1&pageSize=5",
            summary = "Search IoT SMS messages by keyword.",
            defaultPayload = """
                {
                  "searchValue": "test",
                  "vpnGroup": "1-555162310488_VPN",
                  "username": "darajasandbox@safaricom.co.ke"
                }
            """.trimIndent(),
            requiresIoTHeaders = true
        ),
        SafaricomEndpoint(
            id = "iot_filter_messages",
            name = "IoT Filter Messages",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/simportal/v1/filtermessages?pageNo=1&pageSize=10",
            summary = "Filter IoT SMS messages by date window and status.",
            defaultPayload = """
                {
                  "startDate": "2026-12-01",
                  "endDate": "2026-12-15",
                  "status": "DELIVERED",
                  "vpnGroup": "1-555162310488_VPN",
                  "username": "darajasandbox@safaricom.co.ke"
                }
            """.trimIndent(),
            requiresIoTHeaders = true
        ),
        SafaricomEndpoint(
            id = "iot_send_message",
            name = "IoT Send Single Message",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/simportal/v1/sendsinglemessage",
            summary = "Send an SMS command to an IoT SIM MSISDN.",
            defaultPayload = """
                {
                  "msisdn": "0110100606",
                  "message": "STATUS?",
                  "vpnGroup": "1-555162310488_VPN",
                  "username": "darajasandbox@safaricom.co.ke"
                }
            """.trimIndent(),
            requiresIoTHeaders = true
        ),
        SafaricomEndpoint(
            id = "iot_delete_message",
            name = "IoT Delete Single Message",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/simportal/v1/deletemessage",
            summary = "Delete an IoT message by message ID.",
            defaultPayload = """
                {
                  "id": 0,
                  "vpnGroup": "1-555162310488_VPN",
                  "username": "darajasandbox@safaricom.co.ke"
                }
            """.trimIndent(),
            requiresIoTHeaders = true
        ),
        SafaricomEndpoint(
            id = "iot_delete_thread",
            name = "IoT Delete Message Thread",
            category = SafaricomCategory.PULL_AND_IOT,
            method = "POST",
            url = "https://sandbox.safaricom.co.ke/simportal/v1/deleteMessageThread",
            summary = "Delete an entire IoT SMS conversation thread for an MSISDN.",
            defaultPayload = """
                {
                  "msisdn": "0110100606",
                  "vpnGroup": "1-555162310488_VPN",
                  "username": "darajasandbox@safaricom.co.ke"
                }
            """.trimIndent(),
            requiresIoTHeaders = true
        )
    )
}
