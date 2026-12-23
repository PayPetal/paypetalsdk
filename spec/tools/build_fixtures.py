#!/usr/bin/env python3
"""Builds spec/fixtures/**.json: the shared behaviour tests every PayPetal SDK must pass.

All data is made up. Re-run after editing:  python3 spec/tools/build_fixtures.py
"""
import base64
import hashlib
import hmac
import json
import os
import shutil

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "fixtures")

APP_ID = "app_test_fixture_0001"
SECRET = "sk_test_fixture_secret_do_not_use_0001"
OLD_SECRET = "sk_test_fixture_secret_previous_0000"
NOW = "2027-01-04T10:00:00.000Z"
EXPIRE = "2027-01-11T10:00:00.000+00:00"  # NOW + 7 days
DAY = 86400

CONFIG = {"environment": "sandbox", "appId": APP_ID, "secretKey": SECRET, "now": NOW}

CUST = {
    "customerId": "cust_a1b2c3d4e5f6g7",
    "fullname": "Ada Testcustomer",
    "email": "ada@example.com",
    "phoneNumber": "+2348000000001",
    "createdAt": "2027-01-01T09:00:00.000+00:00",
}
CUST2 = {**CUST, "customerId": "cust_h8i9j0k1l2m3n4", "fullname": "Bola Testcounterparty", "email": "bola@example.com", "phoneNumber": "+2348000000002"}

files = {}


def add(group, name, fixture):
    fixture = {"name": f"{group}/{name}", **fixture}
    fixture.setdefault("config", CONFIG)
    files[f"{group}/{name}.json"] = fixture


def ok(data, status=200, headers=None):
    r = {"status": status, "body": {"status": "success", "responseCode": "00", "message": "Successful", "responseData": data}}
    if headers:
        r["headers"] = headers
    return r


def err(status, type_, code, message="Request failed.", param=None, headers=None):
    r = {
        "status": status,
        "body": {"status": "error", "responseCode": str(status), "message": message,
                 "responseData": {"type": type_, "code": code, "message": message, "param": param}},
    }
    if headers:
        r["headers"] = headers
    return r


def net(kind):
    return {"network": kind}


def login_body(app=APP_ID, secret=SECRET):
    return {"base64Hashed": base64.b64encode(f"{secret}:{app}".encode()).decode()}


def login(token="tok_fixture_1", expire=EXPIRE, response=None):
    return {
        "request": {"method": "POST", "path": "/api/auth/login", "body": login_body(), "headersAbsent": ["authorization"]},
        "response": response or ok({"accessToken": token, "expireAt": expire}),
    }


def ex(method, path, response, body=None, query=None, token="tok_fixture_1", **extra):
    req = {"method": method, "path": path}
    if query is not None:
        req["query"] = query
    if body is not None:
        req["body"] = body
    if token:
        req["headers"] = {"authorization": f"Bearer {token}"}
    req.update(extra)
    return {"request": req, "response": response}


def step(call, args, exchanges, expect, **extra):
    s = {"call": call, "args": args, "exchanges": exchanges, "expect": expect}
    s.update(extra)
    return s


PAYOUT = {
    "id": "po_fixture_0001", "reference": "order-payout-0001", "status": "AWAITING_AUTHORIZATION",
    "sourceType": "PAYOUT_WALLET", "sourceId": "pw-fixture-0001", "amount": 15000, "fee": 50, "stampDuty": 0,
    "totalDebit": 15050, "currency": "NGN",
    "destination": {"bankCode": "000013", "bankName": "Test Bank", "accountNumber": "0123456789", "accountName": "ADA TESTCUSTOMER"},
    "description": "Vendor payout", "authorizationRequired": True,
    "authorizationCodeExpiresAt": "2027-01-04T10:10:00Z", "refunded": False, "failureCode": None, "failureReason": None,
    "createdAt": "2027-01-04T10:00:00Z", "authorizedAt": None, "completedAt": None,
}
PAYOUT_CREATE = {"sourceId": "pw-fixture-0001", "amount": "15000", "bankCode": "000013", "accountNumber": "0123456789"}

TXN = {
    "transactionId": "TXNFIXTURE0001", "reference": "order-ref-000000001", "currency": "NGN", "amount": 2500, "fee": 37.5,
    "otherFee": None, "totalAmount": 2537.5, "status": "PENDING", "completed": "PENDING", "payer": None,
    "operationType": "PAYMENT", "paymentMethod": "PENDING", "paymentType": "CHECKOUT", "description": "Order 1",
    "metadata": {"orderId": "1"}, "createdAt": "2027-01-04T10:00:00.000+00:00",
}
PAY_CREATE = {"amount": "2500", "description": "Order 1", "redirectUrl": "https://shop.example.com/return"}

TC_AGREEMENT = {
    "reference": "tc-fixture-reference-01", "transactionId": "TXNFIXTURE0002", "currency": "NGN", "amount": 50000,
    "merchantChargeAmount": 0, "description": "Laptop", "payerCustomer": CUST, "receiverCustomer": CUST2,
    "status": "ONGOING", "feePayer": "CUSTOMER", "metadata": None, "redirectUrl": "https://shop.example.com/return",
    "payoutStatus": "NONE", "refundStatus": "NONE",
    "milestones": [{"id": "ms_fixture_1", "description": "Half", "amount": 25000, "sequence": 1, "status": "PENDING",
                    "createdAt": "2027-01-04T10:00:00.000+00:00", "updatedAt": "2027-01-04T10:00:00.000+00:00"}],
    "createdAt": "2027-01-04T10:00:00.000+00:00",
}
TC_CREATE = {"initiator": CUST["customerId"], "counterparty": CUST2["customerId"], "amount": "50000",
             "description": "Laptop", "redirectUrl": "https://shop.example.com/return"}

TV_AGREEMENT = {
    "idempotencyKey": "tv-fixture-key-0001", "reference": "TVFIXTURE0001", "currency": "NGN", "amount": 20000, "fee": 100,
    "description": "Rent deposit", "type": "ONETIME", "feePayer": "SENDER", "status": "CREATED", "customer": CUST,
    "redirectUrl": "https://shop.example.com/return", "assigned": False, "milestones": [], "metadata": None,
    "releasedAmount": None, "createdAt": "2027-01-04T10:00:00.000+00:00",
}
TV_CREATE = {"customerId": CUST["customerId"], "amount": "20000", "type": "ONETIME", "feePayer": "SENDER",
             "description": "Rent deposit", "redirectUrl": "https://shop.example.com/return"}
TV_RELEASE = {"reference": "TVFIXTURE0001", "idempotencyKey": "tv-fixture-key-0001", "status": "COMPLETED", "amount": 20000,
              "releasedNow": 20000, "releasedAmount": 20000, "remainingAmount": 0, "milestones": []}

SUBWALLET = {"id": "sw-fixture-0001", "recordId": "SW-STORE-01", "name": "Store 1", "currency": "NGN", "accountBalance": 0,
             "bankName": "Test Bank", "accountNumber": "9000000001", "accountName": "STORE 1"}
PAYOUT_ACCOUNT = {"accountName": "ADA TESTCUSTOMER", "accountNumber": "0123456789", "bankName": "Test Bank", "bankCode": "000013",
                  "customer": CUST, "createdAt": "2027-01-04T10:00:00.000+00:00", "updatedAt": "2027-01-04T10:00:00.000+00:00"}


def page(content, page_no, total_pages, size=20, total=None):
    return {"content": content, "totalElements": total if total is not None else len(content), "totalPages": total_pages,
            "pageNumber": page_no, "pageSize": size}


