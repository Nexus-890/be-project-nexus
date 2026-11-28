# Seller stock and warehouse behavior

## One warehouse per seller (V14)

Since inventory V14 each seller has one warehouse, created on the seller's first
intake (or first save on the seller Warehouse page). Stock intake writes into that
warehouse. The first intake of a seller SKU moves the SKU's available units out of WH_001 with a TRANSFER pair (-q in WH_001,
+q in the seller warehouse). Units reserved at that moment stay in WH_001 and are
settled there.

Since inventory V15 a seller can set the pickup area of that warehouse (province,
ward and house number and street) on the seller Warehouse page. Checkout and auction
quotes then send that pickup to shipment-service, and the order keeps it in
`shipping_info.pickupAddress` when its stock is held in the seller warehouse. A
warehouse without a complete pickup area, or one that is not ACTIVE, keeps quoting
from the platform pickup (`SHIPPING_PICKUP_*`).

Saving a new or changed pickup calls shipment-service
`POST /internal/v1/shipping/pickup-address-checks` with the seller's token (SELLER
with SHIPPING.QUOTE). Shipment resolves the province and ward from carrier master
data, then quotes a 500 g parcel from the pickup to its own ward. GHN answers
FROM_ADDRESS_CONFLICT when the street does not belong to the ward (for example
`25 Hàng Bài` in Hoàn Kiếm); that becomes `SHIPMENT_PICKUP_ADDRESS_CONFLICT` and,
in inventory, 422 `INVENTORY_INVALID_PICKUP_ADDRESS`. Nothing is saved on a
rejection or when the check is unavailable (503 `INVENTORY_PICKUP_CHECK_UNAVAILABLE`).
