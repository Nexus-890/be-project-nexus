# Auction anti-sniping — #149

An accepted bid inside the last configured minutes adds that many minutes to the
current `end_at`. For example, a bid with two minutes left and the default window
of five minutes moves the deadline from T to T+5 minutes. The window includes its
boundary. PostgreSQL transaction time (`now()`) is shared with the bid admission
check; the application's event clock does not decide whether to extend.

The policy runs after the bid insert and before the outbox write, inside the same
transaction and auction row lock. Errors roll back the price, bid, extension and
outbox together. Refused bids never enter the policy.

## Runtime configuration

Config Server source: `config-service/src/main/resources/config/auction-service.yml`.

| Key under `nexus.auction` | Default | Meaning |
| --- | --- | --- |
| `anti-sniping-enabled` | `true` | Enables extension for accepted bids; SRS 2.6 default. |
| `anti-sniping-extension-minutes` | `5` | Both the remaining-time window and the duration added; SRS 2.6 default. |
| `anti-sniping-max-extension-minutes` | `30` | Maximum cumulative duration after `original_end_at`. Issue #149 requires a finite cap but specifies no default; 30 minutes is the implementation default. |

Minute settings must be positive integers. The final extension can be shorter
than the normal increment: `min(end_at + extension, original_end_at + cap)`.
`original_end_at` is never updated. `extension_count` increases only when the
effective deadline grows. Lowering the cap below an already extended deadline
does not shorten that deadline; it prevents further extension.

Update the Config Server source, then send an authenticated
`POST http://localhost:8084/actuator/refresh` to each auction-service instance.
The shared actuator exposure already includes refresh, and existing service
authentication applies. No new public endpoint or gateway route is added.
`AuctionProperties` is a refresh-scoped JavaBean so the switch, window and cap
are rebound without replacing `BidService` or restarting the application.
