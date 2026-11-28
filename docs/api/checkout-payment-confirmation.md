# Checkout payment confirmation — #156

The authenticated SePay webhook funds one immutable checkout session and its
complete seller-instruction plan. Payment commits the receipt, funding and one
CheckoutPaymentConfirmed outbox row together. Commerce commits its idempotent
claim, group payment evidence, eligible child status/history and one OrderPaid
per child together. HTTP 200 acknowledges the webhook before commerce completes.


## Contract and stored data

`POST /api/v1/webhooks/sepay` keeps the #155 raw-body HMAC verification, memo
normalization and native `{"success":true}` acknowledgement. Signature failures
return 401 `PAYMENT_UNAUTHENTICATED`; malformed signed JSON and invalid matched
incoming receipt fields return 400 `PAYMENT_INVALID_WEBHOOK_REQUEST`. The exact
path stays public at gateway and payment-service. Do not send a bearer token.

The SePay transaction id is retained as `payment_transactions.txn_reference`.
`idempotency_key=sepay:{id}` is a durable global receipt identity, protected
against concurrent deliveries before any funding change. Deduplication remains
effective beyond the SRS §2.6 callback-window baseline of 60 minutes; it does not
make an old signed HTTP request pass the separate 300-second authentication
freshness check.

Only an incoming amount equal to the still-PENDING, unexpired session total and
a complete payable instruction plan becomes NORMAL/SUCCESS. Every instruction
becomes PAID with `funded_transaction_id` pointing to that receipt. Amount
mismatch or an unpayable session leaves one UNRECONCILED receipt, one WARN and
no CheckoutPaymentConfirmed. Outgoing transfers and unmatched memos produce no
funding changes. No partial payment is implemented.

Payment calls `RefundService.applyPendingCancellations(orderGroupId)` after
funding, inside the same transaction. An earlier paid-order cancellation stored
in `payment_pending_order_cancellations` creates one REQUESTED refund using
`system:cancel-refund:{orderId}`, writes one OrderRefundRequested and removes its
pending row. Failure rolls the entire receipt/funding/outbox/refund operation back.

CheckoutPaymentConfirmed uses `nexus.payment.events`, Kafka key `orderGroupId`
and envelope aggregate `sessionId`. The payment-specific OutboxEventKeyResolver
selects the group key from the persisted payload; the shared relay preserves
the stored envelope, event id, timestamp and trace. Missing/malformed required
keys remain unpublished for retry. Other payment events retain their aggregate
keys. No shared library contains payment-domain event selection rules.

Commerce checks the envelope/key, buyer, VND currency, exact order membership,
unique instruction/order ids, each share and the total against its own stored
group. It serializes against cancellation by locking the group and child rows
in a consistent order. Repeated envelopes or another envelope for the same
accepted receipt do not duplicate histories/events. CANCELED/EXPIRED groups and
cancelled children are never resurrected. Payment retains financial evidence
and owns compensation.

Commerce migration `V12__order_group_payment_identity.sql` adds nullable
`payment_session_id` and `payment_transaction_id` to its own `order_groups` table.
They are logical UUID references to accepted payment evidence, with no cross-DB
foreign key or payment_db read. The first accepted confirmation binds them in
the same transaction as PAID. A later confirmation with another receipt cannot
overwrite that binding, including one using a different eventId. Existing paid
groups need an explicit historical evidence/backfill decision before replay;
the migration does not invent payment identities for old data.

OrderPaid uses each order's stored warehouse UUID, shipping fee and recipient
snapshot and rebuilds its item list from `order_items`. Money is emitted as
decimal strings with two fractional digits. Address locality codes must equal
the stored values; no catalog, inventory or shipment lookup fills missing data.
Parcel and pickupAddress stay null when unavailable. An incomplete snapshot
must not produce a malformed OrderPaid or commit a partial group transition.
