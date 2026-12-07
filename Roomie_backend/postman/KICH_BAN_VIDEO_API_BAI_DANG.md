# Kịch bản quay video demo API: Đăng phòng, quản lý bài, đánh giá, báo cáo, kiểm duyệt

Người thực hiện: Đinh Nguyễn Khánh Quỳnh (23521331), module `Roomie_backend/src/modules/posts`.

Bộ Postman đi kèm: `Roomie_backend/postman/Roomie_BaiDang.postman_collection.json` (89 request, sắp đúng thứ tự các cảnh bên dưới). Mỗi request đã có sẵn body, token và test kiểm tra mã trả về, nên khi quay chỉ cần bấm **Send** rồi chỉ vào kết quả.

---

## 1. Danh sách API

Mọi đường dẫn bắt đầu bằng `http://localhost:3000/api/v1`. Lỗi luôn có dạng `{ "error": { "code", "message", "details" } }`.

### 1.1. Đăng bài và quản lý bài (chủ bài, cần đăng nhập)

| # | Method | Đường dẫn | Chức năng | Mã trả về |
|---|---|---|---|---|
| 1 | GET | `/amenities` | Danh sách tiện ích (không cần đăng nhập) | 200 |
| 2 | POST | `/me/room-posts` | Tạo bản nháp mới | 201, 401, 409 `TOO_MANY_DRAFTS` (tối đa 10 nháp) |
| 3 | GET | `/me/room-posts?group=active` hoặc `?moderationStatus=draft` | Bài của tôi / bản nháp, có phân trang | 200, 422 |
| 4 | GET | `/me/room-posts/stats` | Số liệu: tổng bài, lượt quan tâm, bài đang hiển thị | 200 |
| 5 | GET | `/me/room-posts/:postId` | Chi tiết bài của tôi | 200, 404, 422 |
| 6 | PATCH | `/me/room-posts/:postId` | Lưu từng bước (bước 1-4) | 200, 404, 422 |
| 7 | POST | `/me/room-posts/:postId/submit` | Gửi duyệt | 200, 409 `ALREADY_SUBMITTED`/`ALREADY_APPROVED`, 422 `POST_INCOMPLETE` |
| 8 | PATCH | `/me/room-posts/:postId/listing-status` | Đang tìm / Đã đủ người / Ẩn | 200, 409 `NOT_APPROVED`/`POST_EXPIRED`, 422 |
| 9 | POST | `/me/room-posts/:postId/renew` | Gia hạn thêm 30 ngày (khi còn ≤ 7 ngày) | 200, 409 `RENEW_TOO_EARLY`/`NOT_APPROVED` |
| 10 | DELETE | `/me/room-posts/:postId` | Bỏ nháp / xóa bài | 204, 404 |

### 1.2. Ảnh và video của bài

| # | Method | Đường dẫn | Chức năng | Mã trả về |
|---|---|---|---|---|
| 11 | POST | `/me/room-posts/:postId/images` | Tải ảnh (form-data `images`, tối đa 10 ảnh, mỗi ảnh ≤ 5MB, JPG/PNG/WEBP) | 201, 422 `INVALID_FILE` |
| 12 | PUT | `/me/room-posts/:postId/images/order` | Đổi thứ tự, chọn ảnh bìa | 200, 422 |
| 13 | DELETE | `/me/room-posts/:postId/images/:imageId` | Xóa ảnh | 200, 404 |
| 14 | POST | `/me/room-posts/:postId/videos` | Tải video (form-data `video` MP4 ≤ 120 giây, ≤ 200MB + `thumbnail`) | 201, 409 `TOO_MANY_VIDEOS`, 422 `INVALID_FILE` |
| 15 | PUT | `/me/room-posts/:postId/videos/order` | Đổi thứ tự video | 200, 422 |
| 16 | DELETE | `/me/room-posts/:postId/videos/:videoId` | Xóa video | 200, 404 |

### 1.3. Lịch sử giá

| # | Method | Đường dẫn | Chức năng | Mã trả về |
|---|---|---|---|---|
| 17 | GET | `/room-posts/:postId/price-history?months=6` | Lịch sử giá công khai (1-24 tháng) | 200, 404, 422 |
| 18 | GET | `/me/room-posts/:postId/price-history` | Lịch sử giá cho chủ bài | 200, 404 |

