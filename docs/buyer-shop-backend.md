# Buyer Shop: API, Supabase và dữ liệu demo

Đối chiếu source trên `origin/develop`, ngày 10/11/2026. Đây là báo cáo source và kiểm tra local; không thay cho trạng thái phát hành của các nhóm.

## API thực tế trong code

| Giao diện | API đã có | Giới hạn thực tế |
| --- | --- | --- |
| Danh mục/home/list | `GET /api/v1/categories/tree`, `/categories/{id}`, `/products` | Product list chỉ nhận `categoryId,page,size`. Chưa có full-text search, price/brand/rating filter hoặc sort. |
| Chi tiết sản phẩm | `GET /api/v1/products/{id}`, `/products/{id}/skus`, `/skus/{id}` | Có description, variants, ảnh và giá SKU; chưa có API đánh giá sản phẩm, specifications có cấu trúc, wishlist hoặc seller storefront. |
| Ảnh Supabase | `POST /api/v1/products/{id}/images`, `DELETE .../{imageId}`, `PUT .../order` | Seller sở hữu sản phẩm + `PRODUCT.UPDATE`; multipart field `file`; JPEG/PNG/WebP, tối đa 5 MB và 5 ảnh theo cấu hình. |
| Đấu giá | `GET /api/v1/auctions?status=ACTIVE` hoặc `SCHEDULED`, `GET /api/v1/auctions/{id}` | Có list/detail, create/schedule. Đọc controller để xác nhận tính năng bidding riêng. |
| Giỏ hàng | `/api/v1/carts/me`, `/me/items`, `/me/items/{id}`, `/me/pricing`, `/me/validate`, `/guest`, `/me/merge` | Dữ liệu riêng cần Keycloak JWT; item quantity/update/remove đã có controller. |
| Checkout | `POST /api/v1/checkout/preview`, `POST /api/v1/orders` | Shipping preview có thể trả `shippingFee=null`. Chưa có controller provinces/districts/wards trong shipment-service dù gateway đã khai báo route/quyền. Không coi phí demo là phí thanh toán thật. |
| Kết quả/đơn hàng | `GET /api/v1/orders`, `/orders/{id}`, `/orders/{id}/history`, `POST /orders/{id}/cancel` | OrderResponse chưa có shipping address, payment fields hoặc orderGroupId; FE phải dùng dữ liệu DTO thật và đánh dấu phần minh họa. |
| Thanh toán | `POST /api/v1/payments`, SePay webhook | Initiation/provider riêng; dữ liệu demo không gửi tiền và không mô phỏng webhook thành công. |
| Rating | rating-service có schema/consumer | Chưa có public controller để đọc reviews/rating cho Product Detail. |

Product list đã trả `images` trên develop qua `ProductService.attachImages` và một truy vấn batch `findImagesForProducts`. OpenAPI `Product.images` hiện là optional; không cần thêm N+1 detail requests để lấy ảnh card.

## Cấu hình Supabase

- Project: `https://nzjvjvyqxcisjgvglwvj.supabase.co`.
- Bucket public: `product-images`.
- BE dùng `SUPABASE_URL`, `SUPABASE_SERVICE_KEY`, `SUPABASE_BUCKET` trong `infra/local-dev/.env` (gitignored).
- `SUPABASE_PUBLISHABLE_KEY` chỉ là client key public, không thay thế service key phía BE. Đọc ảnh public không cần chuyển key/token lên URL.
- FE gửi multipart tới BE; BE kiểm tra owner, giới hạn số ảnh, MIME thực, kích thước, upload object rồi lưu URL vào catalog DB. Không đưa service key lên trình duyệt.

Seller uploads use the authenticated product-image API; no local upload wrapper
is required. See [the image API](testing/product-image-upload.md). Keep the service
key on the backend and use the returned public URL in the frontend.

For local startup and persistent data, follow [the setup guide](buyer-shop-data-setup.md).
