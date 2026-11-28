# Commerce reservations and shipping quotes

## Contract và phạm vi

Nguồn: issue #138, reservation #134/#137, pricing #188, shipping #201 đã merge,
SRS §3.4.2–3.4.3/§3.6.1–3.6.2 và OpenAPI hiện tại. #201 chuyển địa chỉ sang
GHN v3 hai cấp, nên checkout dùng `provinceCode` và `wardCode`, không yêu cầu
`districtCode`. Không trộn `_id` v3 với mã địa giới cũ.

`POST /api/v1/orders` nhận `Idempotency-Key` UUID và body:

```json
{
  "paymentMethod": "SEPAY",
  "shippingAddress": {
    "recipientName": "Người nhận thực tế",
    "phoneNumber": "0901234567",
    "addressLine": "Địa chỉ giao hàng thực tế",
    "wardCode": "1003646",
    "provinceCode": "1000001",
    "countryCode": "VN"
  }
}
```

Các mã trên chỉ minh họa cấu trúc. Lấy cặp tỉnh/phường đang hoạt động từ API
địa giới của môi trường đang kiểm tra. `addressLine` tối đa 255 ký tự; phone khớp
`^(0[0-9]{9}|\+84[0-9]{9})$`. Thiếu `wardCode` hoặc `provinceCode` trả 400.
Không gửi giá, phí ship hay số đo kiện từ phía buyer để quyết định số tiền đơn.

`POST /api/v1/checkout/preview` dùng cùng địa chỉ và cách báo giá theo seller.
Preview không ghi cart/order/reservation/event. SKU/product inactive làm shipping
chưa xác định; price-change issue vẫn có thể báo giá theo dữ liệu catalog hiện tại.
`GET /api/v1/carts/me/pricing`
không có địa chỉ giao hàng nên giữ `estimatedShippingFee=null`.

## Nguồn số đo kiện

Seller nhập `shippingParcel` của từng SKU qua API catalog hiện có:

```json
{
  "weightGrams": 1200,
  "lengthCm": 30,
  "widthCm": 20,
  "heightCm": 15
}
```

Đây là ví dụ, không phải giá trị mặc định hoặc dữ liệu dùng để backfill SKU cũ.
Seller phải cung cấp số đo thật. Catalog là chủ sở hữu dữ liệu; Commerce đọc qua
API, không đọc DB catalog. SKU cũ chưa có metadata vẫn đọc được, nhưng checkout
SKU đó trả 409 `COMMERCE_SHIPPING_METADATA_REQUIRED` kèm `skuId`.

Mỗi seller order được đóng một kiện theo quy tắc xác định:

- Cân nặng = tổng `unit.weightGrams × quantity`.
- Chiều dài/rộng = giá trị lớn nhất của các SKU trong seller order.
- Chiều cao = tổng `unit.heightCm × quantity`.

Giới hạn quote #201: 1–100 line, mỗi quantity 1–999, kiện 1–50.000 gram và mỗi
kích thước 1–200 cm. Không cắt số lượng, làm tròn hay thay số đo thiếu bằng giá trị
giả. Kiện vượt giới hạn trả 409 `COMMERCE_INVALID_PARCEL`. R1 vẫn một shipment
mỗi seller order; chia thành nhiều kiện không thuộc thay đổi này.

## Thứ tự checkout và tính tiền

1. Khóa cart của buyer, revalidate giá/catalog và dựng seller orders.
2. Báo giá mọi seller order qua `POST /api/v1/shipping/quotes`, thông qua pricing
   dùng chung. Quote chỉ preview, không booking shipment. Chọn quote hợp lệ theo
   phí thấp nhất, rồi carrier và ETA để phá hòa. `insuranceValue` không tự lấy
   từ subtotal; việc bỏ trống dùng mặc định 0 của shipping #201.
3. Lưu group/children trong transaction Commerce để có `orderId` thật. Gọi đúng
   một `POST /api/v1/inventory/reservations` cho group với tất cả
   `{orderId, skuId, quantity}`. Inventory giữ mọi line trong một transaction.