### 1.4. Đánh giá phòng

| # | Method | Đường dẫn | Chức năng | Mã trả về |
|---|---|---|---|---|
| 19 | GET | `/room-posts/:postId/reviews` | Danh sách đánh giá, điểm trung bình, phân bố sao | 200, 404 |
| 20 | GET | `/room-posts/:postId/reviews/me` | Đánh giá của tôi | 200, 404 |
| 21 | PUT | `/room-posts/:postId/reviews/me` | Viết mới (201) hoặc sửa (200) | 201, 200, 403, 409 `REVIEW_HIDDEN`, 422 |
| 22 | DELETE | `/room-posts/:postId/reviews/me` | Xóa đánh giá | 204, 404, 409 `REVIEW_HIDDEN` |

### 1.5. Báo cáo vi phạm

| # | Method | Đường dẫn | Chức năng | Mã trả về |
|---|---|---|---|---|
| 23 | POST | `/reports` | Báo cáo bài hoặc đánh giá (form-data, 0-3 ảnh) | 201, 404, 409 `ALREADY_REPORTED`, 422 |
| 24 | GET | `/me/reports` | Báo cáo tôi đã gửi | 200 |

### 1.6. Quản trị (chỉ tài khoản admin)

| # | Method | Đường dẫn | Chức năng | Mã trả về |
|---|---|---|---|---|
| 25 | GET | `/admin/room-posts?moderationStatus=pending` | Danh sách bài chờ duyệt (lọc, tìm kiếm) | 200, 403 |
| 26 | GET | `/admin/room-posts/:postId` | Chi tiết bài | 200, 404 |
| 27 | POST | `/admin/room-posts/:postId/approve` | Duyệt bài | 200, 404, 409 `NOT_PENDING`/`POST_CHANGED` |
| 28 | POST | `/admin/room-posts/:postId/reject` | Từ chối kèm lý do (≥ 5 ký tự) | 200, 409, 422 |
| 29 | POST | `/admin/room-posts/:postId/restore` | Hiển thị lại bài bị ẩn do vi phạm | 200, 409 `NOT_HIDDEN_BY_ADMIN` |
| 30 | GET | `/admin/reports?status=open` | Danh sách báo cáo | 200 |
| 31 | GET | `/admin/reports/:reportId` | Chi tiết báo cáo | 200, 404 |
| 32 | PATCH | `/admin/reports/:reportId` | Xử lý báo cáo, ẩn bài / ẩn đánh giá | 200, 409 `REPORT_CLOSED`/`INVALID_TRANSITION`/`REPORT_CHANGED`, 422 |

### 1.7. Ý nghĩa các mã HTTP

| Mã | Ý nghĩa trong Roomie |
|---|---|
| 200 OK | Thành công, có dữ liệu trả về |
| 201 Created | Tạo mới thành công (bản nháp, ảnh, video, đánh giá, báo cáo) |
| 204 No Content | Xóa thành công, không có body |
| 401 Unauthorized | Chưa đăng nhập (`UNAUTHORIZED`) hoặc token sai / hết hạn (`TOKEN_INVALID`) |
| 403 Forbidden | Đã đăng nhập nhưng không có quyền (người dùng gọi API admin, tự đánh giá bài mình) |
| 404 Not Found | Không có dữ liệu, hoặc bài của người khác (không để lộ bài chưa duyệt) |
| 409 Conflict | Đúng định dạng nhưng sai trạng thái nghiệp vụ (đã gửi duyệt, đã báo cáo, đủ 3 video...) |
| 422 Unprocessable | Dữ liệu sai: `VALIDATION_ERROR` (có `details` từng trường), `INVALID_FILE`, `POST_INCOMPLETE` |

---

## 2. Chuẩn bị trước khi quay

1. Chạy backend:
   ```bash
   cd Roomie_backend
   ```
   ```bash
   npm run migrate
   ```
   ```bash
   npm run seed
   ```
   ```bash
   npm run dev
   ```
   Nên chạy `npm run seed` trên DB sạch ngay trước khi quay để dữ liệu giống kịch bản.