# =============================================================== auth
add("auth", "lazy-login-and-token-reuse", {
    "description": "No network call at construction. First call logs in with base64(secret:appId) and no Authorization header; later calls reuse the token.",
    "steps": [
        step("customers.retrieve", [CUST["customerId"]], [login(), ex("GET", f"/api/v1/customer/{CUST['customerId']}", ok(CUST))],
             {"result": CUST}),
        step("customers.retrieve", [CUST["customerId"]], [ex("GET", f"/api/v1/customer/{CUST['customerId']}", ok(CUST))],
             {"result": {"customerId": CUST["customerId"]}}),
    ],
})
add("auth", "renew-one-hour-before-expiry", {
    "description": "Token is reused until expireAt - 1h, then the SDK logs in again before calling.",
    "steps": [
        step("payouts.getWallet", [], [login(), ex("GET", "/api/v1/account/payout-wallet", ok({"id": "pw-fixture-0001", "balance": 100, "currency": "NGN"}))], {"result": {"id": "pw-fixture-0001"}}),
        {"advanceSeconds": 7 * DAY - 3600 - 60},
        step("payouts.getWallet", [], [ex("GET", "/api/v1/account/payout-wallet", ok({"id": "pw-fixture-0001", "balance": 100, "currency": "NGN"}))], {"result": {"id": "pw-fixture-0001"}}),
        {"advanceSeconds": 120},
        step("payouts.getWallet", [], [login(token="tok_fixture_2", expire="2027-01-18T09:59:00.000+00:00"),
                                       ex("GET", "/api/v1/account/payout-wallet", ok({"id": "pw-fixture-0001", "balance": 100, "currency": "NGN"}), token="tok_fixture_2")],
             {"result": {"id": "pw-fixture-0001"}}),
    ],
})
add("auth", "expire-at-with-z-suffix", {
    "description": "expireAt may use Z instead of +00:00.",
    "steps": [
        step("banks.list", [], [login(expire="2027-01-11T10:00:00Z"), ex("GET", "/api/v1/account/banks", ok([{"name": "Test Bank", "code": "000013", "logoUrl": None}]))],
             {"result": [{"code": "000013"}]}),
        {"advanceSeconds": 6 * DAY},
        step("banks.list", [], [ex("GET", "/api/v1/account/banks", ok([]))], {"result": []}),
    ],
})
add("auth", "concurrent-calls-share-one-login", {
    "description": "Calls started together before any token exists cause exactly one login.",
    "steps": [{
        "concurrent": [
            {"call": "customers.retrieve", "args": [CUST["customerId"]], "expect": {"result": {"customerId": CUST["customerId"]}}},
            {"call": "customers.retrieve", "args": [CUST2["customerId"]], "expect": {"result": {"customerId": CUST2["customerId"]}}},
            {"call": "banks.list", "args": [], "expect": {"result": []}},
        ],
        "exchanges": [
            {**login(), "response": {**ok({"accessToken": "tok_fixture_1", "expireAt": EXPIRE}), "awaitConcurrent": True}},
            ex("GET", f"/api/v1/customer/{CUST['customerId']}", ok(CUST)),
            ex("GET", f"/api/v1/customer/{CUST2['customerId']}", ok(CUST2)),
            ex("GET", "/api/v1/account/banks", ok([])),
        ],
    }],
})
add("auth", "relogin-once-on-401", {
    "description": "A 401 discards the token, logs in once and replays the request once.",
    "steps": [
        step("customers.retrieve", [CUST["customerId"]], [
            login(),
            ex("GET", f"/api/v1/customer/{CUST['customerId']}", err(401, "authentication_error", "token_expired", "Token has expired. Please login again.")),
            login(token="tok_fixture_2"),
            ex("GET", f"/api/v1/customer/{CUST['customerId']}", ok(CUST), token="tok_fixture_2"),
        ], {"result": {"customerId": CUST["customerId"]}, "sleepsMs": []}),
    ],
})
add("auth", "relogin-on-401-is-safe-for-money-calls", {
    "description": "401 comes from the auth filter before any handler runs, so even payout authorization is replayed once after re-login.",
    "steps": [
        step("payouts.authorize", ["po_fixture_0001", "123456"], [
            login(),
            ex("POST", "/api/v1/payouts/po_fixture_0001/authorize", err(401, "authentication_error", "invalid_token"), body={"code": "123456"}),
            login(token="tok_fixture_2"),
            ex("POST", "/api/v1/payouts/po_fixture_0001/authorize", ok({**PAYOUT, "status": "PROCESSING"}), body={"code": "123456"}, token="tok_fixture_2"),
        ], {"result": {"status": "PROCESSING"}}),
    ],
})
add("auth", "second-401-raises", {
    "description": "Only one re-login per call; a second 401 raises AuthenticationError.",
    "steps": [
        step("customers.retrieve", [CUST["customerId"]], [
            login(),
            ex("GET", f"/api/v1/customer/{CUST['customerId']}", err(401, "authentication_error", "token_expired")),
            login(token="tok_fixture_2"),
            ex("GET", f"/api/v1/customer/{CUST['customerId']}", err(401, "authentication_error", "token_expired"), token="tok_fixture_2"),
        ], {"error": {"class": "AuthenticationError", "httpStatus": 401, "code": "token_expired", "outcomeUnknown": False}}),
    ],
})
add("auth", "invalid-credentials", {
    "description": "Login 400 invalid_credentials (type validation_error on the wire) raises AuthenticationError and is not retried.",
    "steps": [
        step("customers.list", [], [login(response=err(400, "validation_error", "invalid_credentials", "Invalid Credentials"))],
             {"error": {"class": "AuthenticationError", "httpStatus": 400, "code": "invalid_credentials", "type": "validation_error"}}),
    ],
})
add("auth", "business-not-permitted", {
    "description": "An unverified business cannot log in: AuthenticationError.",
    "steps": [
        step("customers.list", [], [login(response=err(400, "invalid_request_error", "your_business_not_permitted_to_use_this_service"))],
             {"error": {"class": "AuthenticationError", "code": "your_business_not_permitted_to_use_this_service"}}),
    ],
})
add("auth", "login-server-error-is-retried", {
    "description": "Login has no side effects, so a 503 or timeout during login is retried.",
    "steps": [
        step("banks.list", [], [
            login(response=err(503, "server_error", "internal_error")),
            login(response=net("timeout")),
            login(),
            ex("GET", "/api/v1/account/banks", ok([])),
        ], {"result": [], "sleepsCount": 2}),
    ],
})
add("auth", "missing-environment", {
    "description": "There is no default environment.",
    "config": {"appId": APP_ID, "secretKey": SECRET, "now": NOW},
    "steps": [{"construct": True, "expect": {"error": {"class": "ValidationError", "code": "invalid_configuration", "param": "environment"}}}],
})
add("auth", "invalid-environment", {
    "description": "Only sandbox and production are accepted.",
    "config": {**CONFIG, "environment": "live"},
    "steps": [{"construct": True, "expect": {"error": {"class": "ValidationError", "code": "invalid_configuration", "param": "environment"}}}],
})
add("auth", "missing-credentials", {
    "description": "Missing appId/secretKey raises AuthenticationError without any network call.",
    "config": {"environment": "sandbox", "now": NOW},
    "steps": [step("customers.list", [], [], {"error": {"class": "AuthenticationError", "code": "missing_credentials"}})],
})
add("auth", "production-base-url", {
    "description": "environment=production uses https://connect.paypetal.co; sandbox uses https://sandbox.paypetalhq.xyz.",
    "config": {**CONFIG, "environment": "production"},
    "steps": [step("banks.list", [], [login(), ex("GET", "/api/v1/account/banks", ok([]))], {"result": [], "baseUrl": "https://connect.paypetal.co"})],
})

# =============================================================== errors
G = f"/api/v1/customer/{CUST['customerId']}"
for name, resp, cls, extra in [
    ("validation-error", err(400, "validation_error", "invalid_email", "Invalid email.", "email"), "ValidationError", {"param": "email"}),
    ("resource-not-found", err(404, "resource_not_found", "customer_not_found"), "NotFoundError", {}),
    ("endpoint-not-found", err(404, "resource_not_found", "endpoint_not_found"), "NotFoundError", {}),
    ("conflict", err(400, "conflict_error", "customer_in_use"), "ConflictError", {}),
    ("payment-error", err(400, "payment_error", "insufficient_balance"), "PaymentError", {}),
    ("invalid-request", err(400, "invalid_request_error", "request_failed"), "InvalidRequestError", {}),
    ("method-not-allowed", err(405, "invalid_request_error", "method_not_allowed"), "InvalidRequestError", {}),
    ("unknown-type-falls-back-to-status", err(400, "brand_new_error", "brand_new_code"), "InvalidRequestError", {"type": "brand_new_error"}),
    ("unknown-type-404", err(404, "brand_new_error", "gone"), "NotFoundError", {}),
    ("class-from-type-not-message", err(400, "validation_error", "bad", "Customer not found and already exists"), "ValidationError", {}),
]:
    code = resp["body"]["responseData"]["code"]
    add("errors", name, {
        "description": f"HTTP {resp['status']} type {resp['body']['responseData']['type']} maps to {cls}. Not retried.",
        "steps": [step("customers.retrieve", [CUST["customerId"]], [login(), ex("GET", G, resp)],
                       {"error": {"class": cls, "httpStatus": resp["status"], "code": code, "outcomeUnknown": False, **extra}, "sleepsMs": []})],
    })
add("errors", "server-error-on-read-retried-then-raised", {
    "description": "GET 500 is retried twice (default), then ServerError with outcomeUnknown=false.",
    "steps": [step("customers.retrieve", [CUST["customerId"]], [login()] + [ex("GET", G, err(500, "server_error", "internal_error"))] * 3,
                   {"error": {"class": "ServerError", "httpStatus": 500, "code": "internal_error", "outcomeUnknown": False}, "sleepsCount": 2})],
})
add("errors", "non-json-gateway-error", {
    "description": "An HTML 502 from a proxy is retried on reads, then raised as ServerError code non_json_response.",
    "steps": [step("customers.retrieve", [CUST["customerId"]], [login()] + [ex("GET", G, {"status": 502, "headers": {"content-type": "text/html"}, "rawBody": "<html><body>502 Bad Gateway</body></html>"})] * 3,
                   {"error": {"class": "ServerError", "httpStatus": 502, "code": "non_json_response", "outcomeUnknown": False}})],
})
add("errors", "error-exposes-headers", {
    "description": "Errors keep the HTTP status and response headers.",
    "steps": [step("customers.retrieve", [CUST["customerId"]], [login(), ex("GET", G, err(404, "resource_not_found", "customer_not_found", headers={"x-request-id": "req_fixture_1"}))],
                   {"error": {"class": "NotFoundError", "headers": {"x-request-id": "req_fixture_1"}}})],
})
add("errors", "success-exposes-status-and-headers", {
    "description": "withResponse / raw response access exposes status and headers on success.",
    "steps": [step("customers.retrieve", [CUST["customerId"]], [login(), ex("GET", G, ok(CUST, headers={"x-ratelimit-remaining": "99"}))],
                   {"result": {"customerId": CUST["customerId"]}, "response": {"status": 200, "headers": {"x-ratelimit-remaining": "99"}}}, withResponse=True)],
})

