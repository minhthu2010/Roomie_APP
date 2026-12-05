const router = require('express').Router();
const { z } = require('zod');
const validate = require('../../common/validate');
const { requireAuth } = require('../../middleware/auth');
const history = require('./priceHistory.service');

// B4: lịch sử giá. Trả { data: [{ monthlyRent, effectiveFrom }], meta: { changePercent, direction } }.

const postIdParams = z.object({ postId: z.guid('Mã bài đăng không hợp lệ') });
const monthsQuery = z.object({
  months: z.coerce.number().int().min(1, 'months từ 1 đến 24').max(24, 'months từ 1 đến 24')
    .default(history.DEFAULT_MONTHS),
});

// Có đăng nhập thì chủ bài xem được cả khi bài chưa duyệt (giống chi tiết phòng của discovery)
function optionalAuth(req, res, next) {
  if (req.get('Authorization') || req.get('X-Dev-User-Id')) return requireAuth(req, res, next);
  next();
}

router.get('/room-posts/:postId/price-history', optionalAuth,
  validate({ params: postIdParams, query: monthsQuery }), async (req, res) => {
    const viewerId = req.user ? req.user.userId : null;
    res.json(await history.getPublicHistory(viewerId, req.valid.params.postId, req.valid.query.months));
  });

router.get('/me/room-posts/:postId/price-history', requireAuth,
  validate({ params: postIdParams, query: monthsQuery }), async (req, res) => {
    res.json(await history.getMyHistory(req.user.userId, req.valid.params.postId, req.valid.query.months));
  });

module.exports = router;