2. Postman: **Import** → chọn `Roomie_BaiDang.postman_collection.json`.
3. Chuẩn bị file trong một thư mục dễ tìm:
   - `phong1.jpg`, `phong2.jpg`: ảnh phòng (JPG/PNG, dưới 5MB).
   - `khong_phai_anh.txt`: file văn bản bất kỳ.
   - `video_ngan.mp4`: video MP4 dưới 2 phút (quay bằng điện thoại 10-20 giây là được; dung lượng nhỏ cho nhanh).
   - `video_dai.mp4`: video MP4 dài hơn 2 phút.
   - `thumb.jpg`: ảnh nhỏ làm thumbnail video.
4. **Chọn file sẵn trước khi quay** cho các request có form-data (thư mục 3, 4, 9): mở tab **Body**, ở các dòng kiểu *File* bấm **Select Files**. Bấm **Save** (Ctrl+S). Lưu ý: video iPhone đuôi `.mov` sẽ bị từ chối, phải là `.mp4`.
5. Giao diện Postman: phóng to chữ (Ctrl + `+`), mở sẵn tab **Test Results** để khán giả thấy dấu tích xanh, thu gọn sidebar trái chỉ còn cây collection.
6. Token có hạn 15 phút. Nếu quay ngắt quãng và gặp `401 TOKEN_INVALID`, chạy lại thư mục **0**.

> Mẹo: Chạy thử toàn bộ một lần (Collection → **Run**), sau đó chạy lại `npm run seed` hoặc tạo bài mới rồi mới quay thật.

---

## 3. Kịch bản quay và lời thoại

Mỗi cảnh: bấm vào request trong collection → nói phần lời thoại → **Send** → chỉ vào mã HTTP góc phải và phần `data` / `error.code`. Thời lượng ước tính ~15 phút cho bản đầy đủ. Bản rút gọn ở mục 4.

Các body JSON dưới đây đã có sẵn trong collection; khi muốn gõ / dán tay thì dùng đúng nội dung này.

### Cảnh mở đầu (30 giây)

**Màn hình:** Postman, mở collection *Roomie - Đăng phòng, quản lý bài, đánh giá, báo cáo, kiểm duyệt*, tab Variables.

**Lời thoại:**
> Xin chào thầy và các bạn, em là Khánh Quỳnh, MSSV 23521331. Trong đồ án Roomie em phụ trách phần đăng phòng, quản lý bài đăng, đánh giá, báo cáo vi phạm và kiểm duyệt của admin. Video này em sẽ demo các API đó trên Postman, gồm cả trường hợp thành công và các trường hợp lỗi cùng mã HTTP trả về. Tất cả API có tiền tố `/api/v1`, lỗi trả về chung một dạng gồm `code`, `message` và `details`.

### Cảnh 0. Đăng nhập 3 vai (40 giây)

**Request:** thư mục `0. Chuẩn bị`: *Kiểm tra server*, rồi 3 request đăng nhập.

```json
{ "email": "ngocanh@roomie.test", "password": "Roomie@123" }
```

**Lời thoại:**
> Để demo đầy đủ em dùng ba tài khoản: chị Ngọc Anh là chủ bài, Mai Linh là người thuê, và tài khoản admin. Sau khi đăng nhập, script trong tab Tests tự lưu access token vào biến của collection, nên các request sau tự gắn header `Authorization: Bearer`.

**Chỉ vào:** `200`, `accessToken`, tab Tests có dòng `pm.collectionVariables.set('ownerToken', ...)`.

### Cảnh 1. Tiện ích và tạo bản nháp (1 phút)

| Request | Kết quả |
|---|---|
| Danh sách tiện ích | `200`, danh sách `code` như `air_conditioning`, `wifi` |
| Tạo bản nháp khi chưa đăng nhập | `401 UNAUTHORIZED` |
| Tạo bản nháp với token sai | `401 TOKEN_INVALID` |
| Tạo bản nháp (lưu postId) | `201`, có `postId`, `moderationStatus: "draft"` |

**Lời thoại:**
> API tiện ích là API công khai, app dùng để hiển thị các chip tiện ích ở bước 2. Khi người dùng bấm "Đăng bài", app gọi `POST /me/room-posts` để tạo một bản nháp rỗng. Nếu chưa đăng nhập, server trả 401 với mã `UNAUTHORIZED`; còn nếu token sai hoặc hết hạn thì cũng là 401 nhưng mã `TOKEN_INVALID`, để app biết cần làm mới token. Khi có token hợp lệ, server trả 201 Created kèm `postId`, số điện thoại liên hệ được điền sẵn từ hồ sơ. Mỗi người tối đa 10 bản nháp, quá thì trả 409 `TOO_MANY_DRAFTS`.

