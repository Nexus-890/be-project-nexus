# Auction settlement #172

`AuctionWon` creates a singleton PENDING group/order from the event snapshot.
Only shipping confirmation fixes the final total and writes the payment manifest.
AUCTION `OrderCreated` moves WON to SETTLED and writes `AuctionSettled` atomically.
The existing hold is linked by #170/#209; stock is committed later on OrderPaid.