# =============================================================== retries
add("retries", "429-waits-for-retry-after", {
    "description": "429 waits exactly Retry-After seconds, then retries.",
    "steps": [step("customers.retrieve", [CUST["customerId"]], [login(), ex("GET", G, err(429, "rate_limit_error", "rate_limited", headers={"retry-after": "2"})), ex("GET", G, ok(CUST))],
                   {"result": {"customerId": CUST["customerId"]}, "sleepsMs": [2000]})],
})
add("retries", "429-is-retried-even-for-unsafe-calls", {
    "description": "Rate limiters reject before any handler side effect, so a 429 on payout authorization is retried.",
    "steps": [step("payouts.authorize", ["po_fixture_0001", "123456"], [
        login(),
        ex("POST", "/api/v1/payouts/po_fixture_0001/authorize", err(429, "rate_limit_error", "rate_limited", headers={"retry-after": "1"}), body={"code": "123456"}),
        ex("POST", "/api/v1/payouts/po_fixture_0001/authorize", ok({**PAYOUT, "status": "PROCESSING"}), body={"code": "123456"}),
    ], {"result": {"status": "PROCESSING"}, "sleepsMs": [1000]})],
})
add("retries", "429-exhausted", {
    "description": "After maxRetries, a 429 raises RateLimitError with retryAfter.",
    "steps": [step("customers.retrieve", [CUST["customerId"]], [login()] + [ex("GET", G, err(429, "rate_limit_error", "rate_limited", headers={"retry-after": "3"}))] * 3,
                   {"error": {"class": "RateLimitError", "httpStatus": 429, "retryAfter": 3, "code": "rate_limited"}, "sleepsMs": [3000, 3000]})],
})
add("retries", "429-retry-after-above-cap", {
    "description": "Retry-After longer than maxRetryAfter (60s) is not slept through.",
    "steps": [step("customers.retrieve", [CUST["customerId"]], [login(), ex("GET", G, err(429, "rate_limit_error", "rate_limited", headers={"retry-after": "120"}))],
                   {"error": {"class": "RateLimitError", "retryAfter": 120}, "sleepsMs": []})],
})
add("retries", "429-without-retry-after-uses-backoff", {
    "description": "Without Retry-After the SDK uses jittered exponential backoff (at most 8s).",
    "steps": [step("customers.retrieve", [CUST["customerId"]], [login(), ex("GET", G, err(429, "rate_limit_error", "rate_limited")), ex("GET", G, ok(CUST))],
                   {"result": {"customerId": CUST["customerId"]}, "sleepsCount": 1, "maxSleepMs": 8000})],
})
add("retries", "read-timeout-retried", {
    "description": "GET timeouts are retried.",
    "steps": [step("customers.retrieve", [CUST["customerId"]], [login(), ex("GET", G, net("timeout")), ex("GET", G, net("reset")), ex("GET", G, ok(CUST))],
                   {"result": {"customerId": CUST["customerId"]}, "sleepsCount": 2, "maxSleepMs": 8000})],
})
add("retries", "read-timeout-exhausted", {
    "description": "A GET that keeps timing out raises ConnectionError; outcomeUnknown=false for reads.",
    "steps": [step("customers.retrieve", [CUST["customerId"]], [login()] + [ex("GET", G, net("timeout"))] * 3,
                   {"error": {"class": "ConnectionError", "httpStatus": None, "outcomeUnknown": False}})],
})
add("retries", "max-retries-zero", {
    "description": "maxRetries=0 disables retries.",
    "config": {**CONFIG, "maxRetries": 0},
    "steps": [step("customers.retrieve", [CUST["customerId"]], [login(), ex("GET", G, err(503, "server_error", "internal_error"))],
                   {"error": {"class": "ServerError", "httpStatus": 503}, "sleepsMs": []})],
})
add("retries", "max-retries-configurable", {
    "description": "maxRetries=3 allows four attempts.",
    "config": {**CONFIG, "maxRetries": 3},
    "steps": [step("customers.retrieve", [CUST["customerId"]], [login()] + [ex("GET", G, net("timeout"))] * 3 + [ex("GET", G, ok(CUST))],
                   {"result": {"customerId": CUST["customerId"]}, "sleepsCount": 3})],
})
add("retries", "resolve-account-is-a-read", {
    "description": "banks.resolveAccount (POST validate) has no side effects and is retried like a GET.",
    "steps": [step("banks.resolveAccount", [{"accountNumber": "0123456789", "bankCode": "000013"}], [
        login(),
        ex("POST", "/api/v1/account/bank/validate", net("timeout"), body={"accountNumber": "0123456789", "bankCode": "000013"}),
        ex("POST", "/api/v1/account/bank/validate", ok({"accountName": "ADA TESTCUSTOMER", "accountNumber": "0123456789", "bankCode": "000013", "bankName": "Test Bank", "bankLogo": None}),
           body={"accountNumber": "0123456789", "bankCode": "000013"}),
    ], {"result": {"accountName": "ADA TESTCUSTOMER"}})],
})

UNSAFE = [
    ("payouts-authorize", "payouts.authorize", ["po_fixture_0001", "123456"], "POST", "/api/v1/payouts/po_fixture_0001/authorize", {"code": "123456"}),
    ("payouts-resend-code", "payouts.resendCode", ["po_fixture_0001"], "POST", "/api/v1/payouts/po_fixture_0001/resend-code", None),
    ("customers-create", "customers.create", [{"fullname": CUST["fullname"], "email": CUST["email"], "phoneNumber": CUST["phoneNumber"]}],
     "POST", "/api/v1/customer", {"fullname": CUST["fullname"], "email": CUST["email"], "phoneNumber": CUST["phoneNumber"]}),
    ("customers-update", "customers.update", [CUST["customerId"], {"fullname": "New Name"}], "PUT", G, {"fullname": "New Name"}),
    ("customers-delete", "customers.delete", [CUST["customerId"]], "DELETE", G, None),
    ("subwallets-create", "subWallets.create", [{"name": "Store 1", "reference": "store-01"}], "POST", "/api/v1/account/subwallet/create",
     {"name": "Store 1", "currency": "NGN", "reference": "store-01"}),
    ("payout-accounts-add", "payoutAccounts.add", [CUST["customerId"], {"accountNumber": "0123456789", "bankCode": "000013"}],
     "POST", f"/api/v1/escrow/payout-accounts/{CUST['customerId']}", {"accountNumber": "0123456789", "bankCode": "000013"}),
    ("trustcore-complete", "trustCore.complete", ["tc-fixture-reference-01"], "PUT", "/api/v1/escrow/trustcore/tc-fixture-reference-01/complete", None),
    ("trustcore-refund", "trustCore.refund", ["tc-fixture-reference-01"], "PUT", "/api/v1/escrow/trustcore/tc-fixture-reference-01/refund", None),
    ("trustcore-release-milestone", "trustCore.releaseMilestone", ["tc-fixture-reference-01", "ms_fixture_1"], "PUT",
     "/api/v1/escrow/trustcore/tc-fixture-reference-01/milestones/ms_fixture_1/release", None),
    ("trustvault-request-release-code", "trustVault.requestReleaseCode", ["TVFIXTURE0001"], "PUT", "/api/v1/escrow/trustvault/agreement/TVFIXTURE0001/release/auth", None),
    ("trustvault-release", "trustVault.release", ["TVFIXTURE0001", "654321"], "PUT", "/api/v1/escrow/trustvault/agreement/TVFIXTURE0001/release", {"code": "654321"}),
    ("trustvault-release-milestone", "trustVault.releaseMilestone", ["TVFIXTURE0001", "ms_fixture_2", "654321"], "PUT",
     "/api/v1/escrow/trustvault/agreement/TVFIXTURE0001/milestones/ms_fixture_2/release", {"code": "654321"}),
]
for slug, call, args, method, path, body in UNSAFE:
    add("retries", f"unsafe-timeout-not-retried-{slug}", {
        "description": f"{call} is never retried after a timeout; the error is flagged outcomeUnknown.",
        "steps": [step(call, args, [login(), ex(method, path, net("timeout"), body=body)],
                       {"error": {"class": "ConnectionError", "httpStatus": None, "outcomeUnknown": True}, "sleepsMs": []})],
    })
    add("retries", f"unsafe-5xx-not-retried-{slug}", {
        "description": f"{call} is never retried after a 5xx; the error is flagged outcomeUnknown.",
        "steps": [step(call, args, [login(), ex(method, path, err(503, "server_error", "internal_error"), body=body)],
                       {"error": {"class": "ServerError", "httpStatus": 503, "outcomeUnknown": True}, "sleepsMs": []})],
    })
