# Roomie API

## Cài đặt

```bash
npm install
cp .env.example .env      # rồi điền DATABASE_URL, JWT_SECRET, SMTP_..., ADMIN_PASSWORD...
npm run migrate           # tạo / cập nhật bảng; chạy lại mỗi khi có migration mới
```

### Máy của thành viên (dev)

```bash
npm run seed              # dữ liệu mẫu + tài khoản test (admin@roomie.test, ngocanh@roomie.test, mailinh@roomie.test)
npm run dev
```

`admin@roomie.test` chỉ có quyền quản trị khi `NODE_ENV` khác `production`.

### Server thật (VPS)

```bash
# .env: NODE_ENV=production, ADMIN_PASSWORD=<mật khẩu của nhóm>
# (ADMIN_EMAIL mặc định là mail nhóm roomieandroidapp@gmail.com)
npm run create-admin      # tạo tài khoản quản trị để đăng nhập trang web admin
npm start
```

- `npm run create-admin` chạy lại bao nhiêu lần cũng được: tài khoản đã có thì chỉ đặt lại mật khẩu theo `.env`.
  Quên mật khẩu admin thì sửa `ADMIN_PASSWORD` rồi chạy lại lệnh này.
- `npm run seed` trên server thật (tuỳ chọn, để có phòng mẫu) không cấp quyền quản trị cho `admin@roomie.test`.
- Mật khẩu admin không ghi trong repo; nhóm gửi riêng cho người cần.
