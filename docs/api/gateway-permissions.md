# Gateway permissions

The delivered JSON response/error contract introduced by #248 is documented in
[ADR-008](../adr/ADR-008-api-contract.md), the [style guide](style-guide.md), and
[`openapi/`](openapi/). Delivered application operations use `{data,page?}`
and symbolic Problem Details `code` values. The older **#88 draft** below retains
its original scope and historical contract; its former page/error-shape text does
not override #248 for already delivered endpoints. Access-policy rows remain the
source of truth for gateway privilege registration.

This document contains the active gateway policy table and the #88 and #124
API-shape draft contracts below. A draft contract does not expose a runtime endpoint. Every
issue enabling or changing a runtime endpoint must update this document and the endpoint policy
in `config-service/src/main/resources/config/api-gateway.yml` in the same merge
request. `SecurityConfig.java` binds `nexus.security.public-endpoints` and
`nexus.security.protected-endpoints` and applies their method/path rules; it has
no hardcoded endpoint list. Update `SecurityConfig.java` in that MR when matcher
or authorization behavior changes. Owning issues identify endpoint contracts;
listed policies may precede the merge of their service implementations.

`Public` means no bearer token is required; a supplied invalid bearer token is
still rejected. Listed SRS 2.7 privileges must appear verbatim in the JWT
`privileges` claim, with no `ROLE_` or `SCOPE_` prefix. Roles use `ROLE_`.
Downstream services validate JWTs again and enforce ownership/business rules
independently, as required by ADR-006.

#257 introduces role policies using `roles` in `protected-endpoints`; the gateway
accepts any one listed realm role and does not invent an SRS privilege. The owning
service repeats the role check and enforces seller ownership. Callback requests
are public to JWT authentication but require the provider signature downstream.

#261 adds ADMIN-only GET collection policies for payout and seller-bank-account
lists. They read the #257 projections without creating payouts or recomputing fees.

Guest cart #112 adds `POST /api/v1/carts/guest` as public. The four existing
cart read/item policies have `allow-guest: true`: anonymous requests pass to
commerce-service, which checks `ALLOW_GUEST_CART`, the signed `X-Guest-Token`,
ownership and inactivity expiry. Authenticated requests still require the table's
exact privilege at the gateway and service; invalid bearer tokens never fall
back to guest access. GET `/carts/me` additionally requires `CART.CREATE` for
authenticated callers. Pricing, validation, checkout and merge remain protected.
POST `/carts/me/merge` requires `CART.UPDATE` and downstream BUYER role.

Set `ALLOW_GUEST_CART=true` and `CART_GUEST_TOKEN_SECRET` (Base64 of at least
32 random bytes, identical across commerce instances) to enable guests.
`CART_MERGE_ON_LOGIN` defaults true; when false merge returns
`COMMERCE_CART_MERGE_DISABLED`. After the Keycloak callback the frontend submits
the stored token as `{guestToken}` and clears it only after successful merge
or a definitive 404. A catalog 502/503 rolls back the merge and leaves it retryable.
Merge is atomic and one-use, caps duplicate quantities at 999 with
`QUANTITY_CAPPED`, and retains invalid catalog/self-purchase lines in `data.issues`.
Ordinary cart responses include an empty issues array; #188 validation can be
used to refresh catalog findings. A cart does not reserve stock or clamp quantities
to available inventory. `OUT_OF_STOCK` awaits actual inventory integration;
neither merge nor the existing inventory stub proves stock availability.