add("retries", "unsafe-not-sent-is-retried", {
    "description": "A connection that was provably never established (DNS, refused, TLS) is retried even for unsafe calls.",
    "steps": [step("payouts.authorize", ["po_fixture_0001", "123456"], [
        login(),
        ex("POST", "/api/v1/payouts/po_fixture_0001/authorize", net("not_sent"), body={"code": "123456"}),
        ex("POST", "/api/v1/payouts/po_fixture_0001/authorize", ok({**PAYOUT, "status": "PROCESSING"}), body={"code": "123456"}),
    ], {"result": {"status": "PROCESSING"}, "sleepsCount": 1})],
})
add("retries", "unsafe-4xx-is-final-and-not-ambiguous", {
    "description": "A normal 4xx on an unsafe call is final: outcomeUnknown=false.",
    "steps": [step("payouts.authorize", ["po_fixture_0001", "123456"], [
        login(), ex("POST", "/api/v1/payouts/po_fixture_0001/authorize", err(400, "validation_error", "invalid_authorization_code"), body={"code": "123456"})],
        {"error": {"class": "ValidationError", "code": "invalid_authorization_code", "outcomeUnknown": False}})],
})
add("retries", "trustvault-release-being-confirmed-is-outcome-unknown", {
    "description": "TrustVault returns HTTP 400 when it cannot confirm the release; the SDK flags it outcomeUnknown.",
    "steps": [step("trustVault.release", ["TVFIXTURE0001", "654321"], [
        login(), ex("PUT", "/api/v1/escrow/trustvault/agreement/TVFIXTURE0001/release",
                    err(400, "invalid_request_error", "the_release_is_being_confirmed_contact_support_if_it_doesn_t_reflect_shortly"), body={"code": "654321"})],
        {"error": {"class": "InvalidRequestError", "httpStatus": 400, "outcomeUnknown": True, "reference": "TVFIXTURE0001"}})],
})
add("retries", "trustcore-wallet-credit-failed-is-outcome-unknown", {
    "description": "TrustCore milestone release to a wallet may have paid even when it reports wallet_credit_failed.",
    "steps": [step("trustCore.releaseMilestone", ["tc-fixture-reference-01", "ms_fixture_1"], [
        login(), ex("PUT", "/api/v1/escrow/trustcore/tc-fixture-reference-01/milestones/ms_fixture_1/release", err(400, "payment_error", "wallet_credit_failed"))],
        {"error": {"class": "PaymentError", "code": "wallet_credit_failed", "outcomeUnknown": True}})],
})
add("retries", "trustcore-complete-500-is-outcome-unknown", {
    "description": "TrustCore complete returns 500 while the payout claim is held; never retried.",
    "steps": [step("trustCore.complete", ["tc-fixture-reference-01"], [
        login(), ex("PUT", "/api/v1/escrow/trustcore/tc-fixture-reference-01/complete", err(500, "server_error", "internal_error"))],
        {"error": {"class": "ServerError", "outcomeUnknown": True, "reference": "tc-fixture-reference-01"}, "sleepsMs": []})],
})
add("retries", "trustcore-subwallet-initiator-not-retried", {
    "description": "A sub-wallet initiator is debited at creation: no automatic retry, outcomeUnknown with the pinned referenceId.",
    "steps": [step("trustCore.create", [{**TC_CREATE, "initiator": "sw-fixture-0001"}], [
        login(), ex("POST", "/api/v1/escrow/trustcores", net("timeout"), bodyContains={"initiator": "sw-fixture-0001", "referenceId": "$capture:ref"})],
        {"error": {"class": "ConnectionError", "outcomeUnknown": True, "reference": "$same:ref"}, "sleepsMs": []})],
})
add("retries", "trustcore-customer-initiator-retried", {
    "description": "A customer initiator only creates a pending checkout, so it is retried with the same referenceId.",
    "steps": [step("trustCore.create", [TC_CREATE], [
        login(),
        ex("POST", "/api/v1/escrow/trustcores", net("timeout"), bodyContains={"referenceId": "$capture:ref"}),
        ex("POST", "/api/v1/escrow/trustcores", err(502, "server_error", "internal_error"), bodyContains={"referenceId": "$same:ref"}),
        ex("POST", "/api/v1/escrow/trustcores", ok({"paymentUrl": "https://sandbox.paypetalhq.xyz/pay?pid=x", "data": TXN}), bodyContains={"referenceId": "$same:ref"}),
    ], {"result": {"referenceId": "$same:ref", "paymentUrl": "$any"}, "sleepsCount": 2})],
})

# =============================================================== references
add("references", "payout-generated-reference-reused-across-retries", {
    "description": "Omitted reference is generated once (pp_sdk_ + 32 hex) and reused on every retry.",
    "steps": [step("payouts.create", [PAYOUT_CREATE], [
        login(),
        ex("POST", "/api/v1/payouts", net("timeout"), body={**PAYOUT_CREATE, "reference": "$capture:ref"}),
        ex("POST", "/api/v1/payouts", err(503, "server_error", "internal_error"), body={**PAYOUT_CREATE, "reference": "$same:ref"}),
        ex("POST", "/api/v1/payouts", ok(PAYOUT), body={**PAYOUT_CREATE, "reference": "$same:ref"}),
    ], {"result": {"id": "po_fixture_0001"}, "captured": {"ref": "$ref"}, "sleepsCount": 2})],
})
add("references", "payout-supplied-reference-reused", {
    "description": "A supplied reference is sent unchanged on every attempt.",
    "steps": [step("payouts.create", [{**PAYOUT_CREATE, "reference": "order-payout-0001"}], [
        login(),
        ex("POST", "/api/v1/payouts", net("reset"), body={**PAYOUT_CREATE, "reference": "order-payout-0001"}),
        ex("POST", "/api/v1/payouts", ok(PAYOUT), body={**PAYOUT_CREATE, "reference": "order-payout-0001"}),
    ], {"result": {"reference": "order-payout-0001"}})],
})
add("references", "payout-reference-on-exhausted-error", {
    "description": "When retries run out, the error carries the reference and outcomeUnknown=true so you can retry with it later.",
    "steps": [step("payouts.create", [PAYOUT_CREATE], [login()] + [ex("POST", "/api/v1/payouts", net("timeout"), bodyContains={"reference": "$capture:ref"})] +
                   [ex("POST", "/api/v1/payouts", net("timeout"), bodyContains={"reference": "$same:ref"})] * 2,
                   {"error": {"class": "ConnectionError", "outcomeUnknown": True, "reference": "$same:ref"}, "captured": {"ref": "$ref"}})],
})
add("references", "payout-reference-on-api-error", {
    "description": "API errors from a create also carry the reference.",
    "steps": [step("payouts.create", [{**PAYOUT_CREATE, "reference": "order-payout-0002"}], [
        login(), ex("POST", "/api/v1/payouts", err(400, "payment_error", "insufficient_balance"), bodyContains={"reference": "order-payout-0002"})],
        {"error": {"class": "PaymentError", "reference": "order-payout-0002", "outcomeUnknown": False}})],
})
add("references", "payment-generated-reference", {
    "description": "payments.create generates a reference (>= 14 chars) and exposes it on the result.",
    "steps": [step("payments.create", [PAY_CREATE], [
        login(),
        ex("POST", "/api/v1/pay/initiate", net("timeout"), body={**PAY_CREATE, "currency": "NGN", "reference": "$capture:ref"}),
        ex("POST", "/api/v1/pay/initiate", ok({"paymentUrl": "https://sandbox.paypetalhq.xyz/pay?pid=x", "data": {**TXN}}),
           body={**PAY_CREATE, "currency": "NGN", "reference": "$same:ref"}),
    ], {"result": {"reference": "$same:ref", "paymentUrl": "$any"}, "captured": {"ref": "$ref"}})],
})
add("references", "payment-reference-too-short", {
    "description": "Payment references must be 14 to 64 chars; rejected locally.",
    "steps": [step("payments.create", [{**PAY_CREATE, "reference": "short"}], [],
                   {"error": {"class": "ValidationError", "param": "reference", "reference": "short"}})],
})
add("references", "collection-generated-reference", {
    "description": "collections.create pins a reference and retries 5xx.",
    "steps": [step("collections.create", [{"amount": "5000", "description": "Invoice 7"}], [
        login(),
        ex("POST", "/api/v1/collect/initiate", err(500, "server_error", "internal_error"), body={"amount": "5000", "currency": "NGN", "description": "Invoice 7", "reference": "$capture:ref"}),
        ex("POST", "/api/v1/collect/initiate", ok({"account": {"destinationAccountId": None, "destination": False, "account": {
            "reference": "x", "currency": "NGN", "amount": 5000, "description": "Invoice 7", "accountName": "PAYPETAL/TEST", "accountNumber": "9100000001", "bank": "Test Bank"}},
            "data": {"transactionId": "TXNFIXTURE0003", "reference": "x", "currency": "NGN", "amount": 5000, "fee": 0, "totalAmount": 5000, "status": "PENDING", "description": "Invoice 7", "metadata": None}}),
           body={"amount": "5000", "currency": "NGN", "description": "Invoice 7", "reference": "$same:ref"}),
    ], {"result": {"reference": "$same:ref", "account": {"account": {"accountNumber": "9100000001"}}}, "captured": {"ref": "$ref"}})],
})
add("references", "trustvault-generated-reference-id", {
    "description": "trustVault.create pins referenceId across retries.",
    "steps": [step("trustVault.create", [TV_CREATE], [
        login(),
        ex("POST", "/api/v1/escrow/trustvault/agreement", net("timeout"), body={**TV_CREATE, "currency": "NGN", "referenceId": "$capture:ref"}),
        ex("POST", "/api/v1/escrow/trustvault/agreement", ok({"paymentInfo": {"paymentUrl": "https://sandbox.paypetalhq.xyz/pay?pid=x", "currency": "NGN", "amount": 20000, "fee": 100, "totalAmount": 20100}, "agreement": TV_AGREEMENT}),
           body={**TV_CREATE, "currency": "NGN", "referenceId": "$same:ref"}),
    ], {"result": {"referenceId": "$same:ref", "agreement": {"reference": "TVFIXTURE0001"}}, "captured": {"ref": "$ref"}})],
})
add("references", "local-validation-error-carries-reference", {
    "description": "Even a local validation error on a create exposes the reference the call would have used.",
    "steps": [step("payouts.create", [{**PAYOUT_CREATE, "amount": "abc", "reference": "order-payout-0003"}], [],
                   {"error": {"class": "ValidationError", "param": "amount", "reference": "order-payout-0003"}})],
})

