const router = require('express').Router();
const { z } = require('zod');
const validate = require('../../common/validate');
const { ok, getPaging, paged } = require('../../common/response');
const { requireAuth, requireAdmin } = require('../../middleware/auth');
const admin = require('./admin.service');

// B: admin duyệt bài đăng (web admin: Roomie_admin/src/pages/Posts.jsx, PostDetail.jsx).
// Router posts gắn trước module admin của C nên phải tự gắn requireAuth, requireAdmin.
router.use('/admin/room-posts', requireAuth, requireAdmin);

const postIdParams = z.object({ postId: z.guid('Mã bài đăng không hợp lệ') });
// updatedAt admin thấy khi mở bài; khác hiện tại thì 409 POST_CHANGED. Không gửi thì không kiểm tra.
const expectedUpdatedAt = z.iso.datetime({ offset: true, error: 'expectedUpdatedAt phải là thời gian dạng ISO' })
  .optional();

// ?moderationStatus=pending|approved|rejected|all&q=tiêu đề, địa chỉ, tên / email chủ bài
router.get('/admin/room-posts',
  validate({
    query: z.object({
      moderationStatus: z.enum(['pending', 'approved', 'rejected', 'all'], { error: 'Trạng thái không hợp lệ' })
        .default('pending'),
      q: z.string().trim().max(100, 'Từ khóa tối đa 100 ký tự').optional(),
      page: z.coerce.number().int().min(1).optional(),
      limit: z.coerce.number().int().min(1).max(50).optional(),
    }),
  }),
  async (req, res) => {
    const paging = getPaging(req.valid.query);
    const { items, total } = await admin.listPosts(req.valid.query, paging);
    paged(res, items, paging, total);
  });

router.get('/admin/room-posts/:postId', validate({ params: postIdParams }), async (req, res) => {
  ok(res, await admin.getPost(req.valid.params.postId));
});

// Body không bắt buộc (Express 5: không gửi body thì req.body là undefined)
router.post('/admin/room-posts/:postId/approve',
  validate({ params: postIdParams, body: z.object({ expectedUpdatedAt }).default({}) }),
  async (req, res) => {
    ok(res, await admin.approvePost(req.valid.params.postId, req.user.userId, req.valid.body));
  });

router.post('/admin/room-posts/:postId/reject',
  validate({
    params: postIdParams,
    body: z.object({
      reason: z.string({ error: 'Cần nhập lý do từ chối' }).trim()
        .min(5, 'Lý do từ chối cần ít nhất 5 ký tự').max(500, 'Lý do từ chối tối đa 500 ký tự'),
      expectedUpdatedAt,
    }, { error: 'Cần nhập lý do từ chối' }),
  }),
  async (req, res) => {
    ok(res, await admin.rejectPost(req.valid.params.postId, req.user.userId, req.valid.body));
  });

module.exports = router;