### Cảnh 2. Lưu từng bước và kiểm tra dữ liệu (2 phút)

**Lưu bước 1** → `200`
```json
{
  "postKind": "landlord",
  "title": "Phòng trọ mới xây gần ĐH Công nghệ Thông tin",
  "description": "Phòng 20m2, có gác lửng, cửa sổ thoáng, giờ giấc tự do, khu yên tĩnh.",
  "roomType": "private_room",
  "seekingRoommates": 2,
  "availableFrom": "2027-01-15",
  "draftStep": 1
}
```
> Mỗi lần người dùng bấm "Tiếp tục", app gọi `PATCH` với các trường của bước đó. Trường nào không gửi thì giữ nguyên. `draftStep` giúp app mở đúng bước khi người dùng quay lại bản nháp.

**Gửi duyệt khi còn thiếu thông tin** → `422 POST_INCOMPLETE`
> Nếu gửi duyệt lúc này, server trả 422 `POST_INCOMPLETE` và liệt kê **tất cả** chỗ còn thiếu, mỗi mục có `step` để app nhảy thẳng tới bước cần sửa: chưa có giá ở bước 2, chưa có số điện thoại ở bước 3, chưa có địa chỉ và ghim bản đồ ở bước 4, chưa có ảnh ở bước 5.

**Dữ liệu sai** → `422 VALIDATION_ERROR`
```json
{ "monthlyRent": -500000, "contactPhone": "12345", "roomType": "lau_dai" }
```
> Dữ liệu được kiểm tra bằng thư viện Zod. Gửi giá âm, số điện thoại không đủ 10 số, loại phòng không có trong danh sách thì nhận 422, phần `details` chỉ rõ từng trường và câu báo lỗi tiếng Việt để app hiện ngay dưới ô nhập.

**Tắt cả Zalo lẫn gọi điện** → `422`
```json
{ "allowZalo": false, "allowCall": false }
```
> Bài đăng phải có ít nhất một cách liên hệ, nên tắt cả hai bị từ chối.

**Tiện ích không tồn tại** → `422`
```json
{ "amenityCodes": ["ho_boi"] }
```
> Mã tiện ích phải có trong danh mục admin quản lý.

**Lưu bước 2-4** → `200`
```json
{
  "monthlyRent": 3500000,
  "depositAmount": 3500000,
  "areaM2": 20,
  "utilityCostNote": "Điện 3.500đ/kWh, nước 100.000đ/người",
  "amenityCodes": ["air_conditioning", "wifi", "parking"],
  "preferredGender": "any",
  "preferredOccupations": ["student"],
  "smokingAllowed": false,
  "petsAllowed": false,
  "contactPhone": "0901234567",
  "allowZalo": true,
  "allowCall": true,
  "provinceCode": "79",
  "wardCode": "26800",
  "streetAddress": "12 Đường số 6, Khu phố 6",
  "latitude": 10.87,
  "longitude": 106.803,
  "draftStep": 5
}
```
> Bước 2 là giá và tiện ích, bước 3 là yêu cầu về bạn cùng phòng và liên hệ, bước 4 là vị trí. Server kiểm tra phường có thuộc tỉnh đã chọn không, tọa độ có nằm trong Việt Nam không, rồi tự ghép thành `addressText` "12 Đường số 6, Khu phố 6, Phường Linh Xuân, Thành phố Hồ Chí Minh".

**Xem bài của tôi** → `200`. **Mã bài sai định dạng** (`/me/room-posts/123`) → `422`. **Người khác xem bài nháp của tôi** → `404`.
> Mã bài phải là UUID, sai định dạng thì 422. Còn khi Mai Linh dùng token của mình để mở bài nháp của Ngọc Anh, server trả 404 chứ không phải 403, để không lộ việc bài đó có tồn tại.

### Cảnh 3. Ảnh phòng (1 phút 30)