# =============================================================== pagination
def cust(i):
    return {**CUST, "customerId": f"cust_{i:014d}", "fullname": f"Customer {i}"}


add("pagination", "single-page-with-params", {
    "description": "page and size are sent as query parameters (1-based); the page exposes data/page/size/totalPages/totalElements.",
    "steps": [step("customers.list", [{"page": 2, "size": 2}], [
        login(), ex("GET", "/api/v1/customer/all", ok(page([cust(3), cust(4)], 2, 3, size=2, total=5)), query={"page": "2", "size": "2"})],
        {"result": {"data": [{"customerId": cust(3)["customerId"]}, {"customerId": cust(4)["customerId"]}], "page": 2, "size": 2, "totalPages": 3, "totalElements": 5, "hasNextPage": True}})],
})
add("pagination", "no-params-sends-no-query", {
    "description": "Without params the SDK sends no page/size and uses the server defaults.",
    "steps": [step("payouts.list", [], [login(), ex("GET", "/api/v1/payouts", ok(page([PAYOUT], 1, 1)), query={})],
                   {"result": {"data": [{"id": "po_fixture_0001"}], "page": 1, "hasNextPage": False}})],
})
add("pagination", "auto-paging-walks-all-pages-and-dedupes", {
    "description": "Iterating walks every page until totalPages, skipping an item repeated across a page boundary.",
    "steps": [step("customers.list", [{"size": 2}], [
        login(),
        ex("GET", "/api/v1/customer/all", ok(page([cust(1), cust(2)], 1, 3, size=2, total=5)), query={"size": "2"}),
        ex("GET", "/api/v1/customer/all", ok(page([cust(2), cust(3)], 2, 3, size=2, total=5)), query={"page": "2", "size": "2"}),
        ex("GET", "/api/v1/customer/all", ok(page([cust(4)], 3, 3, size=2, total=5)), query={"page": "3", "size": "2"}),
    ], {"result": [{"customerId": cust(i)["customerId"]} for i in (1, 2, 3, 4)]}, iterate=True)],
})
add("pagination", "auto-paging-empty", {
    "description": "An empty first page ends iteration.",
    "steps": [step("trustVault.list", [], [login(), ex("GET", "/api/v1/escrow/trustvault/agreements", ok(page([], 1, 0)), query={})], {"result": []}, iterate=True)],
})
add("pagination", "auto-paging-retries-a-page", {
    "description": "Each page fetch follows read retry rules.",
    "steps": [step("payouts.list", [{"size": 1}], [
        login(),
        ex("GET", "/api/v1/payouts", ok(page([PAYOUT], 1, 2, size=1, total=2)), query={"size": "1"}),
        ex("GET", "/api/v1/payouts", net("timeout"), query={"page": "2", "size": "1"}),
        ex("GET", "/api/v1/payouts", ok(page([{**PAYOUT, "id": "po_fixture_0002"}], 2, 2, size=1, total=2)), query={"page": "2", "size": "1"}),
    ], {"result": [{"id": "po_fixture_0001"}, {"id": "po_fixture_0002"}]}, iterate=True)],
})
add("pagination", "list-for-customer-query", {
    "description": "trustCore.listForCustomer sends customerId as a query parameter.",
    "steps": [step("trustCore.listForCustomer", [CUST["customerId"], {"page": 1}], [
        login(), ex("GET", "/api/v1/escrow/trustcores", ok(page([TC_AGREEMENT], 1, 1, size=10)), query={"customerId": CUST["customerId"], "page": "1"})],
        {"result": {"data": [{"reference": "tc-fixture-reference-01"}]}})],
})
add("pagination", "invalid-page-rejected", {
    "description": "page must be an integer >= 1.",
    "steps": [step("customers.list", [{"page": 0}], [], {"error": {"class": "ValidationError", "param": "page"}})],
})

# =============================================================== money
RAW_TXN = ('{"status":"success","responseCode":"00","message":"ok","responseData":{"transactionId":"TXNFIXTURE0009",'
           '"reference":"order-ref-000000009","currency":"NGN","amount":12345678901234567.89,"fee":0.10,"otherFee":null,'
           '"totalAmount":1E2,"status":"SUCCESS","metadata":"{\\"orderId\\":\\"9\\",\\"qty\\":3}","createdAt":"2027-01-04T10:00:00.000+00:00"}}')
add("money", "response-amounts-are-exact-decimals", {
    "description": "Response numbers are decoded without float rounding: 12345678901234567.89 stays exact. metadata sent as a JSON string is normalised to an object.",
    "steps": [step("transactions.retrieve", ["order-ref-000000009"], [
        login(), ex("GET", "/api/v1/transaction/order-ref-000000009", {"status": 200, "rawBody": RAW_TXN})],
        {"result": {"amount": {"$decimal": "12345678901234567.89"}, "fee": {"$decimal": "0.10"}, "totalAmount": {"$decimal": "100"},
                    "otherFee": None, "metadata": {"orderId": "9", "qty": {"$decimal": "3"}}}})],
})
RAW_PAGE = ('{"status":"success","responseCode":"00","message":"ok","responseData":{"content":[{"id":"po_fixture_0001","reference":"r1",'
            '"status":"SUCCESSFUL","amount":0.3,"fee":0.1,"stampDuty":50,"totalDebit":50.4}],"totalElements":1,"totalPages":1,"pageNumber":1,"pageSize":20}}')
add("money", "integer-fields-stay-integers", {
    "description": "Page counters are integers; every other number is an exact decimal.",
    "steps": [step("payouts.list", [], [login(), ex("GET", "/api/v1/payouts", {"status": 200, "rawBody": RAW_PAGE}, query={})],
                   {"result": {"totalPages": 1, "totalElements": 1, "data": [{"amount": {"$decimal": "0.3"}, "fee": {"$decimal": "0.1"}, "totalDebit": {"$decimal": "50.4"}}]}})],
})
add("money", "amount-sent-verbatim", {
    "description": "A decimal-string amount is sent exactly as given.",
    "steps": [step("payouts.create", [{**PAYOUT_CREATE, "amount": "1500.50", "reference": "order-payout-0004"}], [
        login(), ex("POST", "/api/v1/payouts", ok(PAYOUT), bodyContains={"amount": "1500.50"})], {"result": {"id": "po_fixture_0001"}})],
})
for slug, amount in [("number-rejected", 2500.5), ("integer-number-rejected", 2500), ("three-decimals-rejected", "10.123"),
                     ("zero-rejected", "0"), ("negative-rejected", "-5"), ("exponent-rejected", "1e3"), ("blank-rejected", "")]:
    add("money", f"amount-{slug}", {
        "description": "Amounts must be strings with up to 2 decimals and > 0 (or the language's exact decimal type); JSON numbers/floats are rejected locally.",
        "steps": [step("payouts.create", [{**PAYOUT_CREATE, "amount": amount, "reference": "order-payout-0005"}], [],
                       {"error": {"class": "ValidationError", "param": "amount", "reference": "order-payout-0005"},
                        # A JSON number cannot be passed to a typed amount parameter (Java, Go): a compile error.
                        **({"staticRejectionAllowed": True} if not isinstance(amount, str) else {})})],
    })
add("money", "currency-defaults-to-ngn", {
    "description": "currency is optional and always sent as NGN.",
    "steps": [step("payments.create", [{**PAY_CREATE, "reference": "order-ref-000000010"}], [
        login(), ex("POST", "/api/v1/pay/initiate", ok({"paymentUrl": "https://x.example.com", "data": TXN}), bodyContains={"currency": "NGN"})],
        {"result": {"reference": "order-ref-000000010"}})],
})
add("money", "currency-usd-rejected", {
    "description": "Only NGN is supported by the SDK.",
    "steps": [step("payments.create", [{**PAY_CREATE, "currency": "USD", "reference": "order-ref-000000011"}], [],
                   {"error": {"class": "ValidationError", "param": "currency"}})],
})

