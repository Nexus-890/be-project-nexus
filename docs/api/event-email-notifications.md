# Email notifications from domain events

`DomainEventConsumer` consumes COMMERCE, CATALOG, PAYMENT, SHIPMENT and AUCTION
events. The recipient and payload contracts are in the
[event catalogue](events.md#event-email-notifications-259). Each EMAIL type can
be disabled independently, recording SKIPPED.

CheckoutPaymentConfirmed and both refund events are published by payment-service
on `nexus.payment.events`. Refunds obtain buyerId from the local
PaymentInstruction. AuctionCancelled includes distinct bidderIds from local bids
in the transaction holding the auction lock.

The additive recipient fields remain optional in schema v1 so historical events
can still be read. For historical refund events without buyerId, the consumer
completes its processed marker without creating a notification or delivery; it
does not infer the buyer from actorId or orderId. For historical AuctionCancelled
events without bidderIds, it sends only once to the required valid sellerId.
Replaying either historical form sends no additional notifications. A supplied
recipient with an invalid UUID, or bidderIds that is not an array, is rejected
before any recipients are stored, rolling back the marker for retry.

ShipmentCreated is published while PENDING_TRACKING with trackingCode=null and
is not repeated when the carrier supplies tracking. The shipped email therefore
uses ShipmentPickedUp with its carrier and trackingCode. ShipmentCreated does
not create a notification. The stored notification type and EMAIL preference
remain `SHIPMENT_CREATED`, preserving existing preference choices.
