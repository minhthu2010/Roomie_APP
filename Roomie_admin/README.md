# Roomie Admin

Web quản trị cho app Roomie (React + Vite). Dùng chung API và tài khoản với app; chỉ tài khoản có vai trò `admin` mới đăng nhập được.

## Chạy khi đang code

Cần backend chạy ở cổng 3000 trước (`npm run dev` trong `Roomie_backend`).

```bash
cd Roomie_admin
npm install      # lần đầu
npm run dev      # mở http://localhost:5173/admin/
```

Sửa code là trang tự cập nhật. API được chuyển tiếp sang backend (xem `vite.config.js`).

## Chạy cùng backend (giống khi deploy)

```bash
cd Roomie_admin
npm run build    # tạo thư mục dist/
```

Backend thấy `Roomie_admin/dist` thì tự phục vụ web admin ở `http://<máy chủ>:3000/admin/`.
Không cần máy chủ riêng. Mỗi lần sửa web admin thì build lại.

## Cấu trúc

| Thư mục | Nội dung |
|---|---|
| `src/api.js` | Gọi API, tự đổi token khi hết hạn |
| `src/auth.jsx` | Đăng nhập / đăng xuất |
| `src/components/Layout.jsx` | Khung trang và menu bên trái |
| `src/components/ui.jsx` | Hộp thoại, xác nhận, thông báo, ô nhập |
| `src/pages/` | Mỗi trang một file |

## Thêm trang mới

1. Tạo `src/pages/TenTrang.jsx`.
2. Thêm route trong `src/App.jsx`.
3. Thêm mục menu trong `MENU` ở `src/components/Layout.jsx` (bỏ `soon: true` nếu đang là "Sắp có").
4. API admin đặt dưới `/api/v1/admin/...`, có `requireAuth` + `requireAdmin` (xem `Roomie_backend/src/modules/admin`).

## Các trang

| Trang | API |
|---|---|
| Tổng quan | `/admin/dashboard?days=7\|30\|90` |
| Bộ câu hỏi lối sống | `/admin/questionnaire/...` |
| Tiện ích phòng | `/admin/amenities` |
| Duyệt bài đăng | `/admin/room-posts...` (`Roomie_backend/src/modules/posts/admin.routes.js`) |
| Báo cáo vi phạm | `/admin/reports...`, `/admin/room-posts/:postId/restore` (`Roomie_backend/src/modules/posts/admin.routes.js`) |
| Người dùng | Sắp có |