# =============================================================== validation (local, no network)
for slug, call, args, param in [
    ("bank-code-too-long", "payouts.create", [{**PAYOUT_CREATE, "bankCode": "1234567"}], "bankCode"),
    ("bank-code-three-digits-ok", None, None, None),
    ("account-number-not-10-digits", "payouts.create", [{**PAYOUT_CREATE, "accountNumber": "12345"}], "accountNumber"),
    ("authorization-code-not-6-digits", "payouts.authorize", ["po_fixture_0001", "12345"], "code"),
    ("empty-path-param", "customers.retrieve", [""], "customerId"),
    ("missing-required-field", "customers.create", [{"fullname": "A", "email": "a@example.com"}], "phoneNumber"),
    ("redirect-url-not-absolute", "payments.create", [{**PAY_CREATE, "redirectUrl": "/return", "reference": "order-ref-000000012"}], "redirectUrl"),
]:
    if call is None:
        continue
    exp = {"error": {"class": "ValidationError", "param": param}}
    if slug == "missing-required-field":
        exp["staticRejectionAllowed"] = True
    add("resources", f"validation-{slug}", {
        "description": f"{param} is validated locally; no request is sent.",
        "steps": [step(call, args, [], exp)],
    })
add("resources", "validation-bank-code-three-digits-ok", {
    "description": "Bank codes may be 3 to 6 digits.",
    "steps": [step("banks.resolveAccount", [{"accountNumber": "0123456789", "bankCode": "058"}], [
        login(), ex("POST", "/api/v1/account/bank/validate", ok({"accountName": "A", "accountNumber": "0123456789", "bankCode": "058", "bankName": "B", "bankLogo": None}),
                    body={"accountNumber": "0123456789", "bankCode": "058"})], {"result": {"bankCode": "058"}})],
})
add("resources", "path-params-are-encoded", {
    "description": "Path parameters are percent-encoded so they cannot change the URL path.",
    "steps": [step("transactions.retrieve", ["a/b?c"], [login(), ex("GET", "/api/v1/transaction/a%2Fb%3Fc", ok(TXN))], {"result": {"transactionId": "TXNFIXTURE0001"}})],
})

# =============================================================== resources: one happy path per endpoint
HAPPY = [
    ("customers.create", [{"fullname": CUST["fullname"], "email": CUST["email"], "phoneNumber": CUST["phoneNumber"]}], "POST", "/api/v1/customer",
     {"fullname": CUST["fullname"], "email": CUST["email"], "phoneNumber": CUST["phoneNumber"]}, None, CUST),
    ("customers.retrieve", [CUST["customerId"]], "GET", G, None, None, CUST),
    ("customers.update", [CUST["customerId"], {"email": "ada2@example.com"}], "PUT", G, {"email": "ada2@example.com"}, None, {**CUST, "email": "ada2@example.com"}),
    ("customers.delete", [CUST["customerId"]], "DELETE", G, None, None, "Customer deleted"),
    ("customers.list", [], "GET", "/api/v1/customer/all", None, {}, page([CUST], 1, 1)),
    ("payments.create", [{**PAY_CREATE, "reference": "order-ref-000000001", "metadata": {"orderId": "1"}}], "POST", "/api/v1/pay/initiate",
     {**PAY_CREATE, "currency": "NGN", "reference": "order-ref-000000001", "metadata": {"orderId": "1"}}, None,
     {"paymentUrl": "https://sandbox.paypetalhq.xyz/pay?pid=order-ref-000000001", "data": TXN}),
    ("collections.create", [{"amount": "5000", "description": "Invoice 7", "destinationAccountId": "store-01", "reference": "invoice-ref-00000007"}],
     "POST", "/api/v1/collect/initiate", {"amount": "5000", "currency": "NGN", "description": "Invoice 7", "destinationAccountId": "store-01", "reference": "invoice-ref-00000007"}, None,
     {"account": {"destinationAccountId": "store-01", "destination": True, "account": {"reference": "invoice-ref-00000007", "currency": "NGN", "amount": 5000, "description": "Invoice 7",
                  "accountName": "PAYPETAL/TEST", "accountNumber": "9100000001", "bank": "Test Bank"}},
      "data": {"transactionId": "TXNFIXTURE0003", "reference": "invoice-ref-00000007", "currency": "NGN", "amount": 5000, "fee": 0, "totalAmount": 5000, "status": "PENDING", "description": "Invoice 7", "metadata": None}}),
    ("transactions.retrieve", ["order-ref-000000001"], "GET", "/api/v1/transaction/order-ref-000000001", None, None, TXN),
    ("banks.list", [], "GET", "/api/v1/account/banks", None, None, [{"name": "Test Bank", "code": "000013", "logoUrl": None}]),
    ("banks.resolveAccount", [{"accountNumber": "0123456789", "bankCode": "000013"}], "POST", "/api/v1/account/bank/validate",
     {"accountNumber": "0123456789", "bankCode": "000013"}, None, {"accountName": "ADA TESTCUSTOMER", "accountNumber": "0123456789", "bankCode": "000013", "bankName": "Test Bank", "bankLogo": None}),
    ("subWallets.create", [{"name": "Store 1", "reference": "store-01"}], "POST", "/api/v1/account/subwallet/create", {"name": "Store 1", "currency": "NGN", "reference": "store-01"}, None, SUBWALLET),
    ("subWallets.retrieve", ["store-01"], "GET", "/api/v1/account/subwallet", None, {"recordId": "store-01"}, SUBWALLET),
    ("subWallets.list", [], "GET", "/api/v1/account/subwallets", None, {}, page([SUBWALLET], 1, 1)),
    ("payouts.create", [{**PAYOUT_CREATE, "description": "Vendor payout", "reference": "order-payout-0001"}], "POST", "/api/v1/payouts",
     {**PAYOUT_CREATE, "description": "Vendor payout", "reference": "order-payout-0001"}, None, PAYOUT),
    ("payouts.retrieve", ["po_fixture_0001"], "GET", "/api/v1/payouts/po_fixture_0001", None, None, PAYOUT),
    ("payouts.list", [{"page": 1, "size": 50}], "GET", "/api/v1/payouts", None, {"page": "1", "size": "50"}, page([PAYOUT], 1, 1, size=50)),
    ("payouts.authorize", ["po_fixture_0001", "123456"], "POST", "/api/v1/payouts/po_fixture_0001/authorize", {"code": "123456"}, None, {**PAYOUT, "status": "PROCESSING"}),
    ("payouts.resendCode", ["po_fixture_0001"], "POST", "/api/v1/payouts/po_fixture_0001/resend-code", None, None, PAYOUT),
    ("payouts.getWallet", [], "GET", "/api/v1/account/payout-wallet", None, None, {"id": "pw-fixture-0001", "balance": 250000.75, "currency": "NGN"}),
    ("payoutAccounts.list", [], "GET", "/api/v1/escrow/payout-accounts", None, {}, page([PAYOUT_ACCOUNT], 1, 1, size=10)),
    ("payoutAccounts.add", [CUST["customerId"], {"accountNumber": "0123456789", "bankCode": "000013"}], "POST", f"/api/v1/escrow/payout-accounts/{CUST['customerId']}",
     {"accountNumber": "0123456789", "bankCode": "000013"}, None, PAYOUT_ACCOUNT),
    ("payoutAccounts.update", [CUST["customerId"], {"accountNumber": "0123456789", "bankCode": "000013"}], "PUT", f"/api/v1/escrow/payout-accounts/{CUST['customerId']}",
     {"accountNumber": "0123456789", "bankCode": "000013"}, None, PAYOUT_ACCOUNT),
    ("payoutAccounts.remove", [CUST["customerId"]], "DELETE", f"/api/v1/escrow/payout-accounts/{CUST['customerId']}", None, None, "Payout account removed"),
    ("trustCore.create", [{**TC_CREATE, "referenceId": "tc-fixture-reference-01", "merchantCharge": "500", "milestone": {"milestones": [{"amount": "25000", "description": "Half"}, {"amount": "25000"}]}}],
     "POST", "/api/v1/escrow/trustcores",
     {**TC_CREATE, "currency": "NGN", "referenceId": "tc-fixture-reference-01", "merchantCharge": "500", "milestone": {"milestones": [{"amount": "25000", "description": "Half"}, {"amount": "25000"}]}}, None,
     {"paymentUrl": "https://sandbox.paypetalhq.xyz/pay?pid=tc-fixture-reference-01", "data": {**TXN, "reference": "tc-fixture-reference-01"}}),
    ("trustCore.retrieve", ["tc-fixture-reference-01"], "GET", "/api/v1/escrow/trustcore/tc-fixture-reference-01", None, None, TC_AGREEMENT),
    ("trustCore.list", [], "GET", "/api/v1/escrow/trustcores/all", None, {}, page([TC_AGREEMENT], 1, 1, size=10)),
    ("trustCore.complete", ["tc-fixture-reference-01"], "PUT", "/api/v1/escrow/trustcore/tc-fixture-reference-01/complete", None, None,
     {**TC_AGREEMENT, "status": "COMPLETED", "payoutStatus": "PROCESSING", "payoutAmount": 50000}),
    ("trustCore.refund", ["tc-fixture-reference-01"], "PUT", "/api/v1/escrow/trustcore/tc-fixture-reference-01/refund", None, None,
     {**TC_AGREEMENT, "refundStatus": "PROCESSING", "refundAmount": 50000, "merchantChargeRefunded": 0}),
    ("trustCore.listMilestones", ["tc-fixture-reference-01"], "GET", "/api/v1/escrow/trustcore/tc-fixture-reference-01/milestones", None, None, TC_AGREEMENT["milestones"]),
    ("trustCore.releaseMilestone", ["tc-fixture-reference-01", "ms_fixture_1"], "PUT", "/api/v1/escrow/trustcore/tc-fixture-reference-01/milestones/ms_fixture_1/release", None, None,
     {"milestone": {**TC_AGREEMENT["milestones"][0], "status": "PROCESSING"}, "agreementCompleted": False}),
    ("trustVault.create", [{**TV_CREATE, "type": "MILESTONE", "referenceId": "tv-fixture-key-0001",
                            "milestone": {"milestoneType": "percentage", "milestones": [{"amount": "40", "description": "Start"}, {"amount": "60"}]}}],
     "POST", "/api/v1/escrow/trustvault/agreement",
     {**TV_CREATE, "type": "MILESTONE", "currency": "NGN", "referenceId": "tv-fixture-key-0001",
      "milestone": {"milestoneType": "percentage", "milestones": [{"amount": "40", "description": "Start"}, {"amount": "60"}]}}, None,
     {"paymentInfo": {"paymentUrl": "https://sandbox.paypetalhq.xyz/pay?pid=tv-fixture-key-0001", "currency": "NGN", "amount": 20000, "fee": 100, "totalAmount": 20100}, "agreement": TV_AGREEMENT}),
    ("trustVault.retrieve", ["TVFIXTURE0001"], "GET", "/api/v1/escrow/trustvault/agreement/TVFIXTURE0001", None, None, TV_AGREEMENT),
    ("trustVault.list", [{"size": 5}], "GET", "/api/v1/escrow/trustvault/agreements", None, {"size": "5"}, page([TV_AGREEMENT], 1, 1, size=5)),
    ("trustVault.requestReleaseCode", ["TVFIXTURE0001"], "PUT", "/api/v1/escrow/trustvault/agreement/TVFIXTURE0001/release/auth", None, None,
     {"message": "Release code sent to the customer", "releaseAmount": 20000}),
    ("trustVault.release", ["TVFIXTURE0001", "654321"], "PUT", "/api/v1/escrow/trustvault/agreement/TVFIXTURE0001/release", {"code": "654321"}, None, TV_RELEASE),
    ("trustVault.requestMilestoneReleaseCode", ["TVFIXTURE0001", "ms_fixture_2"], "PUT", "/api/v1/escrow/trustvault/agreement/TVFIXTURE0001/milestones/ms_fixture_2/release/auth", None, None,
     {"message": "Release code sent to the customer", "releaseAmount": 8000, "milestoneId": "ms_fixture_2"}),
    ("trustVault.releaseMilestone", ["TVFIXTURE0001", "ms_fixture_2", "654321"], "PUT", "/api/v1/escrow/trustvault/agreement/TVFIXTURE0001/milestones/ms_fixture_2/release",
     {"code": "654321"}, None, {**TV_RELEASE, "status": "PAID", "releasedNow": 8000, "releasedAmount": 8000, "remainingAmount": 12000, "milestoneId": "ms_fixture_2"}),
]