| Request | Kết quả |
|---|---|
| Tải ảnh lên (2 ảnh) | `201`, ảnh đầu tiên `isCover: true` |
| Không chọn ảnh nào | `422 INVALID_FILE` |
| Gửi file không phải ảnh (.txt) | `422 INVALID_FILE` "Chỉ nhận ảnh JPG, PNG hoặc WEBP" |
| Đổi thứ tự + chọn ảnh bìa | `200` |
| Ảnh bìa không thuộc bài | `422` |
| Xóa 1 ảnh | `200` |

Body *Đổi thứ tự* (biến tự điền từ lần tải ảnh):
```json
{ "imageIds": {{imageIdsReversed}}, "coverImageId": "{{imageId}}" }
```
Body *Ảnh bìa không thuộc bài*:
```json
{ "imageIds": {{imageIds}}, "coverImageId": "00000000-0000-0000-0000-000000000001" }
```

**Lời thoại:**
> Ảnh gửi dạng form-data, field `images`, tối đa 10 ảnh, mỗi ảnh 5MB. Server không chỉ tin đuôi file mà còn đọc vài byte đầu để chắc đó là ảnh thật, nên đổi tên file txt thành jpg cũng bị chặn. Ảnh đầu tiên tự thành ảnh bìa. Người dùng có thể kéo thả đổi thứ tự và chọn ảnh bìa khác; nếu gửi mã ảnh không thuộc bài thì bị 422. Xóa ảnh trả về danh sách ảnh còn lại để app cập nhật luôn.

### Cảnh 4. Video phòng (1 phút 30)

| Request | File | Kết quả |
|---|---|---|
| Tải video MP4 ≤ 2 phút (lần 1) | `video_ngan.mp4` + `thumb.jpg` | `201` |
| Video dài hơn 2 phút | `video_dai.mp4` + `thumb.jpg` | `422 INVALID_FILE` "Video tối đa 120 giây (video này dài ... giây)" |
| Thiếu ảnh thumbnail | chỉ `video_ngan.mp4` | `422 INVALID_FILE` |
| Tải video (lần 2), (lần 3) | `video_ngan.mp4` + `thumb.jpg` | `201` |
| Video thứ 4 | | `409 TOO_MANY_VIDEOS` |
| Đổi thứ tự video | | `200` |
| Xóa 1 video | | `200` |
| Xóa lại video vừa xóa | | `404` |

**Lời thoại:**
> Mỗi bài được tối đa 3 video, mỗi video không quá 2 phút và 200MB, định dạng MP4, kèm một ảnh thumbnail. Thời lượng do server tự đọc từ file MP4 chứ không tin số app gửi lên, nên video dài 2 phút 10 giây bị từ chối với thông báo nêu rõ độ dài. Khi đã đủ 3 video, server kiểm tra số lượng **trước** khi nhận file, trả ngay 409 `TOO_MANY_VIDEOS` để người dùng không phải chờ tải hết video lớn. Xóa một video đã xóa rồi thì nhận 404.

### Cảnh 5. Gửi duyệt, admin từ chối, gửi lại (2 phút)

| Request | Token | Kết quả |
|---|---|---|
| Gửi duyệt | chủ bài | `200`, `moderationStatus: "pending"` |
| Gửi duyệt lần nữa | chủ bài | `409 ALREADY_SUBMITTED` |
| Đổi trạng thái khi bài chưa duyệt | chủ bài | `409 NOT_APPROVED` |
| Người dùng thường gọi API admin | chủ bài | `403 FORBIDDEN` |
| Admin: danh sách bài chờ duyệt | admin | `200` |
| Admin: xem chi tiết bài | admin | `200` |
| Admin: từ chối với lý do quá ngắn | admin | `422` |
| Admin: từ chối bài | admin | `200`, `moderationStatus: "rejected"` |
| Chủ bài xem lý do bị từ chối | chủ bài | `200`, có `rejectionReason` |
| Chủ bài gửi duyệt lại | chủ bài | `200`, về `pending` |

Body từ chối:
```json
{ "reason": "Ảnh chưa rõ phòng, vui lòng bổ sung ảnh chụp thật." }
```

