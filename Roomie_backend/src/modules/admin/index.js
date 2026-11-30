const router = require('express').Router();
const { ok } = require('../../common/response');
const db = require('../../db');
const { requireAuth, requireAdmin } = require('../../middleware/auth');

// C: API cho web admin (bộ câu hỏi, trường học / địa điểm, tiện ích, FAQ)
router.use(require('./public.routes'));   // FAQ đã đăng cho app, không cần đăng nhập

router.use('/admin', requireAuth, requireAdmin);

// Web admin gọi sau khi đăng nhập để chắc chắn tài khoản có quyền admin
router.get('/admin/me', async (req, res) => {
  const { rows } = await db.query(
    `SELECT user_id, email, COALESCE(display_name, full_name) AS display_name FROM users WHERE user_id = $1`,
    [req.user.userId]);
  const u = rows[0];
  ok(res, { userId: u.user_id, email: u.email, displayName: u.display_name, roles: req.user.roles });
});

router.use(require('./dashboard.routes'));
router.use(require('./questionnaire.routes'));
router.use(require('./catalog.routes'));
module.exports = router;