def money_view(v):
    """Expected-result form: numbers that are money become $decimal matchers; integer keys stay ints."""
    ints = {"totalElements", "totalPages", "pageNumber", "pageSize", "sequence", "milestoneSequence"}

    def walk(x, key=None):
        if isinstance(x, bool) or x is None or isinstance(x, str):
            return x
        if isinstance(x, (int, float)):
            return x if key in ints else {"$decimal": repr(x) if isinstance(x, float) else str(x)}
        if isinstance(x, list):
            return [walk(i, key) for i in x]
        return {k: walk(val, k) for k, val in x.items()}
    return walk(v)


def page_view(p):
    return {"data": money_view(p["content"]), "totalPages": p["totalPages"], "totalElements": p["totalElements"]}


for call, args, method, path, body, query, data in HAPPY:
    exp = data
    if isinstance(data, dict) and "content" in data:
        exp = page_view(data)
    else:
        exp = money_view(data)
    if call in ("payments.create", "collections.create"):
        exp = {**exp, "reference": args[0]["reference"]}
    if call in ("trustCore.create", "trustVault.create"):
        exp = {**exp, "referenceId": args[0]["referenceId"]}
    kw = {}
    if body is not None:
        kw["body"] = body
    add("resources", f"endpoint-{call.replace('.', '-')}", {
        "description": f"{call}: {method} {path}",
        "steps": [step(call, args, [login(), ex(method, path, ok(data), query=query, **kw)], {"result": exp})],
    })

# =============================================================== security
add("security", "secret-scrubbed-from-error-messages", {
    "description": "If a server message ever echoes the secret key, it is redacted from the error. (The runner also checks every fixture's logs and errors for the secret, the login body and tokens.)",
    "steps": [step("customers.list", [], [login(response=err(400, "validation_error", "invalid_credentials", f"Invalid key {SECRET}"))],
                   {"error": {"class": "AuthenticationError", "messageNotContains": [SECRET]}})],
})
add("security", "client-string-form-hides-secret", {
    "description": "The client's string / debug / JSON form never contains the secret key.",
    "steps": [{"inspectClient": True, "expect": {"notContains": [SECRET]}}],
})
add("security", "base-url-must-be-https", {
    "description": "A plain-http base URL is refused (except localhost), so credentials never travel unencrypted.",
    "config": {**CONFIG, "baseUrl": "http://api.example.com"},
    "steps": [{"construct": True, "expect": {"error": {"class": "ValidationError", "param": "baseUrl"}}}],
})

# =============================================================== webhooks
def sign(body, secret=SECRET):
    return hmac.new(secret.encode(), body.encode(), hashlib.sha256).hexdigest()