**Lời thoại:**
> Đủ thông tin thì gửi duyệt thành công, bài chuyển sang `pending`. Gửi thêm lần nữa thì 409 vì bài đang chờ duyệt. Các thao tác như đánh dấu đã đủ người chỉ làm được với bài đã duyệt, nên cũng 409 `NOT_APPROVED`.
> Tiếp theo là phía admin. Người dùng thường gọi API admin thì bị 403. Với token admin, em lấy danh sách bài chờ duyệt, xem chi tiết. Từ chối thì bắt buộc nhập lý do ít nhất 5 ký tự. Sau khi từ chối, chủ bài thấy lý do trong `rejectionReason`, đồng thời nhận thông báo đẩy. Chủ bài sửa lại rồi gửi duyệt lại được.

### Cảnh 6. Admin duyệt bài (1 phút)

| Request | Kết quả |
|---|---|
| Duyệt với dữ liệu cũ | `409 POST_CHANGED` |
| Duyệt bài | `200`, `moderationStatus: "approved"`, có `expiresAt` sau 30 ngày |
| Duyệt lại bài đã duyệt | `409 NOT_PENDING` |
| Duyệt bài không tồn tại | `404` |

Body *duyệt với dữ liệu cũ*:
```json
{ "expectedUpdatedAt": "2020-01-01T00:00:00.000Z" }
```

**Lời thoại:**
> Khi admin mở bài, web admin giữ lại thời điểm `updatedAt`. Lúc bấm duyệt sẽ gửi kèm giá trị này; nếu trong lúc đó chủ bài vừa sửa bài thì hai giá trị khác nhau và server trả 409 `POST_CHANGED`, tránh trường hợp admin duyệt một nội dung mình chưa xem. Duyệt thành công thì bài hiển thị 30 ngày. Duyệt lại bài đã duyệt thì 409, mã bài không tồn tại thì 404.

### Cảnh 7. Quản lý bài đã đăng và lịch sử giá (1 phút 30)

| Request | Body | Kết quả |
|---|---|---|
| Bài của tôi (đang hiển thị) | | `200`, có `meta.page/limit/total` |
| Bản nháp của tôi | | `200` |
| Số liệu bài đăng | | `200` |
| Đánh dấu đã đủ người | `{ "listingStatus": "filled" }` | `200` |
| Trạng thái không hợp lệ | `{ "listingStatus": "abc" }` | `422` |
| Mở lại tin | `{ "listingStatus": "searching" }` | `200` |
| Gia hạn khi còn hạn dài | | `409 RENEW_TOO_EARLY` |
| Sửa giá thuê → bài tự về chờ duyệt lại | `{ "monthlyRent": 3200000 }` | `200`, `requiresReapproval: true` |
| Admin duyệt lại sau khi sửa giá | | `200` |
| Lịch sử giá (công khai) | | `200` |
| Lịch sử giá: months ngoài 1-24 | `?months=50` | `422` |
| Lịch sử giá của chủ bài | | `200` |

**Lời thoại:**
> Màn "Bài đăng của tôi" dùng API danh sách có phân trang và API số liệu. Chủ bài đổi trạng thái giữa đang tìm, đã đủ người và ẩn mà không cần duyệt lại. Gia hạn chỉ cho phép khi bài còn từ 7 ngày trở xuống, nên bài vừa duyệt bị 409 kèm ngày hết hạn.
> Nhưng nếu chủ bài sửa nội dung quan trọng như giá, địa chỉ, tiêu đề hay ảnh, trigger trong PostgreSQL tự đưa bài về chờ duyệt và API trả `requiresReapproval: true` để app báo cho người dùng. Sau khi admin duyệt lại, giá mới được ghi vào lịch sử giá, người thuê xem được giá thay đổi qua các tháng.

### Cảnh 8. Đánh giá phòng (1 phút 30)

| Request | Token | Body | Kết quả |
|---|---|---|---|
| Xem đánh giá của tôi khi chưa viết | người thuê | | `404` |
| Chấm 6 sao | người thuê | `{ "rating": 6 }` | `422` |
| Chủ bài tự đánh giá bài mình | chủ bài | `{ "rating": 5, "comment": "Phòng của tôi tốt nhất" }` | `403` |
| Viết đánh giá mới | người thuê | `{ "rating": 4, "comment": "Phòng sạch, chủ nhà thân thiện, giá hợp lý." }` | `201` |
| Sửa đánh giá | người thuê | `{ "rating": 5, "comment": "Ở được 1 tháng, rất hài lòng." }` | `200` |
| Danh sách đánh giá + điểm trung bình | không | | `200`, `meta.averageRating`, `distribution` |
| Đánh giá bài khác (để demo xóa) | người thuê | `{ "rating": 3, "comment": "Tạm ổn" }` | `201` |
| Xóa đánh giá | người thuê | | `204` |
| Xóa lại đánh giá đã xóa | người thuê | | `404` |