| Path | Method | Public or required privilege | Owning issue                                            |
|---|---|---|---------------------------------------------------------|
| `/api/v1/vouchers` | GET | Public | #256 — Claimable vouchers |
| `/api/v1/promotions/events` | POST | PROMOTION.EVENT.MANAGE | #256 — Promotions and vouchers |
| `/api/v1/promotions/events` | GET | VOUCHER.VIEW | #256 — Promotions and vouchers |
| `/api/v1/promotions/events/{id}` | GET | VOUCHER.VIEW | #256 — Promotions and vouchers |
| `/api/v1/promotions/events/{id}` | PUT | PROMOTION.EVENT.MANAGE | #256 — Promotions and vouchers |
| `/api/v1/promotions/events/{id}/status` | PATCH | PROMOTION.EVENT.MANAGE | #256 — Promotions and vouchers |
| `/api/v1/promotions/events/{id}/sellers` | GET | PROMOTION.EVENT.MANAGE | #256 — Promotions and vouchers |
| `/api/v1/promotions/event-sellers/{id}` | PATCH | PROMOTION.EVENT.MANAGE | #256 — Promotions and vouchers |
| `/api/v1/promotions/events/{id}/registrations` | POST | PROMOTION.EVENT.REGISTER | #256 — Promotions and vouchers |
| `/api/v1/promotions/events/{id}/registrations/me` | DELETE | PROMOTION.EVENT.REGISTER | #256 — Promotions and vouchers |
| `/api/v1/vouchers/me` | GET | VOUCHER.VIEW | #256 — Promotions and vouchers |
| `/api/v1/vouchers/manage` | GET | VOUCHER.MANAGE | #256 — Promotions and vouchers |
| `/api/v1/vouchers/{id}` | GET | VOUCHER.MANAGE | #256 — Promotions and vouchers |
| `/api/v1/vouchers` | POST | VOUCHER.MANAGE | #256 — Promotions and vouchers |
| `/api/v1/vouchers/{id}` | PUT | VOUCHER.MANAGE | #256 — Promotions and vouchers |
| `/api/v1/vouchers/{id}/status` | PATCH | VOUCHER.MANAGE | #256 — Promotions and vouchers |
| `/api/v1/vouchers/{id}/products` | PUT | VOUCHER.MANAGE | #256 — Promotions and vouchers |
| `/api/v1/vouchers/{id}/sellers` | POST | VOUCHER.MANAGE | #256 — Promotions and vouchers |
| `/api/v1/vouchers/{id}/sellers/me` | DELETE | VOUCHER.MANAGE | #256 — Promotions and vouchers |
| `/api/v1/vouchers/{id}/usages` | GET | VOUCHER.MANAGE | #256 — Promotions and vouchers |
| `/api/v1/vouchers/{id}/claim` | POST | VOUCHER.CLAIM | #256 — Promotions and vouchers |
| `/api/v1/auth/register` | POST | Public | #74 — User registration with a default role             |
| `/api/v1/auth/verification-email` | POST | Public | #210 / #262 — Resend the email verification link (one per address per minute, same answer for unknown addresses) |
| `/api/v1/auth/password-reset` | POST | Public | Forgot password: email a one-time reset link (one per account per minute, same answer for unknown addresses) |
| `/api/v1/auth/password-reset/confirm` | POST | Public | Forgot password: set a new password with the emailed link, then sign out every session |
| `/api/v1/auth/session` | POST | Public | #252 — HttpOnly refresh cookie: sign-in exchange |
| `/api/v1/auth/refresh` | POST | Public | #252 — HttpOnly refresh cookie: renew the access token |
| `/api/v1/auth/logout` | POST | Public | #252 — HttpOnly refresh cookie: sign out |
| `/api/v1/products` | GET | Public | #99 / #220 — Database search, listing type, price ceiling and stable sorting before pagination |
| `/api/v1/products/search` | GET | Public | #215 — Full-text product search |
| `/api/v1/products/discovery` | GET | Public | Home page best sellers and new arrivals |
| `/api/v1/categories` | GET | Public | #215 — Flat category list |
| `/api/v1/products/{id}` | GET | Public | #83 — Product create, update and read                   |
| `/api/v1/categories/{id}` | GET | Public | #80 — Category create, update and read                  |
| `/api/v1/categories/tree` | GET | Public | #81 — Category tree endpoint                            |
| `/api/v1/products/{id}/skus` | GET | Public | #100 — SKU public reads and product visibility          |
| `/api/v1/skus/{id}` | GET | Public | #86 / #100 — SKU reads and product visibility           |
| `/api/v1/users/me` | GET | PROFILE.VIEW | #75 — Own profile: read and update                      |
| `/api/v1/users/me` | PUT | PROFILE.UPDATE | #75 — Own profile: read and update                      |
| `/api/v1/users/me/phone/verification` | POST | PROFILE.UPDATE | #210 / #263 — Send a phone verification code |
| `/api/v1/users/me/phone/verification/confirm` | POST | PROFILE.UPDATE | #210 / #263 — Confirm the phone verification code |
| `/api/v1/users/me/avatar` | POST | PROFILE.UPDATE | Own avatar: multipart `file`, JPEG/PNG/WebP up to 2 MB, stored in Supabase |
| `/api/v1/users/me/avatar` | DELETE | PROFILE.UPDATE | Own avatar: clear the photo and remove the stored object |
| `/api/v1/users/me/password` | POST | PROFILE.UPDATE | Own password: check the current one, set a new one, sign out the other sessions |
| `/api/v1/users/me/reputation` | GET | REPUTATION.VIEW | rating-service — own reputation with rating average and penalty count |
| `/api/v1/users/me/penalties` | GET | REPUTATION.VIEW | rating-service — own reputation changes that lowered the score |
| `/api/v1/users/me/addresses` | GET | PROFILE.VIEW | #210 / #265 — Own address book |
| `/api/v1/users/me/addresses` | POST | PROFILE.UPDATE | #210 / #265 — Own address book |
| `/api/v1/users/me/addresses/{id}` | PUT | PROFILE.UPDATE | #210 / #265 — Own address book |
| `/api/v1/users/me/addresses/{id}` | DELETE | PROFILE.UPDATE | #210 / #265 — Own address book |
| `/api/v1/users/me/addresses/{id}/default` | POST | PROFILE.UPDATE | #210 / #265 — Own address book |
| `/api/v1/users` | GET | USER.LIST | #76 — Admin user list and user by id                    |
| `/api/v1/users` | POST | USER.CREATE | #211 — service also requires ADMIN |
| `/api/v1/users/{id}` | GET | USER.VIEW | Single user by id for back-office lookups such as promotion registrations; ADMIN and SUPPORT_STAFF hold USER.VIEW |
| `/api/v1/users/{id}` | PUT | USER.UPDATE | #211 — ADMIN or SUPPORT_STAFF |
| `/api/v1/users/{id}` | DELETE | USER.DELETE | #211 — service also requires ADMIN |
| `/api/v1/users/{id}/password` | PUT | USER.CHANGE_PASSWORD | #211 — service also requires ADMIN |
| `/api/v1/users/{id}/roles` | PUT | USER.UPDATE | #211 — service also requires ADMIN |
| `/api/v1/users/{id}/unlock` | POST | USER.UPDATE | #211 — ADMIN or SUPPORT_STAFF |
| `/api/v1/roles` | GET | ROLE.LIST | #211 — read-only Keycloak roles; ADMIN or SUPPORT_STAFF |
| `/api/v1/roles/{id}` | GET | ROLE.VIEW | #211 — read-only Keycloak role detail; ADMIN or SUPPORT_STAFF |
| `/api/v1/permissions` | GET | ROLE.VIEW | #211 — read-only Keycloak client roles; ADMIN or SUPPORT_STAFF |
| `/api/v1/system/configs` | GET | SYSTEM.CONFIG.VIEW | #211 — config-service; ADMIN |
| `/api/v1/system/configs/{key}` | PUT | SYSTEM.CONFIG.UPDATE | #211 — config-service; ADMIN |
| `/api/v1/sellers/me` | GET | Roles: SELLER | #257 — Seller's own profile; existing SELLER users are bootstrapped lazily |
| `/api/v1/sellers/me` | PUT | Roles: SELLER | #257 — Own company name and contact phone only |
| `/api/v1/sellers/applications` | POST | Roles: BUYER | #264 — Apply, or re-apply after a rejection |
| `/api/v1/sellers/applications/me` | GET | Roles: BUYER, SELLER | #264 — Own application status; `data` is null when none |
| `/api/v1/sellers/applications` | GET | Roles: ADMIN | #264 — Review queue, filter by `status`, paged |
| `/api/v1/sellers/applications/{userId}/approve` | POST | Roles: ADMIN | #264 — Grants SELLER in Keycloak; a new token carries it |
| `/api/v1/sellers/applications/{userId}/reject` | POST | Roles: ADMIN | #264 — Reason is required and shown to the applicant |
| `/api/v1/payments/seller-bank-accounts` | POST | Roles: SELLER | #257 — Seller identity comes from the authenticated user |
| `/api/v1/payments/seller-bank-accounts` | GET | Roles: ADMIN | #261 — Masked bank-account review list, oldest active UNVERIFIED first |
| `/api/v1/payments/seller-bank-accounts/me` | GET | Roles: SELLER | #257 — Own accounts, masked to last four digits |
| `/api/v1/payments/seller-bank-accounts/{id}` | PUT | Roles: SELLER | #257 — Owning seller only; another seller receives 404 |
| `/api/v1/payments/seller-bank-accounts/{id}/default` | POST | Roles: SELLER | #257 — Owning seller only; one active default |
| `/api/v1/payments/seller-bank-accounts/{id}/verify` | POST | Roles: ADMIN | #257 — Verification or rejection with reason |
| `/api/v1/payments/payouts/me` | GET | Roles: SELLER | #257 — Own automatic payouts |
| `/api/v1/payments/payouts` | GET | Roles: ADMIN | #261 — Filtered automatic payout list, newest first |
| `/api/v1/payments/payouts/{id}` | GET | Roles: SELLER, ADMIN | #257 — Owning seller or ADMIN; includes history |
| `/api/v1/payments/payouts/{id}/retry` | POST | Roles: ADMIN | #257 — FAILED/RETURNED only; required Idempotency-Key |
| `/api/v1/payments/payouts/callbacks/{provider}` | POST | Public | #257 — Signed provider callback; signature checked by payment-service |
| `/api/v1/payments/manual-payouts/capabilities` | GET | Roles: ADMIN, SUPPORT_STAFF | #272 — Role-scoped rollout state and executor capabilities |
| `/api/v1/payments/manual-payouts` | GET | Roles: ADMIN, SUPPORT_STAFF | #272 — MANUAL queue including receipt/dispute review filters |
| `/api/v1/payments/manual-payouts/{payoutId}` | GET | Roles: ADMIN, SUPPORT_STAFF | #272 — Masked detail and authoritative allowed actions |
| `/api/v1/payments/manual-payouts/{payoutId}/readiness-check` | POST | Roles: ADMIN, SUPPORT_STAFF | #272 — Explicit eligibility recheck; no attempt or transfer |
| `/api/v1/payments/manual-payouts/{payoutId}/claims` | POST | Roles: ADMIN, SUPPORT_STAFF | #272 — Exclusive claim; own-seller execution denied downstream |
| `/api/v1/payments/manual-payouts/{payoutId}/attempts/{attemptId}/qr-issuances` | POST | Roles: ADMIN, SUPPORT_STAFF | #272 — Owning executor commits one frozen instruction |
| `/api/v1/payments/manual-payouts/{payoutId}/attempts/{attemptId}/qr` | GET | Roles: ADMIN, SUPPORT_STAFF | #272 — Private PNG for owning executor only; no business writes |
| `/api/v1/payments/manual-payouts/{payoutId}/attempts/{attemptId}/release` | POST | Roles: ADMIN, SUPPORT_STAFF | #272 — Unissued owner release or explicit Admin intervention |
| `/api/v1/payments/manual-payouts/{payoutId}/attempts/{attemptId}/evidence` | POST | Roles: ADMIN, SUPPORT_STAFF | #272 — Private file upload, ownership and matching IDs checked downstream |
| `/api/v1/payments/manual-payouts/{payoutId}/attempts/{attemptId}/evidence/{evidenceId}` | GET | Roles: ADMIN, SUPPORT_STAFF | #272 — Private bytes for owning executor or Admin reconciliation |
| `/api/v1/payments/manual-payouts/{payoutId}/attempts/{attemptId}/confirmation` | POST | Roles: ADMIN, SUPPORT_STAFF | #272 — Staff transfer attestation; never bank verification |
| `/api/v1/payments/manual-payouts/{payoutId}/attempts/{attemptId}/problems` | POST | Roles: ADMIN, SUPPORT_STAFF | #272 — Report uncertainty or post-success exception on own attempt |
| `/api/v1/payments/manual-payouts/{payoutId}/attempts/{attemptId}/resolution` | POST | Roles: ADMIN | #272 — Financial reconciliation/correction with explicit reason and proof |
| `/api/v1/payments/manual-payouts/{payoutId}/attempts/{attemptId}/receipt-disputes/{disputeId}/reviews` | POST | Roles: ADMIN | #272 — Nonfinancial review; cannot confirm receipt as seller |
| `/api/v1/payments/manual-payouts/{payoutId}/retries` | POST | Roles: ADMIN | #272 — Explicit retry after reconciliation under the same payout |
| `/api/v1/payments/payouts/{payoutId}/manual-attempts/{attemptId}/receipt-confirmations` | POST | Roles: SELLER | #272 — Owning seller acknowledges receipt; no financial posting |
| `/api/v1/payments/payouts/{payoutId}/manual-attempts/{attemptId}/receipt-disputes` | POST | Roles: SELLER | #272 — Owning seller reports a receipt dispute; no payment or requeue |
| `/api/v1/products` | POST | PRODUCT.CREATE | #83 — Product create, update and read                   |
| `/api/v1/products/mine` | GET | PRODUCT.LIST | #99 — Product lists                                     |
| `/api/v1/products/mine/{id}` | GET | PRODUCT.LIST | Back-office demo (issue TBD) — SELLER reads own nondeleted product, including DRAFT/INACTIVE; another seller receives 404 downstream |
| `/api/v1/products/{id}` | PUT | PRODUCT.UPDATE | #83 — Product create, update and read                   |
| `/api/v1/products/{id}/status` | PATCH | PRODUCT.UPDATE | #84 — Product status workflow                           |
| `/api/v1/products/{id}` | DELETE | PRODUCT.DELETE | #85 — Product soft delete                               |
| `/api/v1/categories` | POST | CATEGORY.CREATE | #80 — Category create, update and read                  |
| `/api/v1/categories/{id}` | PATCH | CATEGORY.UPDATE | #80 — Category create, update and read                  |
| `/api/v1/categories/{id}` | DELETE | CATEGORY.DELETE | #82 — Category delete guard                             |
| `/api/v1/products/{id}/skus` | POST | PRODUCT.UPDATE | #86 — SKU create, update and read                       |
| `/api/v1/products/{id}/images` | POST | PRODUCT.UPDATE | #122 — Product image upload; service requires SELLER and product ownership |
| `/api/v1/products/{id}/images/{imageId}` | DELETE | PRODUCT.UPDATE | #123 — Delete an image; service requires SELLER and product ownership |
| `/api/v1/products/{id}/images/order` | PUT | PRODUCT.UPDATE | #123 — Reorder images; service requires SELLER and product ownership |
| `/api/v1/skus/{id}` | PUT | PRODUCT.UPDATE | #86 — SKU create, update and read                       |
| `/api/v1/carts/me` | GET | CART.VIEW | #110 — Cart: get-or-create and add item                 |
| `/api/v1/carts/guest` | POST | Public | #112 — Guest owner cart creation |
| `/api/v1/carts/me/merge` | POST | CART.UPDATE | #112 — One-use guest merge; service also requires BUYER |
| `/api/v1/carts/me/items` | POST | CART.UPDATE | #110 — Cart: get-or-create and add item                 |
| `/api/v1/carts/me/items/{id}` | PUT | CART.UPDATE | #111 — Cart: update and remove item                     |
| `/api/v1/carts/me/items/{id}` | DELETE | CART.REMOVE_ITEM | #111 — Cart: update and remove item                     |
| `/api/v1/notifications` | GET | NOTIFICATION.VIEW | #108 — Notification list and unread count |
| `/api/v1/notifications/unread-count` | GET | NOTIFICATION.VIEW | #108 — Notification list and unread count |
| `/api/v1/notifications/preferences` | GET | NOTIFICATION.VIEW | Notification settings — current subject only; mandatory transactional channels cannot be disabled |
| `/api/v1/notifications/preferences` | PUT | NOTIFICATION.MANAGE_PREFERENCE | Notification settings — update own optional channels |
| `/api/v1/notifications/stream` | GET | NOTIFICATION.VIEW | Authenticated SSE inbox revision; current subject only |
| `/api/v1/notifications/deliveries` | GET | Roles: ADMIN, SUPPORT_STAFF | Delivery administration, read-only; downstream also requires NOTIFICATION.VIEW |
| `/api/v1/notifications/deliveries/{id}` | GET | Roles: ADMIN, SUPPORT_STAFF | Delivery attempts for administration, read-only; downstream also requires NOTIFICATION.VIEW |
| `/api/v1/notifications/{id}/read` | PATCH | NOTIFICATION.VIEW | #109 — Mark own notification as read |
| `/api/v1/notifications/read-all` | PATCH | NOTIFICATION.VIEW | #109 — Mark all own notifications as read |
| `/api/v1/system/health` | GET | SYSTEM.HEALTH.VIEW | #193 — Service and broker health; ADMIN and SUPPORT_STAFF |
| `/api/v1/system/health/brokers` | GET | SYSTEM.HEALTH.VIEW | #193 — Broker health with failure and recovery times |
| `/api/v1/notifications/{id}/deliveries` | GET | NOTIFICATION.VIEW | #191 — Email channel and notification delivery retry |
| `/api/v1/orders` | POST | ORDER.CREATE | #113 — Order creation from a cart; service also requires CHECKOUT.START |
| `/api/v1/orders/{id}/shipping-confirmation` | POST | CHECKOUT.START | #172 — BUYER winner only; PENDING auction order and linked hold; same-address replay |
| `/api/v1/payments` | POST | CHECKOUT.START | #121 — Buyer reads own order group's immutable payment session |
| `/api/v1/orders/{id}/history` | GET | ORDER.VIEW | #116 — Order state machine and status history |
| `/api/v1/orders/dead-letters/replay` | POST | Roles: ADMIN | Commerce DLT replay — lists `nexus.commerce.dlq` or republishes named events to their original topic with the original key; actor logged |
| `/api/v1/orders` | GET | ORDER.LIST | #117 — Order read endpoints; the caller's own orders only |
| `/api/v1/orders/manage` | GET | ORDER.LIST | #190 — All orders; service additionally requires ADMIN or SUPPORT_STAFF |
| `/api/v1/orders/sales` | GET | ORDER.LIST | #190 — Seller orders; service additionally requires SELLER and JWT seller ownership |
| `/api/v1/orders/manage/summary` | GET | ORDER.LIST | Backoffice dashboard — order counts and daily revenue for every seller; service additionally requires ADMIN or SUPPORT_STAFF |
| `/api/v1/orders/sales/summary` | GET | ORDER.LIST | Seller dashboard — the caller's own order counts, daily revenue and snapshotted cost/gross profit with coverage counts; service additionally requires SELLER |
| `/api/v1/orders/groups/{id}` | GET | ORDER.VIEW | #138 — The complete order group; service requires its buyer owner or ADMIN |
| `/api/v1/orders/{id}` | GET | ORDER.VIEW | #117 — Order read endpoints; the owner or ADMIN |
| `/api/v1/orders/{id}/invoice` | GET | ORDER.VIEW | #204 — Completed-order HTML receipt; the buyer owner only |
| `/api/v1/orders/{id}/cancel` | POST | ORDER.CANCEL | #189 — Order cancellation; the buyer, ADMIN or SUPPORT_STAFF |
| `/api/v1/carts/me/pricing` | GET | CART.VIEW | CRT-05 — Read-only cart pricing |
| `/api/v1/carts/me/validate` | POST | CART.VIEW | CRT-06 — Read-only cart validation |
| `/api/v1/checkout/preview` | POST | CHECKOUT.START | ORD-02 — Read-only checkout preview |
| `/api/v1/webhooks/sepay` | POST | Public | #155 — payment-service; provider authentication remains downstream |
| `/api/v1/webhooks/carriers/ghn` | POST | Public | #203 / #245 — shipment-service; owner-confirmed GHN callback |
| `/api/v1/webhooks/carriers/ghtk` | POST | Public | #203 / #245 — shipment-service; owner-confirmed GHTK callback |
| `/api/v1/shipping/provinces` | GET | Public | #201 — danh mục GHN v3 hai cấp; chỉ trả tỉnh/thành phố đang hoạt động; shipment-service cũng cho phép truy cập không JWT |
| `/api/v1/shipping/wards` | GET | Public | #201 — bắt buộc provinceCode v3; chỉ trả phường/xã đang hoạt động thuộc đúng tỉnh/thành phố |
| `/api/v1/payments` | GET | ORDER.REFUND | #207 — payment-service; service enforces actor and order visibility |
| `/api/v1/refunds` | POST | ORDER.REFUND | #247 — payment-service; funded amount and idempotency enforced downstream |
| `/api/v1/refunds` | GET | ORDER.REFUND | #247 — payment-service; order visibility enforced downstream |
| `/api/v1/refunds/{id}/complete` | POST | ORDER.REFUND | #247 — payment-service; manual transfer confirmation enforced downstream |
| `/api/v1/refunds/{id}/evidence` | POST | ORDER.REFUND | Refund evidence — private transfer proof with bank reference; at most 3 files while REQUESTED |
| `/api/v1/refunds/{id}/evidence/{evidenceId}` | GET | ORDER.REFUND | Refund evidence — private bytes of one stored proof |
| `/api/v1/refunds/{id}/transfer-qr` | GET | ORDER.REFUND | Refund recipient — VietQR PNG for an open refund to the buyer's refund account |
| `/api/v1/payments/refund-account/me` | GET | PROFILE.VIEW | Refund recipient — own refund bank account, masked |
| `/api/v1/payments/refund-account/me` | PUT | PROFILE.UPDATE | Refund recipient — save or replace own refund bank account |
| `/api/v1/shipping/quotes` | POST | SHIPPING.QUOTE | #201 — shipment-service |
| `/api/v1/carriers` | GET | SHIPPING.QUOTE | #201 — shipment-service; SHP-11 |
| `/api/v1/carriers/performance` | GET | SHIPPING.VIEW_SHIPMENT | Carrier performance — shipment-service; ADMIN or SUPPORT_STAFF downstream; success rate and average delivery time per carrier for shipments created in [from, to) |
| `/api/v1/shipments` | POST | SHIPPING.CREATE_SHIPMENT | #202 — shipment-service; manual creation additionally requires ADMIN or SUPPORT_STAFF downstream |
| `/api/v1/shipments` | GET | SHIPPING.VIEW_SHIPMENT | #202 — shipment-service; own-order visibility enforced downstream |
| `/api/v1/shipments/{id}` | GET | SHIPPING.VIEW_SHIPMENT | #202 — shipment-service; own-order visibility enforced downstream |
| `/api/v1/shipments/{id}/history` | GET | SHIPPING.VIEW_SHIPMENT | #203 — paginated tracking audit; buyer/seller ownership enforced downstream |
| `/api/v1/shipments/{id}/tracking` | GET | SHIPPING.VIEW_SHIPMENT | #206 / #203 — shipment-service; persisted tracking/history read delivered for the buyer order page; own-order visibility enforced downstream |
| `/api/v1/shipments/{id}/status` | PATCH | SHIPPING.UPDATE_STATUS | #203 — shipment-service |
| `/api/v1/shipments/{id}/override` | POST | SHIPPING.MANUAL_OVERRIDE | #203 — shipment-service; reason required downstream |
| `/api/v1/ratings` | POST | REPUTATION.RATE | #212 — rating-service; completed-order eligibility checked downstream |
| `/api/v1/orders/{id}/confirm-receipt` | POST | ORDER.VIEW | #258 / #220 — BUYER role and own-order checks downstream; locked DELIVERED → COMPLETED; repeated confirmation returns 409 COMMERCE_ORDER_NOT_DELIVERED |
| `/api/v1/orders/{id}/receipt-issue` | POST | ORDER.VIEW | #258 / #220 — BUYER role and own-order checks; persist a receipt issue under the completion lock and pause completion until D11 resolution |
| `/api/v1/ratings` | GET | REPUTATION.VIEW | #212 — rating-service; userId is a query parameter |
| `/api/v1/reputations/{userId}` | GET | REPUTATION.VIEW | #213 — rating-service |
| `/api/v1/reputations/{userId}/adjustments` | POST | USER.REPUTATION.ADJUST | #213 — rating-service; reason and score bounds checked downstream |
| `/api/v1/reputations/{userId}/history` | GET | USER.REPUTATION.VIEW | #213 — rating-service |
| `/api/v1/reputations/{userId}/restrictions` | GET | REPUTATION.VIEW | Own restrictions, or ADMIN/SUPPORT_STAFF with USER.REPUTATION.VIEW downstream |
| `/api/v1/reputations/{userId}/restrictions` | POST | USER.REPUTATION.ADJUST | ADMIN downstream; temporary BID/SELL restriction with required reason |
| `/api/v1/reputations/{userId}/restrictions/{id}` | DELETE | USER.REPUTATION.ADJUST | ADMIN downstream; revocation retains audit and requires reason |
| `/api/v1/ratings/{id}/disputes` | POST | REPUTATION.RATE | Rated subject only; caller cannot dispute another user's rating |
| `/api/v1/ratings/disputes` | GET | USER.REPUTATION.VIEW | ADMIN or SUPPORT_STAFF downstream; paginated dispute queue |
| `/api/v1/ratings/disputes/{id}` | PATCH | USER.REPUTATION.ADJUST | ADMIN downstream; approve/hide/recalculate or reject, with audit reason |
| `/api/v1/auctions` | POST | AUCTION.CREATE | #140 — Create as SELLER; `sellerId` comes from the JWT subject |
| `/api/v1/auctions/{id}/bids` | POST | AUCTION.BID | #253 — Accept a QUEUED bid with 202 as BUYER; the bidder cannot be the auction seller. Required UUID `Idempotency-Key`; replay requires the original bidder, auction and numeric amount; a different amount returns 409 |
| `/api/v1/auctions/{id}/schedule` | POST | AUCTION.UPDATE | #144 — Owner with SELLER role publishes a CREATED auction |
| `/api/v1/auctions/mine` | GET | AUCTION.LIST | #198 |
| `/api/v1/auctions/{id}/second-chance-offers` | GET | AUCTION.LIST | #208 — SELLER owner; read-only candidate/history |
| `/api/v1/auctions/{id}/second-chance-offers` | POST | AUCTION.UPDATE | #208 — SELLER owner; one open offer, server chooses bidder/amount |
| `/api/v1/auctions/offers/me` | GET | AUCTION.VIEW_BID_HISTORY | #208 — BUYER own offers only |
| `/api/v1/auctions/offers/{offerId}/accept` | POST | AUCTION.BID | #208 — offered BUYER only, unexpired and stock confirmed |
| `/api/v1/auctions/offers/{offerId}/decline` | POST | AUCTION.BID | #208 — offered BUYER only, unexpired; no penalty |
| `/api/v1/auctions/manage` | GET | AUCTION.LIST | #260 — Back-office list of every status and visibility; service additionally requires ADMIN or SUPPORT_STAFF |
| `/api/v1/auctions/manage/{id}` | GET | AUCTION.VIEW | #260 — Back-office read of any non-deleted auction; service additionally requires ADMIN or SUPPORT_STAFF |
| `/api/v1/auctions/manage/{id}/state` | GET | AUCTION.VIEW | #260 — Uncached live state of any non-deleted auction; service additionally requires ADMIN or SUPPORT_STAFF |
| `/api/v1/auctions/manage/{id}/status-history` | GET | AUCTION.VIEW | Status timeline of any non-deleted auction; service additionally requires ADMIN or SUPPORT_STAFF |
| `/api/v1/auctions/manage/{id}/bids` | GET | AUCTION.VIEW_BID_HISTORY | #260 — Masked bid history of any non-deleted auction; service additionally requires ADMIN or SUPPORT_STAFF |
| `/api/v1/bids/mine` | GET | AUCTION.VIEW_BID_HISTORY | #198; nullable orderId/paymentDueAt/finalPrice are visible only to the recorded winner in WON/SETTLED/PAYMENT_TIMEOUT |
| `/api/v1/auctions/{id}` | PUT | AUCTION.UPDATE | #197/#260 — SELLER owner or any ADMIN, CREATED/SCHEDULED before startAt |
| `/api/v1/auctions/{id}/cancel` | POST | AUCTION.CANCEL | #197 — SELLER owner with no valid bids |
| `/api/v1/auctions/{id}/admin-cancel` | POST | AUCTION.ADMIN_CANCEL | #197 — ADMIN; CREATED/SCHEDULED/ACTIVE/ENDED/WON only |
| `/api/v1/auctions` | GET | Public | #143 — PUBLIC, non-deleted auctions; status defaults to ACTIVE, endAt ascending |
| `/api/v1/auctions/{id}` | GET | Public | #143 — PUBLIC, non-deleted auction; hidden and missing rows return 404 |
| `/api/v1/auctions/{id}/stream` | GET | Public | #253/#267 — SSE snapshots, heartbeat, bounded connections |
| `/api/v1/auctions/{id}/bids/{bidId}` | GET | AUCTION.BID | #253 — BUYER owner only; another bidder or auction returns 404 |
| `/api/v1/auctions/{id}/state` | GET | Public | #168 — One-second data cache and fresh server time. Public, non-deleted auction only |
| `/api/v1/auctions/{id}/bids` | GET | Public | #168 — Paginated bids with masked names. Public, non-deleted auction only |
| `/api/v1/inventory` | GET | Public | #132 — inventory-service; `skuIds` query, at most 100; returns `skuId` and `available` only |
| `/api/v1/inventory/{id}` | GET | Public | #132 — inventory-service; `{id}` is the SKU id; a UUID only, so `/inventory/reservations` and other literal paths stay protected |
| `/api/v1/event-logs` | GET | EVENT_LOG.VIEW | #192 — Event log consumer and audit log |
| `/api/v1/event-logs/{id}` | GET | EVENT_LOG.VIEW_DETAIL | #192 — Event log consumer and audit log |
| `/api/v1/audit-logs` | GET | AUDIT_LOG.VIEW | #192 — Event log consumer and audit log |
| Any other path | Any other method/path pair | Token required; add the SRS privilege before exposing a new endpoint | Gateway JWT filter and permit list; future owning issue |

