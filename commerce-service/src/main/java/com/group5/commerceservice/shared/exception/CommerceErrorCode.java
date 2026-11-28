package com.group5.commerceservice.shared.exception;

import com.group5.common_core.constant.ErrorCode;
import org.springframework.http.HttpStatus;

public enum CommerceErrorCode implements ErrorCode {
    GUEST_CART_DISABLED(HttpStatus.FORBIDDEN, "Guest carts are disabled"),
    CART_MERGE_DISABLED(HttpStatus.FORBIDDEN, "Guest cart merge is disabled"),
    GUEST_CART_NOT_FOUND(HttpStatus.NOT_FOUND, "Guest cart not found or no longer active"),
    CART_NOT_FOUND(HttpStatus.NOT_FOUND, "Cart or cart item not found"),
    INVALID_GUEST_CONFIGURATION(HttpStatus.INTERNAL_SERVER_ERROR, "Guest cart token signing is not configured correctly"),
    INVALID_QUANTITY(HttpStatus.BAD_REQUEST, "Quantity is invalid"),
    SKU_NOT_FOUND(HttpStatus.NOT_FOUND, "SKU not found"),
    DB_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Database error"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "Unauthenticated"),
    INVALID_CATALOG_RESPONSE(HttpStatus.BAD_GATEWAY, "Catalog returned an invalid SKU response"),
    CATALOG_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Catalog is unavailable"),
    INVALID_CONFIGURATION(HttpStatus.INTERNAL_SERVER_ERROR, "Expiration-days must be greater or equal to 1"),
    INVALID_ORDER_REQUEST(HttpStatus.BAD_REQUEST, "The order request is invalid"),
    INVALID_ORDER_FILTER(HttpStatus.BAD_REQUEST, "The order list filters are invalid"),
    PROMOTION_INVALID_REQUEST(HttpStatus.BAD_REQUEST, "The promotion request is invalid"),
    PROMOTION_EVENT_NOT_FOUND(HttpStatus.NOT_FOUND, "Promotion event not found"),
    PROMOTION_REGISTRATION_NOT_FOUND(HttpStatus.NOT_FOUND, "Event registration not found"),
    PROMOTION_REGISTRATION_CLOSED(HttpStatus.CONFLICT, "Event registrations are closed"),
    PROMOTION_ALREADY_REGISTERED(HttpStatus.CONFLICT, "The seller has already registered for this event"),
    PROMOTION_ILLEGAL_TRANSITION(HttpStatus.CONFLICT, "The event or registration status transition is not allowed"),
    VOUCHER_INVALID_REQUEST(HttpStatus.BAD_REQUEST, "The voucher request is invalid"),
    VOUCHER_NOT_FOUND(HttpStatus.NOT_FOUND, "Voucher not found"),
    VOUCHER_PRODUCT_NOT_FOUND(HttpStatus.NOT_FOUND, "Voucher product not found"),
    VOUCHER_PARTICIPATION_NOT_FOUND(HttpStatus.NOT_FOUND, "Voucher participation not found"),
    VOUCHER_ILLEGAL_TRANSITION(HttpStatus.CONFLICT, "The voucher status transition is not allowed"),
    VOUCHER_CODE_ALREADY_EXISTS(HttpStatus.CONFLICT, "Voucher code is already in use"),
    VOUCHER_TERMS_CHANGED(HttpStatus.CONFLICT, "Review the current voucher terms before joining"),
    VOUCHER_ALREADY_CLAIMED(HttpStatus.CONFLICT, "Voucher was already claimed"),
    VOUCHER_CLAIM_UNAVAILABLE(HttpStatus.CONFLICT, "Voucher is not claimable now"),
    VOUCHER_CLAIM_LIMIT_REACHED(HttpStatus.CONFLICT, "Voucher claim limit was reached"),
    VOUCHER_NOT_APPLICABLE(HttpStatus.CONFLICT, "A requested voucher is not applicable to this order"),
    CART_EMPTY(HttpStatus.BAD_REQUEST, "Cart is empty"),
    INVALID_PRICING_CONFIGURATION(HttpStatus.INTERNAL_SERVER_ERROR, "Checkout price revalidation must be enabled"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "You do not have permission"),
    ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Order not found"),
    ORDER_NOT_PAID(HttpStatus.CONFLICT, "The order must be PAID before creating a shipment"),
    INVALID_SHIPPING_SNAPSHOT(HttpStatus.CONFLICT, "The paid order has incomplete or invalid shipping data"),
    ORDER_NOT_COMPLETED(HttpStatus.CONFLICT, "The receipt is available only after the order is completed"),
    ORDER_NOT_DELIVERED(HttpStatus.CONFLICT, "Only a delivered order can be confirmed"),
    RECEIPT_ISSUE_OPEN(HttpStatus.CONFLICT, "This order has a reported receipt issue and cannot complete until it is resolved"),
    ILLEGAL_TRANSITION(HttpStatus.CONFLICT, "The order status transition is not allowed"),
    IDEMPOTENCY_KEY_NOT_OWNED(HttpStatus.BAD_REQUEST, "Idempotency-Key cannot be used for this request"),
    IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT, "Idempotency-Key was already used for another request"),
    PRICE_CHANGED(HttpStatus.CONFLICT, "An item price has changed; review the new price before retrying checkout"),
    ITEM_UNAVAILABLE(HttpStatus.CONFLICT, "An item is unavailable"),
    INSUFFICIENT_STOCK(HttpStatus.CONFLICT, "There is insufficient stock for a cart item"),
    INVENTORY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Inventory is unavailable; retry checkout later"),
    SHIPPING_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Shipping quotes are unavailable; retry checkout later"),
    SHIPPING_METADATA_REQUIRED(HttpStatus.CONFLICT, "The seller must supply shipping measurements for this SKU"),
    INVALID_PARCEL(HttpStatus.CONFLICT, "The combined seller parcel exceeds shipping limits"),
    INVALID_SHIPPING_ADDRESS(HttpStatus.BAD_REQUEST, "The shipping address is invalid"),
    SHIPPING_NOT_AVAILABLE(HttpStatus.UNPROCESSABLE_ENTITY, "No shipping service is available for this order"),
    SHIPPING_CARRIER_UNAVAILABLE(HttpStatus.UNPROCESSABLE_ENTITY, "The selected carrier does not deliver this order; choose another carrier"),
    INVALID_ORDER_AMOUNT(HttpStatus.CONFLICT, "An item price or order total cannot be represented as numeric(19,2)"),
    ORDER_NOT_CANCELLABLE(HttpStatus.CONFLICT, "The order can no longer be cancelled"),
    RESERVED_CANCEL_REASON(HttpStatus.BAD_REQUEST, "This cancellation reason is reserved for payment expiry"),
    AUCTION_SHIPPING_CONFLICT(HttpStatus.CONFLICT, "The auction order cannot confirm this shipping address"),
    AUCTION_HOLD_NOT_LINKED(HttpStatus.CONFLICT, "The auction hold is not linked to this order yet"),
    INVALID_DEAD_LETTER_REPLAY(HttpStatus.BAD_REQUEST, "Name the eventIds to replay, or set dryRun to list the dead letters"),
    DEAD_LETTER_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "The commerce dead-letter topic is unavailable; retry later");

    private final HttpStatus status;
    private final String message;
    CommerceErrorCode(HttpStatus status, String message) { this.status = status; this.message = message; }
    @Override public String code() { return "COMMERCE_" + name(); }
    @Override public HttpStatus status() { return status; }
    @Override public String message() { return message; }
}