**Lời thoại:**
> Mỗi người chỉ có một đánh giá cho mỗi bài, nên em dùng `PUT /reviews/me`: lần đầu là tạo mới, trả 201; lần sau là sửa, trả 200. Số sao phải từ 1 đến 5. Chủ bài không được tự đánh giá bài mình, server trả 403. API danh sách là công khai, trả kèm điểm trung bình, số lượt và phân bố từng mức sao để app vẽ biểu đồ. Xóa thành công trả 204 No Content, không có body.

### Cảnh 9. Báo cáo vi phạm (1 phút 30)

Form-data (tab Body → form-data):

| Request | Token | Các field | Kết quả |
|---|---|---|---|
| Chủ bài báo cáo bài của chính mình | chủ bài | `postId={{postId}}`, `reasonCode=scam` | `422` |
| Lý do 'other' nhưng không mô tả | người thuê | `postId`, `reasonCode=other` | `422` |
| Báo cáo bài đăng (kèm ảnh) | người thuê | `postId`, `reasonCode=false_information`, `description=Ảnh không đúng với thực tế`, `images=<file>` | `201` |
| Báo cáo trùng | người thuê | `postId`, `reasonCode=scam` | `409 ALREADY_REPORTED` |
| Chủ bài báo cáo một đánh giá | chủ bài | `postId`, `reviewId={{reviewId}}`, `reasonCode=inappropriate_content`, `description=Đánh giá sai sự thật` | `201` |
| Báo cáo của tôi | người thuê | | `200` |

`reasonCode` hợp lệ: `false_information`, `scam`, `inappropriate_content`, `duplicate`, `other`.

**Lời thoại:**
> Người dùng báo cáo một bài đăng hoặc một đánh giá, chọn lý do và đính kèm tối đa 3 ảnh làm bằng chứng. Không được báo cáo bài của chính mình; chọn lý do "Khác" thì bắt buộc mô tả. Khi một báo cáo còn đang chờ xử lý, gửi trùng sẽ bị 409. Chủ bài cũng có thể báo cáo một đánh giá sai sự thật trên bài của mình bằng cách gửi thêm `reviewId`.

### Cảnh 10. Admin xử lý báo cáo (2 phút)

| Request | Body | Kết quả |
|---|---|---|
| Admin: danh sách báo cáo đang mở | | `200` |
| Admin: chi tiết báo cáo bài | | `200`, có ảnh đính kèm |
| Ẩn bài khi chưa kết luận | `{ "status": "under_review", "hidePost": true }` | `422` |
| Chuyển sang đang xem xét | `{ "status": "under_review" }` | `200` |
| Chuyển 'đang xem xét' lần nữa | `{ "status": "under_review" }` | `409 INVALID_TRANSITION` |
| Báo cáo đánh giá nhưng đòi ẩn bài | `{ "status": "resolved", "hidePost": true, "resolutionNote": "Vi phạm nội dung" }` | `422` |
| Ẩn đánh giá vi phạm | `{ "status": "resolved", "hideReview": true, "resolutionNote": "Đánh giá chứa nội dung không phù hợp" }` | `200` |
| Người viết sửa đánh giá đã bị ẩn (token người thuê) | `{ "rating": 3 }` | `409 REVIEW_HIDDEN` |
| Kết luận vi phạm + ẩn bài | `{ "status": "resolved", "hidePost": true, "resolutionNote": "Ảnh đăng không đúng thực tế" }` | `200` |
| Sửa báo cáo đã đóng | `{ "status": "rejected" }` | `409 REPORT_CLOSED` |
| Admin: hiển thị lại bài bị ẩn | | `200` |
| Hiển thị lại bài không bị ẩn | | `409 NOT_HIDDEN_BY_ADMIN` |
| Báo cáo không tồn tại | | `404` |

