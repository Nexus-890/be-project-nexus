# Order completion and HTML receipt — #204

Commerce consumes accepted shipment transitions from `nexus.shipment.events`:
`ShipmentPickedUp` moves `PAID -> SHIPPED`; `ShipmentDelivered` moves
`SHIPPED -> DELIVERED -> COMPLETED`. The delivered/completed history rows,
processed marker and one `OrderCompleted` outbox row commit together. The event
includes the child order's HTML receipt for notification-service's #191 email
delivery, omitting the delivery recipient's name, phone and address. Those contact
details remain in the owner's authenticated invoice response. No payment-group
total is copied into each seller receipt.

## Receipt access and email

`GET /api/v1/orders/{orderId}/invoice` requires `ORDER.VIEW` and buyer ownership.
For a completed order, it returns the stored item/pricing snapshots and totals
as `text/html;charset=UTF-8`, with `Cache-Control: no-store` and
`X-Content-Type-Options: nosniff`; it has no JSON envelope.

Another user receives 403 `COMMERCE_FORBIDDEN`, including when they have ADMIN.
Ownership is checked before completion status. An owner's incomplete order
returns 409 `COMMERCE_ORDER_NOT_COMPLETED`; an unknown UUID returns 404
`COMMERCE_ORDER_NOT_FOUND`. Missing authentication or `ORDER.VIEW` is rejected
by the gateway with 401 or 403.

The buyer's order-completed email contains the receipt's items and totals,
without the delivery contact section. The owner-only invoice retains that
section. Product text is HTML-escaped. The stored HTML snapshot is reused on
asynchronous retries; ordinary in-app notification content remains plain text.

`GET /api/v1/notifications` exposes the buyer's `ORDER_COMPLETED` notification;
`GET /api/v1/notifications/{id}/deliveries` exposes its EMAIL delivery and attempt
history. Order completion commits independently of SMTP availability. The
delivery job polls every two seconds with configured backoff and a default
three-attempt budget; an exhausted budget is FAILED. Replaying a completion
envelope does not create a second notification or EMAIL delivery.