4. Gán `order_groups.due_at` và mọi `orders.payment_due_at` bằng reservation
   `expiresAt`; lưu `warehouseId` từ reservation. Ghi history/outbox và checkout
   cart trong cùng transaction Commerce.

Mỗi order tính `subtotal - discountAmount + taxAmount + shippingFee`; group total
là tổng các order. Phí do backend gọi quote, không lấy từ request hoặc frontend
preview cũ. Discount/tax vẫn theo phạm vi R1 hiện tại.

Snapshot `orders.shipping_info` giữ recipient/address hai cấp, `warehouseId`,
parcel và carrier/serviceType được backend chọn. Payment/event consumer dùng
snapshot đã lưu; không tái đọc địa chỉ hoặc số đo hiện tại để thay dữ liệu đơn.

Shipping lỗi trước reserve nên không có reservation. Inventory từ chối hoặc
timeout làm transaction Commerce rollback. Nếu Inventory đã giữ hàng nhưng
response bị mất hoặc Commerce thất bại sau đó, stock có thể ở trạng thái HELD
cho tới expiry job; không gọi release bù trong luồng #138.

## Cấu hình và truy cập

Config Server `commerce-service.yml`:

| Key | Mặc định | Ý nghĩa |
| --- | --- | --- |
| `nexus.order.inventory-base-url` | rỗng | Discovery `inventory-service`; URL override theo môi trường |
| `nexus.order.shipping-base-url` | rỗng | Discovery `shipment-service`; URL override theo môi trường |
| `nexus.order.remote-timeout-ms` | 1800 | Timeout một lời gọi inventory, giới hạn cấu hình tối đa 2200 ms; mọi quote/reserve dùng chung ngân sách checkout 2600 ms |
| `nexus.order.shipping-timeout-ms` | 3500 | Timeout một lời gọi quote sang shipment-service (tối đa 4000 ms), dài hơn ngân sách nội bộ 3000 ms của shipment; trong checkout vẫn bị cắt bởi ngân sách chung 2600 ms |
| `nexus.order.remote-breaker-failure-threshold` | 5 | Số failure khả dụng trước khi mở circuit riêng theo dependency |
| `nexus.order.remote-breaker-open-ms` | 30000 | Thời gian mở circuit trước probe |

Feign chuyển nguyên bearer của buyer; không retry POST giữ hàng. Lỗi nghiệp vụ
như thiếu stock/địa chỉ sai không được dùng để mở circuit. Commerce không giữ mã
kho. Vì quote diễn ra trước reserve và gửi `warehouseId=null`, cấu hình
`SHIPPING_DEFAULT_WAREHOUSE_ID` phải trỏ đúng kho mặc định mà Inventory resolve.
Xác minh UUID này khi dựng môi trường; không suy ra từ tên kho.

`GET /api/v1/orders/groups/{id}` yêu cầu `ORDER.VIEW`, buyer owner hoặc ADMIN.
Buyer khác nhận 403; group không có nhận 404. `OrderResponse` của detail và list
có `orderGroupId`, `subtotal`, `shippingFee`, `discountAmount`, `taxAmount`.
Gateway kiểm tra privilege rồi chuyển bearer; Commerce kiểm tra ownership.

| Trường hợp | HTTP/code |
| --- | --- |
| Inventory thiếu hàng | 409 `COMMERCE_INSUFFICIENT_STOCK`, có `skuId`, `available`, `requested` |
| Inventory timeout/down/circuit mở | 503 `COMMERCE_INVENTORY_UNAVAILABLE` |
| Shipping timeout/down/circuit mở hoặc response không hợp lệ | 503 `COMMERCE_SHIPPING_UNAVAILABLE` |
| SKU thiếu số đo | 409 `COMMERCE_SHIPPING_METADATA_REQUIRED` |
| Kiện vượt giới hạn | 409 `COMMERCE_INVALID_PARCEL` |
| Province/ward không hợp lệ theo shipping | 400 `COMMERCE_INVALID_SHIPPING_ADDRESS` |
| Carrier không có dịch vụ phù hợp | 422 `COMMERCE_SHIPPING_NOT_AVAILABLE` |
