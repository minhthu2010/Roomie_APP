// npm run create-admin: tạo (hoặc cập nhật) tài khoản quản trị từ ADMIN_EMAIL / ADMIN_PASSWORD trong .env.
// Dùng khi cài server mới: chạy sau `npm run migrate`. Chạy lại nhiều lần không sao:
// tài khoản đã có thì chỉ đặt lại mật khẩu theo .env và cấp quyền admin.
const bcrypt = require('bcryptjs');
const { pool, withTransaction } = require('../src/db');

// Mail nhóm là admin mặc định; chỉ mật khẩu phải đặt trong .env 
const DEFAULT_ADMIN_EMAIL = 'roomieandroidapp@gmail.com';
const email = (process.env.ADMIN_EMAIL || DEFAULT_ADMIN_EMAIL).trim().toLowerCase();
const password = process.env.ADMIN_PASSWORD || '';

function fail(message) {
  console.error(message);
  process.exit(1);
}

if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) fail('Chưa đặt ADMIN_EMAIL hợp lệ trong .env');
// Cùng quy tắc mật khẩu với lúc đăng ký (src/modules/accounts/schemas.js)
if (password.length < 8 || password.length > 72 || !/[a-z]/.test(password)
    || !/[A-Z]/.test(password) || !/\d/.test(password)) {
  fail('ADMIN_PASSWORD trong .env cần 8–72 ký tự, có chữ hoa, chữ thường và chữ số');
}

(async () => {
  const hash = await bcrypt.hash(password, 10);
  const created = await withTransaction(async (c) => {
    const { rows: [existing] } = await c.query(
      'SELECT user_id FROM users WHERE LOWER(email) = $1 AND deleted_at IS NULL', [email]);

    let userId;
    if (existing) {
      userId = existing.user_id;
      // Mở khóa nếu lỡ bị khóa, coi như đã xác thực email để đăng nhập được ngay
      await c.query(
        `UPDATE users SET password_hash = $2, account_status = 'active',
                email_verified_at = COALESCE(email_verified_at, NOW()), updated_at = NOW()
          WHERE user_id = $1`, [userId, hash]);
    } else {
      const { rows: [row] } = await c.query(
        `INSERT INTO users (email, password_hash, full_name, display_name, email_verified_at)
         VALUES ($1, $2, 'Quản trị Roomie', 'Admin', NOW()) RETURNING user_id`, [email, hash]);
      userId = row.user_id;
    }

    await c.query('INSERT INTO user_profiles (user_id) VALUES ($1) ON CONFLICT DO NOTHING', [userId]);
    await c.query('INSERT INTO user_settings (user_id) VALUES ($1) ON CONFLICT DO NOTHING', [userId]);
    await c.query(
      `INSERT INTO user_roles (user_id, role_id)
       SELECT $1, role_id FROM roles WHERE role_code IN ('user', 'admin') ON CONFLICT DO NOTHING`, [userId]);
    return !existing;
  });

  console.log(created
    ? `Đã tạo tài khoản quản trị ${email}`
    : `Đã cập nhật mật khẩu và quyền quản trị cho ${email}`);
  await pool.end();
})().catch((err) => {
  console.error(err);
  process.exit(1);
});
