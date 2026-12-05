const router = require('express').Router();
const { z } = require('zod');
const validate = require('../../common/validate');
const { ok, getPaging, paged } = require('../../common/response');
const { requireAuth } = require('../../middleware/auth');
const { uploadImages } = require('../../common/upload');
const reports = require('./reports.service');

// Multipart: mọi giá trị là chuỗi, req.body là undefined nếu request không phải multipart/JSON
const createReportBody = z.object({
  postId: z.guid('Mã bài đăng không hợp lệ'),
  // B5: có reviewId = báo cáo một đánh giá trong bài postId. Chuỗi rỗng (multipart) = không có.
  reviewId: z.string({ error: 'Mã đánh giá không hợp lệ' }).trim().transform((v) => v || undefined)
    .pipe(z.guid('Mã đánh giá không hợp lệ').optional()).optional(),
  reasonCode: z.enum(['false_information', 'scam', 'inappropriate_content', 'duplicate', 'other'],
    { error: 'Vui lòng chọn lý do báo cáo' }),
  description: z.string({ error: 'Mô tả không hợp lệ' }).trim().max(1000, 'Mô tả tối đa 1000 ký tự')
    .transform((v) => (v === '' ? null : v)).optional(),
}, { error: 'Thiếu nội dung báo cáo' })
  .refine((b) => b.reasonCode !== 'other' || Boolean(b.description),
    { message: 'Vui lòng mô tả lý do báo cáo', path: ['description'] });

const listQuery = z.object({
  page: z.coerce.number().int().min(1).optional(),
  limit: z.coerce.number().int().min(1).max(50).optional(),
});

// Báo cáo bài đăng hoặc đánh giá (multipart, field "images" 0..3 ảnh). validate đặt sau multer vì body có sau khi multer đọc xong.
router.post('/reports', requireAuth,
  uploadImages({ field: 'images', maxFiles: reports.MAX_ATTACHMENTS, required: false }),
  validate({ body: createReportBody }),
  async (req, res) => {
    ok(res, await reports.createReport(req.user.userId, req.valid.body, req.files), 201);
  });

router.get('/me/reports', requireAuth, validate({ query: listQuery }), async (req, res) => {
  const paging = getPaging(req.valid.query);
  const { items, total } = await reports.listMyReports(req.user.userId, paging);
  paged(res, items, paging, total);
});

module.exports = router;