TS = "2027-01-04T10:05:00.123Z"
EVENTS = {
    "payment.completed": {"timestamp": TS, "event": "payment.completed", "businessId": "biz_fixture", "reference": "order-ref-000000001",
                          "transactionId": "TXNFIXTURE0001", "currency": "NGN", "amount": 2500, "fee": 37.5, "merchantCharge": 0, "totalAmount": 2537.5,
                          "status": "SUCCESS", "paymentMethod": "TRANSFER", "operationType": "PAYMENT", "description": "Order 1", "payer": "Ada",
                          "redirectUrl": "https://shop.example.com/return", "metadata": {"orderId": "1"}, "createdAt": "2027-01-04T10:00:00.000+00:00"},
    "trustcore.payment.paid": {"timestamp": TS, "event": "trustcore.payment.paid", "reference": "tc-fixture-reference-01", "transactionId": "TXNFIXTURE0002",
                               "currency": "NGN", "amount": 50000, "status": "ONGOING", "paymentType": "TRUSTCORE", "initiator": CUST, "counterparty": CUST2,
                               "metadata": "{\"cart\":\"42\"}", "hasMilestones": True,
                               "milestones": [{"milestoneId": "ms_fixture_1", "sequence": 1, "description": "Half", "amount": 25000, "status": "PENDING"}]},
    "trustcore.payment.completed": {"timestamp": TS, "event": "trustcore.payment.completed", "reference": "tc-fixture-reference-01",
                                    "transactionId": "TXNFIXTURE0002", "currency": "NGN", "amount": 50000, "status": "COMPLETED", "initiator": CUST, "counterparty": CUST2, "metadata": None},
    "trustcore.payment.refund": {"timestamp": TS, "event": "trustcore.payment.refund", "reference": "tc-fixture-reference-01", "transactionId": "TXNFIXTURE0002",
                                 "currency": "NGN", "amount": 50000, "status": "REFUNDED", "refundAmount": 50000, "merchantChargeRefunded": 0},
    "trustcore.milestone.released": {"timestamp": TS, "event": "trustcore.milestone.released", "reference": "tc-fixture-reference-01",
                                     "transactionId": "TXNFIXTURE0002", "amount": 50000, "status": "COMPLETED", "agreementStatus": "ONGOING",
                                     "milestoneId": "ms_fixture_1", "milestoneDescription": "Half", "milestoneAmount": 25000, "milestoneSequence": 1},
    "trustcore.milestone.failed": {"timestamp": TS, "event": "trustcore.milestone.failed", "reference": "tc-fixture-reference-01",
                                   "transactionId": "TXNFIXTURE0002", "amount": 50000, "status": "FAILED", "agreementStatus": "ONGOING",
                                   "milestoneId": "ms_fixture_1", "milestoneAmount": 25000, "milestoneSequence": 1, "failureReason": "Bank rejected"},
    "trustvault.milestone.released": {"timestamp": TS, "event": "trustvault.milestone.released", "reference": "TVFIXTURE0001", "idempotencyKey": "tv-fixture-key-0001",
                                      "type": "MILESTONE", "currency": "NGN", "amount": 20000, "releasedNow": 8000, "releasedAmount": 8000, "remainingAmount": 12000,
                                      "agreementStatus": "PAID", "customerId": CUST["customerId"], "metadata": None, "releasedAt": TS,
                                      "milestone": {"milestoneId": "ms_fixture_2", "description": "Start", "milestoneType": "percentage", "value": 40, "amount": 8000, "status": "COMPLETED"}},
    "trustvault.payment.completed": {"timestamp": TS, "event": "trustvault.payment.completed", "reference": "TVFIXTURE0001", "idempotencyKey": "tv-fixture-key-0001",
                                     "type": "ONETIME", "currency": "NGN", "amount": 20000, "releasedNow": 20000, "releasedAmount": 20000, "remainingAmount": 0,
                                     "agreementStatus": "COMPLETED", "customerId": CUST["customerId"], "metadata": None, "releasedAt": TS, "milestones": []},
    "payout.successful": {**{"timestamp": TS, "event": "payout.successful", "businessId": "biz_fixture"},
                          **{k: v for k, v in PAYOUT.items() if k != "authorizationCodeExpiresAt"}, "status": "SUCCESSFUL", "authorizedAt": TS, "completedAt": TS},
    "payout.failed": {**{"timestamp": TS, "event": "payout.failed", "businessId": "biz_fixture"},
                      **{k: v for k, v in PAYOUT.items() if k != "authorizationCodeExpiresAt"}, "status": "FAILED", "refunded": True,
                      "failureCode": "bank_transfer_failed", "failureReason": "Beneficiary bank unavailable", "authorizedAt": TS, "completedAt": TS},
}
DEDUPE = {
    "payment.completed": "payment.completed:order-ref-000000001",
    "trustcore.payment.paid": "trustcore.payment.paid:tc-fixture-reference-01",
    "trustcore.payment.completed": "trustcore.payment.completed:tc-fixture-reference-01",
    "trustcore.payment.refund": "trustcore.payment.refund:tc-fixture-reference-01",
    "trustcore.milestone.released": "trustcore.milestone.released:tc-fixture-reference-01:ms_fixture_1",
    "trustcore.milestone.failed": f"trustcore.milestone.failed:tc-fixture-reference-01:ms_fixture_1:{TS}",
    "trustvault.milestone.released": "trustvault.milestone.released:TVFIXTURE0001:ms_fixture_2",
    "trustvault.payment.completed": "trustvault.payment.completed:TVFIXTURE0001",
    "payout.successful": "payout.successful:order-payout-0001",
    "payout.failed": f"payout.failed:order-payout-0001:{TS}",
}
cases = []
for name, payload in EVENTS.items():
    body = json.dumps(payload, separators=(",", ":"))
    exp_data = {"event": name, "reference": payload["reference"]}
    if name == "trustcore.payment.paid":
        exp_data["metadata"] = {"cart": "42"}
    if name == "payout.failed":
        exp_data["failureCode"] = "bank_transfer_failed"
        exp_data["amount"] = {"$decimal": "15000"}
    cases.append({"name": f"valid {name}", "rawBody": body, "signature": sign(body), "secrets": [SECRET],
                  "expect": {"type": name, "dedupeKey": DEDUPE[name], "data": exp_data}})

base = json.dumps(EVENTS["payout.successful"], separators=(",", ":"))
tampered = base.replace('"amount":15000', '"amount":150000')
assert tampered != base
unknown = json.dumps({"timestamp": TS, "event": "subscription.renewed", "reference": "sub-fixture-1", "amount": 99.99}, separators=(",", ":"))
money_body = '{"timestamp":"2027-01-04T10:05:00Z","event":"payment.completed","reference":"order-ref-000000002","transactionId":"T2","amount":12345678901234567.89,"status":"SUCCESS"}'
spaced = '{\n  "timestamp": "2027-01-04T10:05:00Z",\n  "event": "payment.completed",\n  "reference": "order-ref-000000003",\n  "transactionId": "T3",\n  "status": "SUCCESS"\n}\n'
cases += [
    {"name": "tampered body", "rawBody": tampered, "signature": sign(base), "secrets": [SECRET],
     "expect": {"error": {"class": "SignatureVerificationError", "code": "signature_mismatch"}, "verifySignature": False}},
    {"name": "wrong key", "rawBody": base, "signature": sign(base, "sk_test_some_other_key"), "secrets": [SECRET],
     "expect": {"error": {"class": "SignatureVerificationError", "code": "signature_mismatch"}, "verifySignature": False}},
    {"name": "rotated keys: signed with the old key", "rawBody": base, "signature": sign(base, OLD_SECRET), "secrets": [SECRET, OLD_SECRET],
     "expect": {"type": "payout.successful", "verifySignature": True}},
    {"name": "rotated keys: signed with the new key", "rawBody": base, "signature": sign(base), "secrets": [OLD_SECRET, SECRET],
     "expect": {"type": "payout.successful", "verifySignature": True}},
    {"name": "rotated keys: the first secret matches", "rawBody": base, "signature": sign(base), "secrets": [SECRET, OLD_SECRET],
     "expect": {"type": "payout.successful", "verifySignature": True}},
    {"name": "uppercase hex accepted", "rawBody": base, "signature": sign(base).upper(), "secrets": [SECRET], "expect": {"type": "payout.successful"}},
    {"name": "surrounding whitespace in header accepted", "rawBody": base, "signature": f"  {sign(base)} ", "secrets": [SECRET], "expect": {"type": "payout.successful"}},
    {"name": "missing signature", "rawBody": base, "signature": None, "secrets": [SECRET],
     "expect": {"error": {"class": "SignatureVerificationError", "code": "missing_signature"}, "verifySignature": False}},
    {"name": "malformed signature", "rawBody": base, "signature": "sha256=" + sign(base), "secrets": [SECRET],
     "expect": {"error": {"class": "SignatureVerificationError", "code": "invalid_signature_format"}, "verifySignature": False}},
    {"name": "truncated signature", "rawBody": base, "signature": sign(base)[:63], "secrets": [SECRET],
     "expect": {"error": {"class": "SignatureVerificationError", "code": "invalid_signature_format"}, "verifySignature": False}},
    {"name": "re-serialised body fails (must use raw bytes)", "rawBody": json.dumps(json.loads(spaced), separators=(",", ":")), "signature": sign(spaced), "secrets": [SECRET],
     "expect": {"error": {"class": "SignatureVerificationError", "code": "signature_mismatch"}}},
    {"name": "whitespace-formatted raw body verifies", "rawBody": spaced, "signature": sign(spaced), "secrets": [SECRET],
     "expect": {"type": "payment.completed", "dedupeKey": "payment.completed:order-ref-000000003"}},
    {"name": "unknown event still parses", "rawBody": unknown, "signature": sign(unknown), "secrets": [SECRET],
     "expect": {"type": "unknown", "eventName": "subscription.renewed", "dedupeKey": "subscription.renewed:sub-fixture-1", "data": {"amount": {"$decimal": "99.99"}}}},
    {"name": "webhook amounts are exact", "rawBody": money_body, "signature": sign(money_body), "secrets": [SECRET],
     "expect": {"type": "payment.completed", "data": {"amount": {"$decimal": "12345678901234567.89"}}}},
    {"name": "valid signature but invalid JSON", "rawBody": "not json", "signature": sign("not json"), "secrets": [SECRET],
     "expect": {"error": {"class": "SignatureVerificationError", "code": "invalid_payload"}, "verifySignature": True}},
    {"name": "tolerance off by default accepts old events", "rawBody": base, "signature": sign(base), "secrets": [SECRET],
     "options": {"now": "2027-02-01T00:00:00Z"}, "expect": {"type": "payout.successful"}},
    {"name": "tolerance rejects old events when enabled", "rawBody": base, "signature": sign(base), "secrets": [SECRET],
     "options": {"toleranceSeconds": 300, "now": "2027-01-04T11:00:00Z"},
     "expect": {"error": {"class": "SignatureVerificationError", "code": "timestamp_outside_tolerance"}}},
    {"name": "tolerance accepts fresh events", "rawBody": base, "signature": sign(base), "secrets": [SECRET],
     "options": {"toleranceSeconds": 300, "now": "2027-01-04T10:07:00Z"}, "expect": {"type": "payout.successful"}},
]
files["webhooks/webhooks.json"] = {"name": "webhooks/webhooks", "kind": "webhook",
                                   "description": "Signature verification, parsing and dedupe keys. Signatures are lowercase hex HMAC-SHA256 of the raw body.",
                                   "cases": cases}


def main():
    if os.path.isdir(ROOT):
        for entry in os.listdir(ROOT):
            p = os.path.join(ROOT, entry)
            if os.path.isdir(p):
                shutil.rmtree(p)
    for rel, fx in sorted(files.items()):
        path = os.path.join(ROOT, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w") as f:
            json.dump(fx, f, indent=2)
            f.write("\n")
    print(f"wrote {len(files)} fixture files")


if __name__ == "__main__":
    main()