PAY-01 is owned by payment-service at `POST /api/v1/payments` (#121), with
the Buyer actor and `CHECKOUT.START` privilege. Its explicit issue contract is
HTTP 201 with `ApiResponse<PaymentInitResponse>` and numeric whole-VND `data.amount`.
See `openapi/payment-service.yaml`. The old per-order payment operation in
the #88 commerce mock is superseded; it is not a runtime payment endpoint.

`GET /api/v1/users/{id}` (#76) has no row on purpose: a caller may read their own
record without `USER.VIEW`, which the gateway cannot decide. Any valid token passes
the gateway and user-service allows the caller's own id or `USER.VIEW`.

Role-only endpoints have no SRS 2.7 privilege, so they have no row in the table
above: any valid token passes the gateway and the owning service checks the role.

| Method | Path | Gateway | Service rule | Owning issue |
|---|---|---|---|---|
| POST | `/api/v1/inventory/intake` | token only | Service requires ADMIN | #130 — Inventory balance and stock intake |
| POST | `/api/v1/inventory/reservations` | token only | Service requires BUYER; commerce-service forwards the buyer token | #134 — Reserve stock with a conditional update |
| POST | `/api/v1/inventory/reservations/{id}/confirm` | not routed | Service requires ADMIN; the OrderPaid consumer calls the service method in-process | #136 — Confirm and release a reservation |
| POST | `/api/v1/inventory/reservations/{id}/release` | not routed | Service requires ADMIN; the OrderCancelled consumer calls the service method in-process | #136 — Confirm and release a reservation |
| GET | `/api/v1/inventory/reservations` | token only | Service requires ADMIN or SUPPORT_STAFF | #200 — Inventory support reads and stock adjustment |
| GET | `/api/v1/inventory/reservations/fulfillment` | token only | Service requires ADMIN, or SELLER owning every SKU of the order | Pick and pack — fulfilment steps of one seller order |
| POST | `/api/v1/inventory/reservations/{id}/pick` | token only | Service requires ADMIN, or SELLER owning the SKU; CONFIRMED only; writes one PICK ledger row | Pick and pack |
| POST | `/api/v1/inventory/reservations/{id}/ship` | token only | Service requires ADMIN, or SELLER owning the SKU; after pick; writes one SHIP ledger row | Pick and pack |
| GET | `/api/v1/inventory/balances` | token only | Service requires ADMIN, or SELLER with `skuId` of a SKU whose product catalog-service shows with the caller as `sellerId` | #200 — Inventory support reads and stock adjustment |
| POST | `/api/v1/inventory/adjustments` | token only | Service requires ADMIN; writes one ADJUSTMENT ledger row with the reason | #200 — Inventory support reads and stock adjustment |
| GET | `/api/v1/inventory/movements` | token only | Service requires ADMIN or SUPPORT_STAFF | #200 — Inventory support reads and stock adjustment |

`not routed` means the inventory route leaves the path out: with a valid token the
gateway answers 404 and nothing reaches inventory-service, without a token it answers
401 like any other unknown path.

## Order management and sales (#190)

Both order-list operations require `ORDER.LIST` at the gateway and service. They
also enforce the role restrictions defined by ORD-10 and ORD-11 downstream:
`/api/v1/orders/manage` requires either `ADMIN` or `SUPPORT_STAFF`, while
`/api/v1/orders/sales` requires `SELLER`. A `BUYER` with `ORDER.LIST` still receives
403 on both paths. The gateway's single-privilege rows do not replace those role
checks. `/api/v1/orders` retains its existing caller-as-buyer scope for every role.

The management list reads all orders when no filter is supplied. Optional
`userId` (buyer), `sellerId`, `status`, `orderType`, `from` and `to` filters combine
with AND. The sales list supports `status`, `from` and `to`; its `seller_id` is
always the validated JWT subject, so a caller cannot select another seller.
Both lists use inclusive `createdAt` bounds expressed as ISO-8601 timestamps with
an offset. Encode a positive offset's `+` as `%2B` in a URL, or use `Z` for UTC.
`from > to` returns 400 `COMMERCE_INVALID_ORDER_FILTER`. Paging is zero-based with
`page=0`, `size=10`, a size limit of 1–100, and newest-first ordering by
`createdAt DESC, orderNumber DESC`. Invalid paging also returns
`COMMERCE_INVALID_ORDER_FILTER`; malformed UUID/enum/date parameters retain the
shared `INVALID_PARAMETER` Problem Details response. A page beyond the result set
returns 200 with empty `data` and the actual `page` totals.

## Service split integration (#245)

The table above is the **active gateway configuration**, including policies
registered ahead of their downstream implementation. It does not assert that a
feature API exists. Payment initiation (#121) and SePay signature/memo matching
(#155) are implemented; SePay settlement remains separate work. Carrier callbacks
(#203), shipping (#201/#202), payment reads/refunds
(#207/#247), and rating/reputation (#212/#213) require their owning implementations
for live business acceptance. The older API-shape drafts below do not add runtime policies.

| Destination | Owned paths |
|---|---|
| `lb://payment-service` | payments, refunds, and the exact `/api/v1/webhooks/sepay` path |
| `lb://shipment-service` | shipments, shipping, carriers, and `/api/v1/webhooks/carriers/**` |
| `lb://rating-service` | ratings and reputations |
| `lb://inventory-service` | inventory and warehouses |

Business prefixes in this table are under `/api/v1/` and include their base path
and descendants. Routing and public access are separate: the carrier callback
prefix has one owner, but only the two explicit POST paths above bypass bearer
authentication. No catch-all webhook route or public policy exists.

**SePay callback (#155):** `POST /api/v1/webhooks/sepay` is also explicitly public
in payment-service's `nexus.security.public-endpoints`. The service verifies
`X-SePay-Signature` and `X-SePay-Timestamp` against the original body bytes before
parsing JSON or looking up the memo. Invalid signatures return service Problem
Details with `PAYMENT_UNAUTHENTICATED` (401), including requests without a bearer
token. Accepted callbacks return native `{"success":true}` (200), including
unmatched memos and duplicate deliveries. Matched incoming receipts are processed
by #156: exact payable-session funding and its CheckoutPaymentConfirmed outbox
row commit atomically; mismatched or unpayable receipts are UNRECONCILED. Commerce
processes the group confirmation asynchronously, without inventory writes here.
The [delivered payment contract](openapi/payment-service.yaml) documents the
request, acknowledgement and errors; the [test guide](../testing/sepay-webhook.md)
covers local and captured-delivery verification. The earlier #245 fixture tests
below remain routing evidence, separate from actual SePay endpoint tests.

**Carrier callback contract (#203 / #245):** the local endpoint catalogue
(`Endpoints!F132:G132`) defines POST `/api/v1/webhooks/carriers/{carrier}`.
SRS 2.6 and the BR workbook's `Config & Validation!A43:B44` name GHN and GHTK.
#203's owner confirmed on 2026-11-05 that the concrete callbacks are exactly
`POST /api/v1/webhooks/carriers/ghn` and
`POST /api/v1/webhooks/carriers/ghtk`, with lowercase carrier names. These are the
only supported public expansions of the template. Uppercase names, other carriers, child paths and
other HTTP methods receive no public exception. Provider signatures/tokens and
payload validation remain in shipment-service; SePay verification remains in
payment-service. Public does not mean the payload is trusted.

`POST /api/v1/payments` takes `{orderGroupId}` and requires `CHECKOUT.START`
(#121 / !100). The former commerce draft `/api/v1/orders/{id}/payment` is obsolete
and has no gateway route. Schema tables do not create extra HTTP APIs.
For GET payments, query parameters do not select a gateway policy: #207's
`ORDER.REFUND` list policy also applies to `?orderId=...`. The #207 owner must
reconcile any buyer-read exception before exposing it; the gateway cannot infer
ownership from an ID or query string.

Inventory/warehouse routes require a valid token through the fallback. SRS 2.7
defines no `INVENTORY.*` or `WAREHOUSE.*` privileges; no invented privilege or
draft public stock endpoint is enabled here. Owning contracts must register any
future privilege/public changes and enforce service-side roles and business
authorization. The unmerged #124 draft does not override #245's protected boundary.

`/internal/v1/**`, `/realms/**` and `/admin/realms/**` have no gateway route,
including for authenticated callers. #238's merged auth cutover is retained: legacy login/JWKS policies are absent;
Keycloak endpoints are accessed directly and are not gateway proxy routes.

Commerce reads SKU metadata and private costs together from Catalog when creating
standard or auction orders. This endpoint remains outside gateway routing and public policies:

| Method | Direct service path | Access | Success | Errors |
| --- | --- | --- | --- | --- |
| GET | `/internal/v1/catalog/skus/{id}` | `CATALOG.COST.READ`, `service_account=true`, `azp=nexus-commerce-service` | 200 | 400, 401, 403, 404 |

The Commerce machine token is provisioned by `commerce-cost-client.json` and the
existing Keycloak seed command. Buyer and seller user tokens cannot read private
costs, and public SKU/order responses do not include the cost snapshot.

The gateway retains the merged #236/#237 realm, issuer/JWKS, flat claims and
matching downstream trust configuration. #238's removal of legacy login/JWKS
public policies is preserved. Payment initiation #121 is implemented on develop;
its policy and route are registered once. Callback and other feature APIs still
require their owning implementations.

## Matching and JWT contract

- Exactly thirteen method/path pairs are public. No public `/**`, method-less rule,
  or implicit public HEAD/OPTIONS, Swagger or Actuator exception. TRACE is rejected
  earlier by Spring Security's HTTP firewall with 400, never forwarded.
- `{id}` is a UUID. UUID-constrained matchers keep `/products/mine`
  and future literal paths from
  inheriting public product-detail access. Category `tree` has its own public row.
- Category updates use PATCH in the current controller; the external endpoint
  catalogue says PUT. A later contract change must update both files.
- RS256 only; issuer defaults to `http://localhost:18080/realms/nexus` (#237);
  audience includes `nexus-services`; `exp`
  is mandatory. Expiry and `nbf` retain Spring Security's 60-second clock skew.
- JWT segments must use canonical unpadded base64url. A changed last character
  is rejected even when only unused encoding bits, not signature bytes, change.
- Config Server's `spring.security.oauth2.resourceserver.jwt.jwk-set-uri` points
  directly at `http://localhost:18080/realms/nexus/protocol/openid-connect/certs`.
  Override `KEYCLOAK_ISSUER_URI` and `KEYCLOAK_JWK_SET_URI` for the deployment network.
  The reactive decoder caches
  public keys; validation does not call the login API or loop through gateway.
- Missing/invalid tokens return 401 `application/problem+json` with `type`,
  `title`, `status`, `detail`, `instance`, `code: UNAUTHENTICATED`, and
  `WWW-Authenticate: Bearer`. Missing privileges return 403 with `code: FORBIDDEN`
  in the same JSON format. Details never echo tokens or decoder exceptions.
  `traceId` uses the active tracing span and is omitted when tracing is unavailable.
- No security session is created. Existing routes forward the bearer header;
  authenticated unknown paths keep the existing route/fallback behavior.

## Verification

From `be-project-nexus/api-gateway`, run `./mvnw verify` using Java 21.
Tests use real RS256 tokens and a local HTTP JWKS fixture, not a mocked decoder.
A real gateway HTTP route forwards accepted requests to an instrumented HTTP
service; rejected requests leave its request log empty. Tests cover all thirteen
public pairs, other methods, listed privileges, invalid tokens, and fallback.
The permission test binds the same YAML properties consumed by `SecurityConfig`
and compares all explicit rows (including privileges) in both directions. It also
independently checks the thirteen public pairs. Newly public undocumented pairs,
stale document rows, duplicates, and missing owners fail.
Configuration-binding tests verify that changed paths/privileges are honored;
invalid methods, missing paths/privileges, and duplicate policies are rejected.
This follows Vinh's configuration-driven public endpoint pattern in commits
`131e7f3` (`NexusSecurityProperties` and `SecurityAutoConfiguration`) and `3fce9d5`
(`user-service.yml`), while keeping the gateway reactive and its public list exact.

Fixtures prove gateway behavior, not the existence of unmerged service endpoints.
Live registration, Keycloak sign-in, product and profile acceptance require their owning issues,
running services, test data, and matching downstream permit/privilege rules.

The #245 HTTP tests now import production `RouteConfig` and use LoadBalancer with
separate instrumented fixtures for the four new service identities. They check
base/child prefixes, destination isolation, 401/403 without forwarding, all thirteen
public pairs, internal/Keycloak/obsolete payment paths not forwarding, and 429 with
Retry-After. A test-only HMAC callback protocol verifies raw-body/header forwarding
and preserves downstream 401; actual SePay/GHN/GHTK verification remains #155/#203.

Validation on 2026-11-05 with Java 21 after integrating origin/develop `cfe10df`:
gateway `verify` passed 55 tests (24 in SecurityConfigTest and 7 in
GatewayPermissionsTest); Config Server `verify` passed 5 tests, with zero
failures/errors/skips. `node docs/api/check-contract.mjs` passed all 46 delivered
operations; the former #111 documentation gap has been fixed on develop.

Live acceptance on the same integrated baseline passed using the real merged
Keycloak realm, Config Server, Gateway, Catalog and Payment services, with isolated
PostgreSQL databases. A genuine buyer token produced payment 201 for its owned
session; absent bearer produced gateway 401, and a genuine seller token without
CHECKOUT.START produced gateway 403. The buyer's access to another owner's plan
returned service code PAYMENT_SESSION_ACCESS_DENIED (403); an expired plan returned
PAYMENT_SESSION_NOT_PAYABLE (409). Real Keycloak tokens without audience and
legacy-key/issuer tokens were rejected. Catalog creation persisted the seller
from the validated JWT. All isolated containers/processes were cleaned up.

Reproduce from the backend root with Java 21, Docker and OpenSSL on PATH, after
building current Config Server, Gateway, Catalog and Payment jars:
`python docs/security-keycloak/test-token-trust.py --service-split --evidence-dir <empty-directory>`.
The harness emits sanitized summary.log/evidence.json without bearer tokens or
passwords. Payment plans are direct database fixtures: this verifies actual
payment HTTP/security/business checks, not checkout event consumption, a real
bank transfer or provider callbacks. Shipping/rating/inventory feature routes
remain covered by controlled downstream fixtures while their APIs are unavailable.

Before live acceptance, rebuild/restart Config Server and gateway and verify the
four Eureka identities. Capture the three public address GETs, unauthenticated
POST quotes returning gateway 401, missing-privilege 403, and valid Keycloak-token
forwarding for available APIs. For callback evidence, record the owning service's
receipt as well as the response: a bad provider signature can produce a service
401 after passing the gateway. Record which services/endpoints are unimplemented
and distinguish fixture results from real business/API success. The lowercase
carrier callback contract is recorded above. The merged #237 trust configuration
is retained; use the real-token harness below to reproduce live authorization checks.

References: [ADR-006](../adr/ADR-006-service-authentication-RS256.md),
[SRS 2.7](https://docs.google.com/document/d/1nw7_WwZoWhjgA1WiZJzu37ps_MisI5Ls/edit),
[endpoint catalogue](https://docs.google.com/spreadsheets/d/1KIJsr87F-6TWieBbie9CVzgCBTPsM4Zk/edit),
[Spring Security reactive JWT](https://docs.spring.io/spring-security/reference/reactive/oauth2/resource-server/jwt.html).


## API shapes draft (#88) — commerce and notifications

These historical **14 method/path contracts** include the payment row superseded
by #121 and reconciled below. The remaining DTO field names
remain drafts (`0.1.0-draft`). This section is the permission handoff for the
[commerce contract](commerce-service.yaml) and
[notification contract](notification-service.yaml). The active table above
includes the two GET notification endpoints implemented by #108. Other draft
rows do not assert that their runtime endpoints exist.
Each method/path appears exactly once in the draft table; none is public.

The gateway dependency is present in the branch history: merge commit `f67e7a3`
merged `gateway-jwt-permit-list` into `develop`. Its current configuration supports
**one privilege per policy** (`SecurityConfig` calls `hasAuthority` for one string)
and falls back to authentication for unlisted routes. The columns below separate
the proposed gateway registration from the complete downstream requirement.
Endpoint-owning implementation MRs must register the gateway column in
`config-service/src/main/resources/config/api-gateway.yml` and enforce **all**
service privileges and ownership checks before exposing these APIs. This draft
changes neither that configuration nor runtime authorization.

**Privilege-first:** when SRS defines a privilege, check privileges, not an extra
hard-coded role allowlist. Actor roles below are SRS reference metadata, not a
second access gate; roles can be assigned privileges dynamically. `ADMIN` does not
bypass a required privilege. Only ORD-06 has no SRS privilege: its service requires
`ADMIN` (role-only); the current gateway can only require a valid token for it.
Do not invent `ORDER.UPDATE` or use authentication alone as the service policy.

In the YAMLs, `x-actor-roles` records reference actors, `x-required-privileges`
records the service ALL-of requirement, and `x-gateway-privilege` records one
primary privilege for gateway registration. `x-required-roles` appears only on
the role-only status endpoint. These documentation extensions do not configure
Spring Security or make Prism enforce authorization. CRT-01 uses `CART.VIEW` at
the gateway and also requires `CART.CREATE` downstream; ORD-01 uses `ORDER.CREATE`
at the gateway and also requires `CHECKOUT.START` downstream. Neither privilege
from the catalogue is dropped, combined into a new string, or treated as OR.

Roles are canonical JWT `roles` codes mapped to `ROLE_<code>`; privileges are
exact JWT `privileges` strings without prefixes. Ownership checks use validated
JWT `sub`; do not accept a caller-controlled `userId` for another account.
These older drafts add no public method/path pairs to the active table above.

| Method | Path | Actor roles (reference; ADMIN gate only for ORD-06) | Gateway privilege | Required service privileges (all) | Ownership / business restriction | Owning issue |
|---|---|---|---|---|---|---|
| GET | `/api/v1/carts/me` | BUYER | CART.VIEW | CART.VIEW AND CART.CREATE | Own cart; get-or-create can create a resource | #110 |
| POST | `/api/v1/carts/me/items` | BUYER | CART.UPDATE | CART.UPDATE | Own active cart | #110 |
| PUT | `/api/v1/carts/me/items/{id}` | BUYER | CART.UPDATE | CART.UPDATE | Own cart item; inaccessible item returns 404 | #111 |
| DELETE | `/api/v1/carts/me/items/{id}` | BUYER | CART.REMOVE_ITEM | CART.REMOVE_ITEM | Own cart item; inaccessible item returns 404 | #111 |
| POST | `/api/v1/orders` | BUYER | ORDER.CREATE | CHECKOUT.START AND ORDER.CREATE | Own cart; caller-scoped idempotency key | #113, #114, #115 |
| GET | `/api/v1/orders` | ADMIN, SELLER, BUYER, SUPPORT_STAFF | ORDER.LIST | ORDER.LIST | Own orders only, including for ADMIN; not a global admin list | #117 |
| GET | `/api/v1/orders/{id}` | ADMIN, SELLER, BUYER, SUPPORT_STAFF | ORDER.VIEW | ORDER.VIEW | Owner or ADMIN; other caller returns 403 | #117 |
| GET | `/api/v1/orders/{id}/invoice` | ADMIN, SELLER, BUYER, SUPPORT_STAFF | ORDER.VIEW | ORDER.VIEW | Buyer owner only, including for ADMIN; HTML for COMPLETED, other status returns 409 | #204 |
| GET | `/api/v1/orders/groups/{id}` | ADMIN, SELLER, BUYER, SUPPORT_STAFF | ORDER.VIEW | ORDER.VIEW | Group buyer owner or ADMIN; includes every seller order; another buyer returns 403 | #138 |
| GET | `/api/v1/orders/{id}/history` | ADMIN, SELLER, BUYER, SUPPORT_STAFF | ORDER.VIEW | ORDER.VIEW | Owner or ADMIN; other caller returns 403 | #116 |
| PATCH | `/api/v1/orders/{id}/status` | ADMIN | token only | none (role-only) | Service requires ADMIN; moves follow the order transition table, other moves return 409; audit actor and reason | #116 |
| POST | `/api/v1/payments` | BUYER | CHECKOUT.START | CHECKOUT.START | Own PENDING group/session before dueAt; repeated call returns the same instructions | #120, #121 |
| POST | `/api/v1/refunds` | ADMIN, SUPPORT_STAFF | ORDER.REFUND | ORDER.REFUND | Cancelled, paid order; one refund per order; same Idempotency-Key and body returns the stored refund | #247 |
| GET | `/api/v1/refunds` | ADMIN, SUPPORT_STAFF | ORDER.REFUND | ORDER.REFUND | Refund of one order by orderId | #247 |
| POST | `/api/v1/refunds/{id}/complete` | ADMIN, SUPPORT_STAFF | ORDER.REFUND | ORDER.REFUND | Needs at least one evidence file; records one manual REFUND transaction; repeating returns the completed refund | #247 |
| POST | `/api/v1/refunds/{id}/evidence` | ADMIN, SUPPORT_STAFF | ORDER.REFUND | ORDER.REFUND | JPEG, PNG or PDF up to 10 MiB with a bank reference; same file again returns the stored refund; at most 3 files; closed after completion | Refund evidence |
| GET | `/api/v1/refunds/{id}/evidence/{evidenceId}` | ADMIN, SUPPORT_STAFF | ORDER.REFUND | ORDER.REFUND | Private evidence bytes, no-store | Refund evidence |
| GET | `/api/v1/refunds/{id}/transfer-qr` | ADMIN, SUPPORT_STAFF | ORDER.REFUND | ORDER.REFUND | Open refund with a recipient; PNG, no-store | Refund recipient |
| GET | `/api/v1/payments/refund-account/me` | ADMIN, SELLER, BUYER, SUPPORT_STAFF | PROFILE.VIEW | PROFILE.VIEW | Own account only, last four digits | Refund recipient |
| PUT | `/api/v1/payments/refund-account/me` | ADMIN, SELLER, BUYER, SUPPORT_STAFF | PROFILE.UPDATE | PROFILE.UPDATE | Own account only; open refunds without a receipt follow it | Refund recipient |
| GET | `/api/v1/notifications` | ADMIN, SELLER, BUYER, SUPPORT_STAFF | NOTIFICATION.VIEW | NOTIFICATION.VIEW | Own notifications only, including for ADMIN | #108 |
| GET | `/api/v1/notifications/unread-count` | ADMIN, SELLER, BUYER, SUPPORT_STAFF | NOTIFICATION.VIEW | NOTIFICATION.VIEW | Count own unread notifications only | #108 |
| PATCH | `/api/v1/notifications/{id}/read` | ADMIN, SELLER, BUYER, SUPPORT_STAFF | NOTIFICATION.VIEW | NOTIFICATION.VIEW | Own notification only; other caller returns 403 | #109 |
| PATCH | `/api/v1/notifications/read-all` | ADMIN, SELLER, BUYER, SUPPORT_STAFF | NOTIFICATION.VIEW | NOTIFICATION.VIEW | Update own unread notifications only | #109 |

System-generated status transitions run through internal service or consumer
boundaries. They do not grant a buyer JWT access to the ADMIN HTTP endpoint.
Owning MRs must test gateway token/primary-privilege failures (401/403), service
rejection when either required privilege is missing on CRT-01/ORD-01, and ownership.
For ORD-06, test missing ADMIN at the service (403). Do not reject a caller solely
for a different role when its effective privileges satisfy a privilege-backed path.
Prism cannot prove any of these runtime security properties.

### Scope and draft decisions

- Source: [SRS 3.2 and 3.4](https://docs.google.com/document/d/1nw7_WwZoWhjgA1WiZJzu37ps_MisI5Ls/edit)
  and [endpoint catalogue](https://docs.google.com/spreadsheets/d/1KIJsr87F-6TWieBbie9CVzgCBTPsM4Zk/edit),
  selected by #88 scope and the two requested services, not obsolete sprint labels.
  Catalogue IDs:
  CRT-01..04, ORD-01/03..06, PAY-01 and NTF-01..04.
- The legacy #88 draft excludes standalone pricing/validation/checkout preview;
  CRT-05, CRT-06 and ORD-02 are now delivered in `openapi/commerce-service.yaml`
  and registered in the active policy table above. Each reads only the JWT subject's
  active cart, including for ADMIN. Preview requires CHECKOUT.START alone;
  pricing/validation require CART.VIEW alone, without CART.CREATE.
- Not included in the #88 draft: guest carts,
  buyer cancellation/refunds, notification preferences or push subscriptions.
  The Sepay webhook is outside #88, not a new public path in this draft. Cart expiry,
  outbox relay and notification consumers are jobs/consumers, not HTTP endpoints.
- **Catalogue status codes:** CRT-04, NTF-03 and NTF-04 return **204 No Content**,
  including idempotent mark-read retries. No response schema, example or body is
  declared for 204. FE must not call `response.json()` on these responses; refetch
  the cart or notifications/unread count instead. Other success responses retain
  explicit nonempty JSON examples, including empty-list/count envelopes. This
  restores the catalogue rather than introducing an unapproved 200 contract.
  Issue #88's original "every path, no empty body" criterion is incompatible with
  these 204 operations and needs an explicit exception; validation here does not
  imply that the issue acceptance text has already been updated.
- **Money:** all 11 commerce/payment monetary fields use JSON **strings**, with
  pattern `^\d+\.\d{2}$`, for example `"150000.50"` or `"0.00"`. This follows
  #92's decimal-safe convention confirmed by review !40 and the frontend's
  [string-valued price formatter](../../../fe-project-nexus/lib/format-price.ts). SQL `numeric(19,2)` describes storage, not a JSON
  number requirement. Preserve both fractional digits on the wire; never convert
  these values to JavaScript `Number` for authoritative money calculations.
  Shipping, tax, discounts and totals are server supplied.
  The updated #121 endpoint `POST /api/v1/payments` follows its explicit response
  example: `amount` is a numeric whole-VND value, limited to 13 digits. It does
  not change the older #88 mock monetary fields described above.
- **Idempotency:** order creation requires UUID `Idempotency-Key`; a new order is
  201, an identical caller/payload retry is 200 with the same order, and a changed
  payload with the same key is 409. A key belonging to another caller returns
  400 and never discloses that caller's order. Payment initiation repeats the same
  201 instructions; marking an already-read notification preserves `readAt`.
- **Pagination:** zero-based `page`, `size` defaults to 10 (1..100), matching
  [product lists](../../catalog-service/src/main/java/com/group5/catalogservice/product/controller/ProductController.java).
  List envelopes use `{content, page, size, totalElements, totalPages}`. Order
  filtering supports `status`, not out-of-scope `from`/`to` filters.

### Shared error contract (no new error-code system)

The OpenAPI `Problem` / `ValidationError` schemas describe the existing shared
handlers; they do not implement another handler or change `ErrorCode`. Each YAML
keeps the same schemas locally so Prism can load either file independently,
without introducing a fourth output file.

Authoritative implementation sources:

- [ErrorCode](../../lib/common-core/src/main/java/com/group5/common_core/constant/ErrorCode.java)
  and [DomainException](../../lib/common-core/src/main/java/com/group5/common_core/exception/DomainException.java).
- [GlobalExceptionHandler](../../lib/common-web/src/main/java/com/group5/common_web/exception/GlobalExceptionHandler.java).
- [SecurityProblemAdvice](../../lib/common-security/src/main/java/com/group5/common_security/SecurityProblemAdvice.java).
- [Gateway SecurityConfig](../../api-gateway/src/main/java/com/group5/apigateway/config/SecurityConfig.java).

Contract details:

- `ErrorCode.getCode()` supplies the numeric HTTP status; the handler does **not**
  emit a symbolic top-level `code`. Existing `DATA_INVALID`, `INVALID_QUANTITY`,
  `INVALID_STATUS` and `NOT_FOUND` messages are reused where applicable.
- Domain exceptions use `type: urn:problem:domain-error`. Malformed JSON,
  bean-validation failures and parameter conversion errors have the handler's
  distinct `type`, `title` and `detail` fixtures. Validation `errors` contains
  `{field, message}` entries, deduplicated by field, not SKU/stock/price metadata.
- Service `traceId` is optional because no active tracing span means no property.
  Gateway security rejections always include a correlation ID. Fixtures expose
  both gateway `https://nexus/errors/...` and service `urn:problem:...` security
  types, with their existing messages. Both 401 variants include a Bearer challenge.
- Checkout price/stock/idempotency conflicts, illegal transitions and non-PENDING
  payment requests remain **draft business scenarios**, not new `ErrorCode` enum
  values. Their 409 (and dependency-unavailable 503) fixtures use the existing
  `DomainException(int, String)` envelope; owning implementations must select the
  corresponding status/detail. No symbolic conflict code or unsupported structured
  `errors` extension is promised. After a price conflict, refetch the cart before
  reconfirming; clients cannot obtain new prices from this error body.
- Unexpected failures use the shared 500 `urn:problem:internal-server-error`
  response and its generic detail, without exposing exception internals.

### Validate and run the mocks

Run these commands from `be-project-nexus`. Node tooling is invoked with `npx`;
no project dependency, lockfile, generated client or backend endpoint is added.

```bash
npx --yes @redocly/cli@2.63.0 lint --extends recommended \
  docs/api/commerce-service.yaml docs/api/notification-service.yaml
```

Localhost server and absent-license lint warnings are intentional: these are
local mock contracts and no project license is being invented. Schema and example
validation must have no errors or invalid-example warnings.

### Frontend handoff

The runnable FE guide, both mock URLs, request/header examples and MR comment
template are in [commerce-service.yaml](commerce-service.yaml), under
`info.description` → **Frontend quick start**. Notification uses the same guide.
This keeps the gateway document focused on access policy without adding a fourth
output file. The guide uses branch `fsa_ANNT_25/feature/api-shapes`.

### Verification scope

Validate both schemas, each declared JSON example and live Prism response. For
CRT-04/NTF-03/NTF-04, assert status 204 and an empty body; do not invent a body to
meet the old #88 wording. Also test all 14 default successes without `Prefer`.
The active gateway permission test proves the existing policy table is preserved,
not that draft service/gateway authorization is implemented. Temporary tooling
stays outside the repository; only these three documents are delivered.

Validation recorded after review !40 fixes:

- Swagger Parser 12.1.0 accepts both OpenAPI documents. Redocly 2.63.0 recommended
  lint has no errors or invalid-example warnings; the four advisory warnings are
  missing license metadata and localhost server URLs, two per file.
- Prism 5.14.2: 153 fixture/invalid requests plus 14 default successes without
  `Prefer` (167 requests), with 322 schema/example checks. Each declared JSON body
  matches its example and schema; all three 204 successes have zero body bytes.
- All 14 permission rows match the YAML actor/service/gateway metadata uniquely.
  The 11 monetary schemas and 36 example amounts pass decimal-string checks;
  numbers and malformed decimal strings are rejected. Page-size defaults are 10.
- The executable FE examples pass five additional live requests, including
  bodyless mark-all returning 204 and the subsequent GET unread count.
- Shared error schemas are unchanged. Both accept 30 serialized shared-handler
  fixtures and reject invented symbolic codes / SKU-shaped validation errors
  (64 compatibility checks). No new `ErrorCode` enum or runtime handler is added.
- Java 21 `./mvnw -Dtest=GatewayPermissionsTest test` in `api-gateway` passes:
  four tests, zero failures/errors. The active permission table is unchanged.

### Acceptance evidence (issue #88 / MR !40)

Issue #88 and the actual FE comment in MR !40 are the source of truth for handoff
and confirmation. Do not copy checked/unchecked progress into this document or
infer confirmation from committed instructions. If those boxes were checked
without evidence, clear them on the issue until the guide has actually been sent
and the FE developer has commented. Updating these documents does not itself
update the issue or post an MR comment.

Retain the catalogue 204 responses and record an exception to #88's original
nonempty-body criterion. Implementation MRs still need to register the gateway
privilege and enforce the full downstream policy before deployment; these drafts
and Prism cannot demonstrate runtime authorization.

## Sprint 3 contract handoff (#139)

The following rules describe the Sprint 3 contract boundary, including paths
whose owners have not implemented them yet. They do not register runtime routes.
The active policy table/config above remains the source for enabled endpoints.

| Method | Path / family | Bearer policy | Downstream rule | Owning issue / status |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/auctions/{id}/state` | Public | One-second data cache; fresh serverTime; masked leader; public visibility | #168, [draft response](auction-service.yaml) |
| POST | `/api/v1/auctions/{id}/bids` | AUCTION.BID | BUYER, not own auction; caller-scoped Idempotency-Key | #146/#147, draft until delivered |
| POST | `/api/v1/orders/{id}/shipping-confirmation` | CHECKOUT.START | BUYER and winner/order owner; PENDING; linked HELD reservation, address and pricing checks; identical confirmation writes no second manifest | #172, registered |
| POST | `/api/v1/webhooks/**` | Public callback contract family; no bearer required | Provider authentication is mandatory in each receiving service; this row does not enable a wildcard matcher | #139 design scope; concrete routes below |
| POST | `/api/v1/webhooks/sepay` | Public, enabled | Verify signature/timestamp over raw bytes before parsing; native ACK; no payment-state change in #155 | #155, [delivered contract](openapi/payment-service.yaml) |
| POST | `/api/v1/webhooks/carriers/ghn`, `/api/v1/webhooks/carriers/ghtk` | Public, enabled | Carrier-specific validation at shipment-service | #203/#245 |

**Target contract versus enabled paths:** the #139 Sprint 3 contract declares
`POST /api/v1/webhooks/**` public without bearer authentication. Each callback
still requires its provider's authentication at its owning service. The current
#245/#155 runtime registers the supported POST paths individually; it does not
yet enable the wildcard. When an implementation adopts the family matcher, it
must update gateway and receiving-service policies with their security tests,
and preserve routing to the callback's owner. A public policy does not create a
route or a handler. This contract revision documents the requested public family;
it does not activate a runtime authorization change.

The state endpoint must support two-second polling under #168's gateway test;
neither this table nor an OpenAPI example proves rate-limit/latency acceptance.
The shipping-confirmation operation enforces CHECKOUT.START and BUYER ownership.
The six event publishers/consumers and transaction
handoff are in [events.md](events.md#sprint-3-handoff-139). Their Kafka consumers
are not public HTTP endpoints.

## API shapes draft (#124) — inventory and auction

These **26 method/path contracts** are drafts (`0.1.0-draft`) for the
[inventory contract](inventory-service.yaml) and the
[auction contract](auction-service.yaml). For the implemented create operation,
see [the delivered #140 contract](openapi/auction-service.yaml) and the gateway
permission table above. The rows below describe the intended Sprint 2 scope,
including rules planned for later issues.
Each method/path appears exactly once below, with a role, the word `public`, or
`system` for the two paths the gateway never routes.

Gateway privilege `token only` means the gateway requires a valid token and the
service checks the role, as ORD-06 does above. SRS 2.7 defines no `INVENTORY.*` or
`WAREHOUSE.*` privilege, so inventory paths are role-only; do not invent one.
A path with several roles in `x-required-roles` accepts any one of them.

**inventory-service**

| Method | Path | Actor roles (or public) | Gateway privilege | Required service privileges (all) | Ownership / business restriction | Owning issue |
|---|---|---|---|---|---|---|
| POST | `/api/v1/inventory/intake` | ADMIN | token only | none (role-only) | Service requires ADMIN; writes one ledger row in the same transaction | #130 |
| GET | `/api/v1/inventory/{skuId}` | public | public | none (public) |  | #132 |
| GET | `/api/v1/inventory` | public | public | none (public) |  | #132 |
| POST | `/api/v1/inventory/reservations` | BUYER | token only | none (role-only) | Service requires BUYER; commerce-service forwards the buyer token | #134 |
| POST | `/api/v1/inventory/reservations/{id}/confirm` | system | not routed | none (service-to-service) | Called by the event consumers of #160 and #161; conditional on status HELD | #136 |
| POST | `/api/v1/inventory/reservations/{id}/release` | system | not routed | none (service-to-service) | Called by the event consumers of #160 and #161; conditional on status HELD | #136 |
| GET | `/api/v1/inventory/reservations` | ADMIN, SUPPORT_STAFF | token only | none (role-only) | Service requires ADMIN or SUPPORT_STAFF | #200 |
| GET | `/api/v1/inventory/reservations/fulfillment` | ADMIN, SELLER | token only | none (role-only) | Seller sees only orders whose SKUs they own | Pick and pack |
| POST | `/api/v1/inventory/reservations/{id}/pick` | ADMIN, SELLER | token only | none (role-only) | Conditional on CONFIRMED and not picked; repeating returns the reservation | Pick and pack |
| POST | `/api/v1/inventory/reservations/{id}/ship` | ADMIN, SELLER | token only | none (role-only) | Conditional on picked and not shipped; repeating returns the reservation | Pick and pack |
| GET | `/api/v1/inventory/balances` | ADMIN, SELLER | token only | none (role-only) | Service requires ADMIN, or SELLER for their own SKUs | #200 |
| POST | `/api/v1/inventory/adjustments` | ADMIN | token only | none (role-only) | Service requires ADMIN; writes one ledger row | #200 |
| GET | `/api/v1/inventory/movements` | ADMIN, SUPPORT_STAFF | token only | none (role-only) | Service requires ADMIN or SUPPORT_STAFF | #200 |
| POST | `/api/v1/warehouses` | ADMIN | token only | none (role-only) | Service requires ADMIN | #199 |
| GET | `/api/v1/warehouses` | ADMIN, SUPPORT_STAFF | token only | none (role-only) | Service requires ADMIN or SUPPORT_STAFF | #199 |
| GET | `/api/v1/warehouses/me` | SELLER | token only | none (role-only) | Service requires SELLER; 404 until the seller's warehouse exists | one warehouse per seller |
| PUT | `/api/v1/warehouses/me` | SELLER | token only | none (role-only) | Service requires SELLER; creates the warehouse on first save | one warehouse per seller |
| GET | `/api/v1/warehouses/{id}` | ADMIN, SUPPORT_STAFF | token only | none (role-only) | Service requires ADMIN or SUPPORT_STAFF | #199 |
| PUT | `/api/v1/warehouses/{id}` | ADMIN | token only | none (role-only) | Service requires ADMIN | #199 |

**auction-service**

| Method | Path | Actor roles (or public) | Gateway privilege | Required service privileges (all) | Ownership / business restriction | Owning issue |
|---|---|---|---|---|---|---|
| POST | `/api/v1/auctions` | ADMIN, SELLER | AUCTION.CREATE | AUCTION.CREATE | Seller of the product; ADMIN on behalf of a seller | #140, #141, #142 |
| PUT | `/api/v1/auctions/{id}` | ADMIN, SELLER | AUCTION.UPDATE | AUCTION.UPDATE | SELLER must own the auction; ADMIN may edit any auction; frozen once it has started or has a valid bid | #197, #260 |
| POST | `/api/v1/auctions/{id}/schedule` | SELLER | AUCTION.UPDATE | AUCTION.UPDATE | Owner of the auction; only from CREATED | #144 |
| GET | `/api/v1/auctions/{id}` | public | public | none (public) |  | #143 |
| GET | `/api/v1/auctions` | public | public | none (public) |  | #143 |
| GET | `/api/v1/auctions/{id}/state` | public | public | none (public) |  | #168 |
| POST | `/api/v1/auctions/{id}/cancel` | ADMIN, SELLER | AUCTION.CANCEL | AUCTION.CANCEL | Owner of the auction; only while it has no valid bid | #197 |
| POST | `/api/v1/auctions/{id}/admin-cancel` | ADMIN | AUCTION.ADMIN_CANCEL | AUCTION.ADMIN_CANCEL | Any auction not yet settled or cancelled; audit actor and reason | #197 |
| GET | `/api/v1/auctions/mine` | SELLER | AUCTION.LIST | AUCTION.LIST | Own auctions only | #198 |
| GET | `/api/v1/auctions/manage` | ADMIN, SUPPORT_STAFF | AUCTION.LIST | AUCTION.LIST | Every status and visibility, soft-deleted excluded | #260 |
| GET | `/api/v1/auctions/manage/{id}` | ADMIN, SUPPORT_STAFF | AUCTION.VIEW | AUCTION.VIEW | Any visibility, soft-deleted excluded | #260 |
| GET | `/api/v1/auctions/manage/{id}/state` | ADMIN, SUPPORT_STAFF | AUCTION.VIEW | AUCTION.VIEW | Any visibility, uncached | #260 |
| GET | `/api/v1/auctions/manage/{id}/bids` | ADMIN, SUPPORT_STAFF | AUCTION.VIEW_BID_HISTORY | AUCTION.VIEW_BID_HISTORY | Any visibility; bidder names masked | #260 |
| POST | `/api/v1/auctions/{id}/bids` | BUYER | AUCTION.BID | AUCTION.BID | Not the auction's seller; globally unique UUID key replays only for the original bidder, auction and numeric amount; a different amount returns 409 | #146, #147 |
| GET | `/api/v1/auctions/{id}/bids` | public | public | none (public) |  | #169 |
| GET | `/api/v1/bids/mine` | BUYER | AUCTION.VIEW_BID_HISTORY | AUCTION.VIEW_BID_HISTORY | Own bids only; settlement references are null for other bidders/statuses | #198; winner checkout projection |

### Scope and draft decisions

- **Required role of the reservation path:** `POST /api/v1/inventory/reservations`
  requires `BUYER`. commerce-service sends it with the buyer's token; the frontend
  does not call it.
- **Availability is public:** `GET /api/v1/inventory/{skuId}` and
  `GET /api/v1/inventory` need no token and return only `skuId` and `available`.
- **`{skuId}` is not UUID-constrained by the gateway:** `matcherPath` constrains
  only a segment named `{id}`, and public matchers are registered first. A public
  row written as `/api/v1/inventory/{skuId}` would also match `/reservations`,
  `/balances` and `/movements`, making those GETs public at the gateway. #132 must
  register the row as `/api/v1/inventory/{id}`, or change `matcherPath`. The
  `{id}` rows for auctions do not have this problem.
- **Not routed:** the route #136 relies on must leave out
  `/api/v1/inventory/reservations/{id}/confirm` and `/release`, so that a call from
  outside returns 404.
- **Public auction reads:** the catalogue lists a privilege next to AUC-04, AUC-05,
  AUC-06 and BID-02 and also marks them public. Public wins: no token is needed, and
  the service does not check a privilege for an anonymous caller.
- **No bidder id in public reads:** `Auction` leaves out `leader_bidder_id` and
  `winner_id`, because AUC-04 and AUC-05 are public. AUC-06 and BID-02 return masked
  names only. `POST .../bids` returns `leaderBidderId` to the bidder who just led.
- **Shipment:** shipping moved to shipment-service (#241), so its paths are not in
  this draft.
- **Scope:** every inventory and auction path in the Sprint 2 issues, plus AUC-06
  (#168) and BID-02 (#169) from Sprint 3, so the auction room can be mocked too. The
  catalogue still marks AUC-02, AUC-07, AUC-08, AUC-10 and BID-03 after R1, but #197
  and #198 are in Sprint 2. AUC-09, AUC-11 and AUC-12 have no issue and are left out.
  `GET /internal/v1/inventory/reservations` (#209, Sprint 3) is not in this draft.
- **Movement types:** `movementType` and the `type` filter use the eight
  `inventory_movement_type` values plus `INTAKE` and `COMMIT`, which V6 adds (#131),
  and `PICK` and `SHIP`, which V13 adds for pick and pack, and `TRANSFER`, which V14
  adds: when a seller warehouse receives stock, available stock of the SKU left in
  platform warehouses moves there as a -q / +q pair.
  #200 writes `ADJUSTMENT`. The schema document still names an `ADJUST` value that no
  issue writes.
  As delivered, the `type` filter and `movementType` use only the six values the
  service writes: `INTAKE`, `RESERVE`, `RELEASE`, `COMMIT`, `ADJUSTMENT` and `RETURN`
  (#161: stock of a paid order that is cancelled goes back to available).
- **Money:** a JSON number, per ADR-008. It differs from the #88 decimal strings.
- **Error codes:** the `AUCTION_*` and `INVENTORY_*` names under
  `x-business-error-codes` are proposals, except `AUCTION_BID_TOO_LOW` and
  `INVENTORY_INSUFFICIENT_STOCK`, which #146 and #134 name. Security failures keep the
  shared `UNAUTHENTICATED` and `FORBIDDEN`.
- **204:** INV-05 and INV-06 return 204 with no body, as the catalogue and #136 say.
  They are the exception to "returns example data on every path" in #124.

### Validate and run the mocks

Run these commands from `be-project-nexus`:

```bash
npx --yes @redocly/cli@2.63.0 lint docs/api/inventory-service.yaml docs/api/auction-service.yaml
npx --yes @stoplight/prism-cli@5.14.2 mock docs/api/inventory-service.yaml -p 4012
npx --yes @stoplight/prism-cli@5.14.2 mock docs/api/auction-service.yaml -p 4013
```

The runnable FE guide is in [inventory-service.yaml](inventory-service.yaml), under
`info.description`, **Frontend quick start**.

### Verification scope

- Redocly 2.63.0 with `redocly.yaml`: both files valid, no warnings.
- Prism 5.14.2, all 26 operations: the default response matches its example, every
  declared status and named error example is returned with the right media type, and
  the two 204 responses have no body. A protected path without a token returns 401, a
  public path without a token succeeds, 101 SKU ids return 400, and a bid without
  `Idempotency-Key` returns 400. `/inventory/reservations` and `/auctions/mine` reach
  their own operations, not `{skuId}` or `{id}`. 441 checks, 0 failures.

Prism does not check JWT signatures, roles, privileges or ownership, so none of this
proves runtime authorization. The FE confirmation is recorded on #124, not here.

### Queued bidding and SSE (#253 / #267)

| Method | Path | Access | Gateway privilege | Service rule |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/auctions/{id}/bids` | BUYER | AUCTION.BID | UUID Idempotency-Key; ACTIVE/time window, not seller; 202 QUEUED receipt |
| GET | `/api/v1/auctions/{id}/bids/{bidId}` | BUYER | AUCTION.BID | JWT subject owns the bid; other users receive AUCTION_BID_NOT_FOUND (404) |
| GET | `/api/v1/auctions/{id}/stream` | Public | none | PUBLIC, not deleted; unknown/restricted 404; capacity AUCTION_STREAM_BUSY 503 before opening |

The dedicated stream route has priority -2, response-timeout=-1 and X-Accel-Buffering=no. It does not apply the short-request per-IP quota to long-lived connections; auction-service enforces a configurable per-instance concurrent connection cap. The existing state/history polling quota remains unchanged.

For nginx / #163, forward this path with HTTP/1.1, clear Connection, set `proxy_buffering off`, `proxy_cache off` and `proxy_read_timeout 35m`. Preserve heartbeat chunks and `X-Accel-Buffering: no`; do not add a compression/buffering filter that waits for response completion. Keep GET/state available as the two-second fallback.

Private bid-result polling uses the existing auction-read quota (600 requests per IP per minute by default), separately from the general 100-request POST quota. Authentication and bidder ownership remain enforced. This prevents result polling for an accepted burst from consuming the same quota as new bid submissions.
