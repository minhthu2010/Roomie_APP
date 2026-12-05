const router = require('express').Router();
const { z } = require('zod');
const validate = require('../../common/validate');
const { ok, getPaging } = require('../../common/response');
const { requireAuth } = require('../../middleware/auth');
const reviews = require('./reviews.service');

// B5: đánh giá bài đăng

const postIdParams = z.object({ postId: z.guid('Mã bài đăng không hợp lệ') });
const listQuery = z.object({
  page: z.coerce.number().int().min(1).optional(),
  limit: z.coerce.number().int().min(1).max(50).optional(),
});
const reviewBody = z.object({
  rating: z.number({ error: 'Vui lòng chọn số sao' }).int('Số sao từ 1 đến 5')
    .min(1, 'Số sao từ 1 đến 5').max(5, 'Số sao từ 1 đến 5'),
  comment: z.string({ error: 'Nhận xét không hợp lệ' }).trim().max(1000, 'Nhận xét tối đa 1000 ký tự')
    .transform((v) => (v === '' ? null : v)).nullable().optional()
    .transform((v) => v ?? null),
}, { error: 'Thiếu nội dung đánh giá' });

// Có đăng nhập thì biết isMine, và chủ bài xem được cả khi bài chưa duyệt (giống chi tiết phòng)
function optionalAuth(req, res, next) {
  if (req.get('Authorization') || req.get('X-Dev-User-Id')) return requireAuth(req, res, next);
  next();
}

// -> { data: [{ reviewId, rating, comment, reviewer, createdAt, updatedAt, isMine }],
//      meta: { page, limit, total, averageRating, ratingCount, distribution } }
router.get('/room-posts/:postId/reviews', optionalAuth,
  validate({ params: postIdParams, query: listQuery }), async (req, res) => {
    const viewerId = req.user ? req.user.userId : null;
    res.json(await reviews.listReviews(viewerId, req.valid.params.postId, getPaging(req.valid.query)));
  });

// Đánh giá của mình, kể cả khi bị ẩn (kèm isHidden); chưa có thì 404
router.get('/room-posts/:postId/reviews/me', requireAuth, validate({ params: postIdParams }), async (req, res) => {
  ok(res, await reviews.getMyReview(req.user.userId, req.valid.params.postId));
});

// Tạo mới (201) hoặc sửa (200)
router.put('/room-posts/:postId/reviews/me', requireAuth,
  validate({ params: postIdParams, body: reviewBody }), async (req, res) => {
    const { review, created } = await reviews.upsertMyReview(req.user.userId, req.valid.params.postId, req.valid.body);
    ok(res, review, created ? 201 : 200);
  });

router.delete('/room-posts/:postId/reviews/me', requireAuth, validate({ params: postIdParams }), async (req, res) => {
  await reviews.deleteMyReview(req.user.userId, req.valid.params.postId);
  res.status(204).end();
});

module.exports = router;
