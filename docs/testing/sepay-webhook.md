# SePay webhook signature and memo matching — #155 / #156

`POST /api/v1/webhooks/sepay` is public at the gateway and payment-service.
The provider authenticates with `X-SePay-Signature` and `X-SePay-Timestamp`.
Payment/refund APIs keep their existing bearer-token requirements.

## Delivered behavior

The service verifies HMAC-SHA256 using the original body bytes before parsing
JSON or querying a payment session. The unchanged verifier signs the ASCII Unix
timestamp, one `.` byte, then the body, and accepts absolute clock skew up to
300 seconds. Missing, malformed, stale or incorrect authentication returns
`application/problem+json`, 401 `PAYMENT_UNAUTHENTICATED`, with detail
`The webhook signature is invalid`. Signed malformed/null/incompatible JSON
returns 400 `PAYMENT_INVALID_WEBHOOK_REQUEST`.

A nonempty normalized `code` is authoritative, even if it does not match.
Otherwise the service first looks up normalized `content` exactly. If that fails,
it removes one configured leading `SEPAY_TRANSFER_CONTENT_PREFIX` and retries
the exact lookup. Normalization uppercases using `Locale.ROOT` and removes
Unicode whitespace. Only 1–32 uppercase ASCII letters/digits are queried against
`payment_sessions.memo_code`; arbitrary memo substrings are not searched.

An accepted object returns native `{"success":true}`, including a missing,
invalid or unmatched memo. The controller uses `@ProtocolResponse`; this ACK
does not have an `ApiResponse` envelope. A no-match writes exactly one WARN with
the normalized memo, with control characters sanitized and length limited.
Neither the signature header nor the full request body is logged.

Matching alone performs no financial writes. After a successful match, #156
processes incoming receipts idempotently: exact payable-session funding stores
the SUCCESS transaction, funds every instruction and writes one group confirmation
in the same payment transaction. Amount mismatches and unpayable sessions store
UNRECONCILED receipts without a confirmation. Outgoing transfers are acknowledged
without funding. Commerce processes CheckoutPaymentConfirmed asynchronously.
See [checkout payment confirmation](../api/checkout-payment-confirmation.md) for the
payment/commerce checks. A supplied invalid bearer token can still be rejected
by shared security; provider checks should omit the bearer header.

The [payment OpenAPI](../api/openapi/payment-service.yaml) is the wire contract.
The [gateway permissions](../api/gateway-permissions.md) document the exact public
method/path pair; sibling paths, child paths and other methods are not public.

## Automated checks

Use JDK 21. From `be-project-nexus`, install the shared libraries, then run the
focused tests and contract checks:

```powershell
mvn -f lib/pom.xml -DskipTests install
mvn -f payment-service/pom.xml '-Dtest=PaymentMatcherTest,SepayWebhookControllerTest,SepayWebhookConfigurationTest,WebhookSignatureVerifierTest' test
node docs/api/check-contract.mjs
npx --yes @redocly/cli@2.63.0 lint docs/api/openapi/payment-service.yaml
```

The focused controller checks must include the real service security chain:
no bearer plus valid provider authentication succeeds; changing one signature
character returns the service's 401 code. Invalid authentication with malformed
JSON must still return 401, proving that parsing happens later. Matcher cases
cover case/whitespace, authoritative `code`, content fallback, configured prefix,
an exact memo that starts with the configured prefix, and no-match behavior.

For PostgreSQL persistence checks, use Docker Desktop with Linux containers, or
set `PAYMENT_DB_TEST=true` plus `PAYMENT_TEST_DB_URL`,
`PAYMENT_TEST_DB_USERNAME` and `PAYMENT_TEST_DB_PASSWORD` for a dedicated
throwaway database. Never point migration/fixture tests at a shared environment.
The existing support uses PostgreSQL 18 Testcontainers unless external test DB
mode is selected. Run:

```powershell
mvn -f payment-service/pom.xml '-Duser.timezone=UTC' '-Dtest=SepayWebhookPersistenceTest' test
```

The #155 persistence checks exercise matching/signature handling with the financial
confirmation collaborator isolated; they do not prove #156 settlement. Compare
sessions, instructions, transactions and outbox before/after unmatched and
rejected requests; use the #156 integration checks for a real matched receipt. Gateway
integration must forward the exact bytes/headers without a bearer token and
preserve the downstream `PAYMENT_UNAUTHENTICATED` response, rather than return
a gateway authentication error. Run the relevant gateway security tests and
the full payment-service `verify` suite before merging; these commands alone
are instructions, not a record of a completed run.

## Original captured delivery

[ADR-007](../adr/ADR-007-payment-provider.md) records the provider-sent Test Mode
capture and its earlier verifier results. The immutable fixture is
`docs/api/sepay-webhook-sample.json`; Git's path-specific `-text` attribute
preserves the signed bytes on Windows. Do not edit/reformat it, normalize line
endings, reserialize it or regenerate a signature to substitute for the original.

`WebhookCapturedDeliveryTest` is opt-in. In a shell with the matching secret and
original delivery metadata already supplied from their approved local storage,
set these environment variables without printing or committing their values:

- `SEPAY_WEBHOOK_SECRET`: the matching webhook secret.
- `SEPAY_CAPTURE_SIGNATURE`: original `X-SePay-Signature` header.
- `SEPAY_CAPTURE_TIMESTAMP`: original `X-SePay-Timestamp` header.
- `SEPAY_CAPTURE_TEST=true`: explicitly enable the captured-delivery tests.
- `SEPAY_CAPTURE_BODY_PATH` (optional): absolute path to a newer immutable raw
  capture outside Git. If omitted, the historical repository fixture is used.

The secret and original headers are intentionally outside Git. If any input is
missing, an ordinary test run skips these tests; a skipped test is not successful
capture acceptance. An enabled run with missing inputs must fail. From
`be-project-nexus`, run:

```powershell
mvn -f payment-service/pom.xml '-Dtest=WebhookCapturedDeliveryTest' test
```

The historical delivery uses a test-only fixed clock at its original timestamp;
production keeps the current clock and the same freshness check. Assert the
original body/signature succeeds before checking body/signature tampering, so
a stale or invalid baseline cannot make a rejection test pass accidentally.
The captured memo need not match a payment session: a genuine no-match still
returns 200. Use independent synthetic payloads for memo-match cases rather
than modifying this captured body. Test Mode capture evidence does not claim
a Live bank transfer or a staging deployment.

## Runtime configuration

Supply `SEPAY_WEBHOOK_SECRET` to payment-service through the runtime secret
environment. It is required and has no usable default. The application exposes
the exact POST as a public endpoint, and the verifier replaces bearer-token
authentication only for this callback. Keep the same receiving-bank/transfer
prefix configuration used by payment initiation. Configure the provider to send
JSON and HMAC-SHA256 headers; do not send secrets in URLs or request bodies.

For a live HTTP smoke check through the gateway, use a fresh provider delivery
or an independently signed synthetic request with the current timestamp.
Historical headers should fail the production freshness window. Check the
native 200 ACK, downstream signature 401 and one no-match WARN. A no-match or
rejected request leaves DB rows unchanged; a real matched incoming receipt can
fund its checkout under #156. Retain only redacted evidence. No real money transfer is required for
the captured-sample acceptance test.
