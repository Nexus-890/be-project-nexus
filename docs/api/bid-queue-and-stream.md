# Queued bidding and auction SSE — #253 / #267

Bids use queued acceptance with a 202 receipt and an owner-only result resource.
The implementation uses transactional outbox, EventEnvelope and IdempotentConsumer.

## Delivered behavior

- POST `/api/v1/auctions/{id}/bids`: BUYER + `AUCTION.BID`, UUID `Idempotency-Key`; returns ApiResponse containing `{bidId,status:"QUEUED",requestedAt}` and `Location`. The transaction stores the request and `BidRequested` outbox command together. Format, ACTIVE/time window and seller exclusion run at admission; the minimum price runs in the consumer.
- Matching idempotent retries return the immutable 202 receipt, including after placement, rejection or auction end. A different bidder, auction or numeric amount returns 409 without exposing the original bid.
- GET `/api/v1/auctions/{id}/bids/{bidId}`: BUYER + `AUCTION.BID`; only the original bidder sees QUEUED, PLACED or REJECTED. Another bidder, a wrong auction or unknown bid receives the same `AUCTION_BID_NOT_FOUND` 404. Rejection includes a stable reason and minimum where relevant.
- `nexus.auction.bids` is keyed by auctionId. The consumer first waits for earlier in-flight admissions to commit, releases that admission barrier, then processes within IdempotentConsumer. It serializes processing per auction and drains committed requests in requested_at/id order through the command's bid. POST can still commit while a consumer holds the auction price update transaction.
- Conditional price update, result, requestedAt-based anti-sniping, processed marker and BidPlaced outbox commit together. Scheduler end and settlement wait for eligible QUEUED requests, including an admission not yet visible to a normal SELECT. QUEUED/REJECTED requests cannot become the winner or appear as accepted public history.
- Public GET `/api/v1/auctions/{id}/stream`: named `state` events contain exactly GET/state data, without ApiResponse, and use the auction version as id. First state is immediate; heartbeats run every 15 seconds. Every instance has its own Kafka group; committed events coalesce for 200 ms and refresh the one-second cache, including the anti-sniping endAt.
- Unknown/restricted/deleted auction: 404 before opening. Capacity: 503 `AUCTION_STREAM_BUSY`. Final ENDED/WON/SETTLED/FAILED/CANCELLED/PAYMENT_TIMEOUT state is sent, then the stream closes. Reconnect always receives the current snapshot; historical replay is not required.
- Existing FE SSE/reconnect/two-second polling stays available. Bid submission now waits for terminal status, shows REJECTED.minimum, preserves the key after an uncertain POST, and retries GET only once the bidId is known.

Migration `V10__bid_queue.sql` adds queued bidding after the V8 settlement and
V9 second-chance migrations. Second-chance selection uses only PLACED/OUTBID/WON
bids, excluding queued, rejected and cancelled requests even when their amount
is higher.

## Configuration and infrastructure

`config-service/src/main/resources/config/auction-service.yml` owns:

| Key | Default | Purpose |
| --- | --- | --- |
| `nexus.outbox.relay.fixed-delay` | 100 ms | Low-latency command and state publication; env `AUCTION_OUTBOX_RELAY_DELAY_MS` |
| `nexus.auction.stream.max-connections` | 2000 | Concurrent emitters per instance; env `AUCTION_STREAM_MAX_CONNECTIONS` |
| `nexus.auction.stream.timeout` | 30m | Emitter lifetime |
| `nexus.auction.stream.heartbeat-interval` | 15s | Keep browser stream activity visible |
| `nexus.auction.stream.coalesce-interval` | 200ms | One latest state per event burst |
| `nexus.auction.stream.group-id` | `auction-stream-${random.uuid}` | Must remain distinct per instance |

Provision `nexus.auction.bids` from `infra/local-dev/kafka/topics.conf` before starting the service. A larger partition count distributes different auctions; one auction always uses one key. Outbid and WebSocket are outside this issue.

The gateway has a dedicated public GET stream route at priority -2, disables response timeout and sends X-Accel-Buffering=no / no-cache,no-transform. Concurrent stream capacity is enforced by auction-service, so opening viewers does not consume the normal short-request per-IP quota. The private result path uses AUCTION.BID and preserves the JWT for ownership checks.

nginx (#163): use HTTP/1.1, clear Connection, `proxy_buffering off`, `proxy_cache off`, and `proxy_read_timeout 35m` for `/api/v1/auctions/<uuid>/stream`. Do not buffer/compress the entire response before flushing chunks. Polling remains available when a stream is refused or interrupted.

Private bid-result polling uses the existing auction-read quota (600 requests
per IP per minute by default), separately from the general 100-request POST
quota. Authentication and bidder ownership remain enforced.

## Stream closure at ENDED

The frontend closes its EventSource at ENDED or a terminal status and does not
open one for an already ENDED room. REST state/detail reconciliation and private
winner/order polling retain their existing conditions: ENDED still means the
settlement result is pending.