**Lời thoại:**
> Phía admin, báo cáo đi theo luồng: đã gửi, đang xem xét, rồi kết thúc là xử lý hoặc bác bỏ. Chỉ khi kết luận `resolved` mới được ẩn bài, và lý do ẩn phải từ 5 ký tự để chủ bài biết vì sao. Với báo cáo đánh giá thì phải ẩn đánh giá chứ không ẩn cả bài. Đánh giá đã bị ẩn thì người viết không sửa hay xóa được nữa, nhận 409 `REVIEW_HIDDEN`.
> Khi ẩn bài, các báo cáo khác đang mở về bài đó được đóng luôn, người báo cáo và chủ bài đều nhận thông báo. Báo cáo đã đóng thì không sửa được. Nếu sau này chủ bài khiếu nại hợp lý, admin dùng API restore để hiển thị lại bài; API này chỉ áp dụng cho bài bị ẩn do vi phạm.

### Cảnh 11. Xóa bài (30 giây)

| Request | Kết quả |
|---|---|
| Tạo bản nháp để xóa | `201` |
| Bỏ bản nháp | `204` |
| Xem bài đã xóa | `404` |

**Lời thoại:**
> Cuối cùng là xóa bài. Bản nháp thì xóa hẳn, còn bài đã từng đăng thì xóa mềm để giữ lịch sử duyệt và báo cáo, nhưng ảnh, video trên server được xóa thật. Xóa thành công trả 204, gọi lại thì 404.

### Cảnh kết (20 giây)

**Màn hình:** Collection → **Run** → chạy cả thư mục (hoặc cho xem lại Test Results toàn xanh).

**Lời thoại:**
> Như vậy em đã demo 32 API thuộc phần đăng phòng, quản lý bài, đánh giá, báo cáo và kiểm duyệt, với đầy đủ các mã 200, 201, 204, 401, 403, 404, 409 và 422. Mỗi request trong collection đều có test tự kiểm tra mã trả về. Em cảm ơn thầy và các bạn đã theo dõi.

---

## 4. Bản rút gọn (5-7 phút)

Nếu video bị giới hạn thời gian, chỉ quay những request sau (mỗi mã HTTP xuất hiện ít nhất một lần):

1. Đăng nhập CHỦ BÀI, NGƯỜI THUÊ, ADMIN (200)
2. Tạo bản nháp khi chưa đăng nhập (401) → Tạo bản nháp (201)
3. Lưu bước 1 (200) → Gửi duyệt khi còn thiếu (422 POST_INCOMPLETE) → Dữ liệu sai (422 VALIDATION_ERROR) → Lưu bước 2-4 (200)
4. Người khác xem bài nháp của tôi (404)
5. Tải ảnh lên (201) → Gửi file không phải ảnh (422 INVALID_FILE)
6. Gửi duyệt (200) → Gửi duyệt lần nữa (409)
7. Người dùng thường gọi API admin (403) → Admin duyệt bài (200)
8. Chủ bài tự đánh giá (403) → Viết đánh giá mới (201) → Sửa đánh giá (200)
9. Báo cáo bài đăng (201) → Báo cáo trùng (409)
10. Admin: Kết luận vi phạm + ẩn bài (200) → Hiển thị lại bài (200)
11. Bỏ bản nháp (204)

---

## 5. Xử lý sự cố khi quay

| Gặp | Cách xử lý |
|---|---|
| `401 TOKEN_INVALID` | Token hết hạn 15 phút: chạy lại thư mục 0 |
| `404` ở các request dùng `{{postId}}` | Chưa chạy *Tạo bản nháp (lưu postId)*, hoặc đã xóa bài đó |
| `422 INVALID_FILE` "Chỉ nhận video MP4" ở video hợp lệ | File không phải `.mp4` thật (ví dụ `.mov` đổi đuôi); xuất lại bằng điện thoại hoặc phần mềm cắt video |
| `409 TOO_MANY_VIDEOS` ở cảnh video dài / thiếu thumbnail | Đã đủ 3 video: xóa bớt 1 video rồi quay lại |
| `409 ALREADY_REPORTED` ở lần quay lại | Báo cáo cũ chưa xử lý: chạy cảnh 10 trước hoặc `npm run seed` trên DB sạch |
| `201` thay vì `200` ở *Đánh giá bài khác* | Bình thường: lần đầu là tạo mới; đánh giá đã có thì là sửa (200) |
| `409 TOO_MANY_DRAFTS` | Tài khoản đã có 10 bản nháp: xóa bớt (thư mục 11) |
