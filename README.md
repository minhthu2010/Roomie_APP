<p align="center">
  <a href="https://www.uit.edu.vn/" title="Trường Đại học Công nghệ Thông tin" style="border: 5;">
    <img src="https://i.imgur.com/WmMnSRt.png" alt="Trường Đại học Công nghệ Thông tin | University of Information Technology">
  </a>
</p>

<!-- Title -->
<h1 align="center"><b>Phát triển ứng dụng trên thiết bị di động - NT118.R13</b></h1>

<h2 align="center">ROOMIE – Ứng dụng tìm phòng trọ và bạn cùng phòng</h2>

## Mục lục

- [Thông tin môn học](#thông-tin-môn-học)
- [Thành viên nhóm](#thành-viên-nhóm)
- [Giới thiệu đề tài](#giới-thiệu-đề-tài)
- [Chức năng](#chức-năng)
- [Công nghệ sử dụng](#công-nghệ-sử-dụng)
- [Kiến trúc hệ thống](#kiến-trúc-hệ-thống)
- [Cấu trúc repository](#cấu-trúc-repository)
- [Cài đặt và chạy](#cài-đặt-và-chạy)
- [Tài khoản dùng thử](#tài-khoản-dùng-thử)
- [Tổng quan API](#tổng-quan-api)


## Thông tin môn học

| | |
|---|---|
| Trường | Đại học Công nghệ Thông tin – ĐHQG TP.HCM |
| Môn học | Phát triển ứng dụng trên thiết bị di động |
| Mã lớp | NT118.R13 |
| Giảng viên | Thái Huy Tân |
| Đề tài | Roomie – Ứng dụng tìm phòng trọ và bạn cùng phòng |

## Thành viên nhóm

| STT | MSSV | Họ và tên | Phụ trách |
|---|---|---|---|
| 1 | 23521474 | Nguyễn Minh Thi | Tài khoản, hồ sơ, cài đặt, thông báo, khóa tài khoản |
| 2 | 23521331 | Đinh Nguyễn Khánh Quỳnh | Đăng phòng, quản lý bài đăng, đánh giá, báo cáo, kiểm duyệt |
| 3 | 23521542 | Nguyễn Minh Thư | Tìm phòng, bản đồ, bài test thói quen, độ tương thích, trang tổng quan |

## Giới thiệu đề tài

Phần lớn các tin đăng tìm phòng trò và bạn ở ghép hiện nay nằm rải rác trong các hội nhóm mạng xã hội. Người tìm phòng phải tự lọc theo giá và khu vực, và gần như không có cách nào biết trước người ở cùng sinh hoạt ra sao.

**Roomie** giải quyết việc đó bằng ứng dụng Android dành cho sinh viên và người đi làm. Người dùng có thể đăng phòng, tìm phòng theo trường học hoặc khu vực, và xem phòng trên bản đồ. Điểm khác là bài test thói quen sinh hoạt: người tìm phòng và người đăng phòng cùng trả lời một bộ câu hỏi, rồi ứng dụng tính phần trăm phù hợp giữa hai bên theo từng nhóm tiêu chí.

Đi kèm ứng dụng là một trang web quản trị. Quản trị viên dùng nó để duyệt bài đăng, xử lý báo cáo vi phạm, khóa tài khoản, quản lý danh mục và theo dõi số liệu thống kê.

## Chức năng

### Ứng dụng Android

**Tài khoản và hồ sơ**

- Đăng ký bằng email, xác thực bằng mã OTP 6 số gửi qua email.
- Đăng nhập bằng email và mật khẩu, hoặc bằng tài khoản Google.
- Quên mật khẩu: nhận mã qua email rồi đặt mật khẩu mới.
- Thiết lập hồ sơ lần đầu: tên hiển thị, số điện thoại, nghề nghiệp, ngân sách, ngày dọn vào và mục tiêu sử dụng.
- Sửa hồ sơ, đổi ảnh đại diện, đổi mật khẩu, bật hoặc tắt nhận thông báo.
- Đổi mật khẩu thì các thiết bị khác bị đăng xuất, thiết bị đang dùng vẫn giữ phiên.

**Tìm phòng**

- Trang Khám phá gợi ý phòng, kèm phần trăm phù hợp với người dùng.
- Tìm theo trường học hoặc địa chỉ trong bán kính 3 km, lọc theo giá, loại phòng, giới tính, tiện ích và sắp xếp kết quả.
- Bản đồ giá phòng, có nút lọc nhanh các phòng phù hợp từ 80% trở lên.
- Chi tiết phòng: thư viện ảnh và video, lịch sử giá, vị trí, các địa điểm gần đó, độ tương thích theo từng tiêu chí và hồ sơ người đăng.
- Lưu phòng yêu thích, liên hệ người đăng qua Zalo hoặc gọi điện.
- Chấm sao và viết đánh giá cho phòng. Không thể đánh giá bài của chính mình.
- Báo cáo bài đăng hoặc đánh giá vi phạm, có thể đính kèm ảnh.

**Bài test thói quen sinh hoạt**

- Bộ câu hỏi chia theo nhóm tiêu chí, mỗi câu có trọng số riêng.
- Người dùng có thể sửa lại từng câu trả lời sau khi làm xong.
- Độ tương thích được tính bằng trung bình có trọng số giữa câu trả lời của người tìm phòng và của bài đăng.

**Đăng phòng và quản lý bài**

- Hai loại bài: "Tôi đang ở, tìm bạn ở ghép" và "Tôi là chủ nhà, cho thuê phòng".
- Đăng phòng theo từng bước: thông tin cơ bản, giá, người ở ghép mong muốn, vị trí, ảnh và video, bài test của phòng. Chủ nhà không cần làm bài test của phòng.
- Tối đa 10 ảnh và 3 video, mỗi video không quá 2 phút.
- Bản nháp được tự lưu, có màn xem trước trước khi gửi duyệt.
- Bài đăng của tôi: đổi trạng thái, ẩn hoặc hiện, gia hạn 30 ngày, gửi duyệt lại, sửa và xóa.

**Thông báo**

- Thông báo trong ứng dụng và thông báo đẩy qua Firebase Cloud Messaging.
- Báo khi bài được duyệt hoặc bị từ chối, khi bài sắp hết hạn hoặc đã hết hạn, và khi báo cáo đã được xử lý.
- Đánh dấu đã đọc từng thông báo hoặc tất cả, xóa thông báo.

### Web quản trị

- **Tổng quan:** chọn khoảng 7, 30 hoặc 90 ngày.
  - Số người dùng mới, bài đăng mới, lượt liên hệ và lượt lưu, có so sánh với kỳ trước.
  - Biểu đồ hoạt động theo thời gian, phân bố giá thuê, giá theo loại phòng.
  - Các phường có nhiều phòng nhất, tỷ lệ bài theo trạng thái, kênh liên hệ.
  - Mọi biểu đồ đều xem được dưới dạng bảng.
- **Bài đăng:** xem danh sách và chi tiết, duyệt, từ chối kèm lý do, hiển thị lại bài đã ẩn.
- **Báo cáo vi phạm:** xem và xử lý báo cáo, ẩn bài hoặc ẩn đánh giá bị báo cáo.
- **Người dùng:** tìm kiếm, lọc theo trạng thái, khóa và mở khóa tài khoản.
- **Tiện ích phòng:** thêm, sửa, ẩn, xóa. Tiện ích đang được phòng nào đó sử dụng thì không xóa được.
- **Bộ câu hỏi lối sống:** tạo phiên bản nháp, thêm, sửa, xóa và sắp xếp câu hỏi, rồi phát hành.

## Công nghệ sử dụng

| Thành phần | Công nghệ |
|---|---|
| Ứng dụng Android | Java, Android SDK (minSdk 24, targetSdk 37), Material Components |
| Gọi API | Retrofit 2.11, OkHttp 4.12, Gson |
| Hình ảnh, video | Glide 4.16, Media3 ExoPlayer 1.8 |
| Bản đồ | osmdroid 6.1 (OpenStreetMap) |
| Đăng nhập Google | Credential Manager, Google Identity |
| Thông báo đẩy | Firebase Cloud Messaging |
| Backend | Node.js, Express 5, Zod, JWT, bcrypt, Multer, Nodemailer |
| Cơ sở dữ liệu | PostgreSQL 13 trở lên |
| Web quản trị | React 19, React Router 7, Vite 7 |
| Kiểm thử API | Postman |

## Kiến trúc hệ thống

```
┌──────────────────┐       ┌──────────────────┐
│  Ứng dụng Android│       │  Web quản trị    │
│  (Java)          │       │  (React + Vite)  │
└────────┬─────────┘       └────────┬─────────┘
         │      REST API, JSON, JWT │
         └────────────┬─────────────┘
                      ▼
           ┌──────────────────────┐        ┌──────────────┐
           │  Roomie API          │───────▶│  PostgreSQL  │
           │  Node.js + Express   │        └──────────────┘
           └──────────┬───────────┘
                      │ Gmail SMTP (OTP), Firebase (push), Google (đăng nhập)
                      ▼
               Dịch vụ bên ngoài
```

- Ứng dụng và web quản trị dùng chung một API và một hệ thống tài khoản. Chỉ tài khoản có vai trò `admin` mới vào được web quản trị.
- Xác thực bằng access token JWT ngắn hạn và refresh token có xoay vòng. Refresh token cũ bị dùng lại thì mọi phiên của tài khoản bị thu hồi.
- Ảnh và video tải lên được lưu trong thư mục `Roomie_backend/uploads`.
- Sau khi build, web quản trị được chính backend phục vụ ở đường dẫn `/admin/`.

## Cấu trúc repository

```
Roomie_APP/
├── app/                          # Ứng dụng Android
│   └── src/main/java/com/example/roomie/
│       ├── common/               # Tiện ích dùng chung
│       ├── data/                 # Gọi API (Retrofit), model
│       └── ui/                   # Màn hình theo chức năng
│           ├── auth/             # Đăng ký, đăng nhập, OTP, quên mật khẩu
│           ├── profile/          # Hồ sơ, cài đặt
│           ├── home/  search/  filter/  map/
│           ├── room/  saved/  review/  report/
│           ├── post/  myposts/  media/
│           └── quiz/  matching/  # Bài test thói quen, độ tương thích
├── Roomie_backend/               # REST API
│   ├── migrations/               # Script tạo và cập nhật bảng
│   ├── scripts/                  # migrate, seed, create-admin, import dữ liệu
│   ├── postman/                  # Collection kiểm thử API
│   └── src/modules/
│       ├── accounts/             # Tài khoản, hồ sơ, thông báo, khóa tài khoản
│       ├── posts/                # Đăng bài, đánh giá, báo cáo, kiểm duyệt
│       ├── discovery/            # Tìm phòng, bản đồ, bài test, độ tương thích
│       └── admin/                # Tổng quan, bộ câu hỏi, tiện ích
├── Roomie_admin/                 # Web quản trị
│   └── src/pages/                # Dashboard, Posts, Reports, Users, Amenities, Questionnaire
└── screenshots/
```

## Cài đặt và chạy

### Yêu cầu

- Node.js 
- PostgreSQL 13 trở lên, có extension `pgcrypto` và `unaccent`
- Android Studio, máy ảo hoặc điện thoại Android 7.0 (API 24) trở lên

### 1. Backend

```bash
cd Roomie_backend
npm install
cp .env.example .env
npm run migrate      # tạo bảng; chạy lại mỗi khi có migration mới
npm run seed         # dữ liệu mẫu và tài khoản dùng thử
npm run dev          # API chạy tại http://localhost:3000/api/v1
```

Các biến chính trong `.env`:

| Biến | Ý nghĩa |
|---|---|
| `DATABASE_URL` | Chuỗi kết nối PostgreSQL |
| `JWT_SECRET` | Khóa ký token, đặt một chuỗi ngẫu nhiên dài |
| `SMTP_HOST`, `SMTP_USER`, `SMTP_PASS` | Tài khoản Gmail gửi mã OTP. Để trống `SMTP_HOST` thì mã OTP được in ra terminal |
| `FIREBASE_SERVICE_ACCOUNT` | File khóa Firebase để gửi thông báo đẩy. Để trống thì không gửi |
| `GOOGLE_CLIENT_IDS` | Web client ID cho đăng nhập Google |
| `AUTH_DEV_BYPASS` | Chỉ bật khi dev |

Khi triển khai lên server thật, đặt `NODE_ENV=production` và `ADMIN_PASSWORD` trong `.env`, rồi chạy `npm run create-admin` để tạo tài khoản quản trị. Xem thêm [Roomie_backend/README.md](Roomie_backend/README.md).

### 2. Web quản trị

```bash
cd Roomie_admin
npm install
npm run dev          # mở http://localhost:5173/admin/
```

Backend phải đang chạy ở cổng 3000. Muốn backend tự phục vụ web quản trị thì chạy `npm run build`, sau đó mở `http://localhost:3000/admin/`.

### 3. Ứng dụng Android

1. Mở thư mục gốc `Roomie_APP` bằng Android Studio và chờ Gradle đồng bộ.
2. Chạy module `app` trên máy ảo. Máy ảo mặc định gọi API ở `http://10.0.2.2:3000/api/v1/`.
3. Nếu chạy trên điện thoại thật, điện thoại và máy tính phải cùng mạng. Thêm vào `local.properties`:

```properties
roomie.debugApiBaseUrl=http://<IP máy tính>:3000/api/v1/
# Đăng nhập Google, giống GOOGLE_CLIENT_IDS của backend
roomie.googleWebClientId=<Web client ID>
```

## Tài khoản dùng thử

Sau khi chạy `npm run seed`:

| Email | Mật khẩu | Vai trò |
|---|---|---|
| `admin@roomie.test` | `Roomie@123` | Quản trị viên (chỉ khi `NODE_ENV` khác `production`) |
| `ngocanh@roomie.test` | `Roomie@123` | Người dùng |
| `mailinh@roomie.test` | `Roomie@123` | Người dùng |

## Tổng quan API

Mọi đường dẫn bắt đầu bằng `/api/v1`. Request cần đăng nhập gửi header `Authorization: Bearer <accessToken>`.

| Nhóm | Đường dẫn chính |
|---|---|
| Xác thực | `/auth/register`, `/auth/register/verify`, `/auth/login`, `/auth/google`, `/auth/refresh`, `/auth/logout`, `/auth/password/*` |
| Hồ sơ | `/me/profile`, `/me/avatar`, `/me/password` |
| Thông báo | `/notifications`, `/notifications/unread-count`, `/notifications/read-all`, `/me/device-tokens` |
| Bài test | `/questionnaire/current`, `/me/lifestyle-test`, `/me/lifestyle-answers` |
| Tìm phòng | `/room-posts/search`, `/room-posts/map`, `/landmarks/suggest`, `/places/suggest` |
| Chi tiết phòng | `/room-posts/:postId`, `/room-posts/:postId/compatibility`, `/room-posts/:postId/reviews`, `/room-posts/:postId/price-history` |
| Phòng đã lưu | `/saved-posts` |
| Bài đăng của tôi | `/me/room-posts`, `/me/room-posts/:postId/images`, `/me/room-posts/:postId/videos`, `/me/room-posts/:postId/renew` |
| Báo cáo | `/reports`, `/me/reports` |
| Quản trị | `/admin/dashboard`, `/admin/room-posts`, `/admin/reports`, `/admin/users`, `/admin/amenities`, `/admin/questionnaire/*` |

Lỗi trả về theo dạng `{ "error": { "code", "message", "details" } }`.

