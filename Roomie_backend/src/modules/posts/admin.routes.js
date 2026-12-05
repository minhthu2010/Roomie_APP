const router = require('express').Router();
const { z } = require('zod');
const validate = require('../../common/validate');
const { ok, getPaging, paged } = require('../../common/response');
const { requireAuth, requireAdmin } = require('../../middleware/auth');
const admin = require('./admin.service');
const reports = require('./reports.admin.service');

// B: admin duyệt bài đăng và xử lý báo cáo (web admin: Posts.jsx, PostDetail.jsx, Reports.jsx, ReportDetail.jsx).
// Router posts gắn trước module admin của C nên phải tự gắn requireAuth, requireAdmin.
router.use(['/admin/room-posts', '/admin/reports'], requireAuth, requireAdmin);

const postIdParams = z.object({ postId: z.guid('Mã bài đăng không hợp lệ') });
// updatedAt admin thấy khi mở bài; khác hiện tại thì 409 POST_CHANGED. Không gửi thì không kiểm tra.
const expectedUpdatedAt = z.iso.datetime({ offset: true, error: 'expectedUpdatedAt phải là thời gian dạng ISO' })
  .optional();

// ?moderationStatus=pending|approved|rejected|all&postKind=roommate|landlord&q=tiêu đề, địa chỉ, tên / email chủ bài
router.get('/admin/room-posts',
  validate({
    query: z.object({
      moderationStatus: z.enum(['pending', 'approved', 'rejected', 'all'], { error: 'Trạng thái không hợp lệ' })
        .default('pending'),
      postKind: z.enum(['roommate', 'landlord'], { error: 'Loại bài không hợp lệ' }).optional(),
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

// Hiển thị lại bài bị ẩn do vi phạm (chỉ khi dòng lịch sử mới nhất là hidden_by_admin)
router.post('/admin/room-posts/:postId/restore',
  validate({ params: postIdParams, body: z.object({ expectedUpdatedAt }).default({}) }),
  async (req, res) => {
    ok(res, await admin.restorePost(req.valid.params.postId, req.user.userId, req.valid.body));
  });

// ---------- Bước 12: báo cáo bài đăng ----------

const reportIdParams = z.object({ reportId: z.guid('Mã báo cáo không hợp lệ') });

// ?status=open|submitted|under_review|resolved|rejected|all&reasonCode=&postId=&target=post|review
// &q=tiêu đề, người báo cáo, chủ bài, người viết đánh giá
router.get('/admin/reports',
  validate({
    query: z.object({
      status: z.enum(['open', 'submitted', 'under_review', 'resolved', 'rejected', 'all'],
        { error: 'Trạng thái không hợp lệ' }).default('open'),
      reasonCode: z.enum(['false_information', 'scam', 'inappropriate_content', 'duplicate', 'other'],
        { error: 'Lý do không hợp lệ' }).optional(),
      postId: z.guid('Mã bài đăng không hợp lệ').optional(),
      target: z.enum(['post', 'review'], { error: 'Loại báo cáo không hợp lệ' }).optional(), // B5
      q: z.string().trim().max(100, 'Từ khóa tối đa 100 ký tự').optional(),
      page: z.coerce.number().int().min(1).optional(),
      limit: z.coerce.number().int().min(1).max(50).optional(),
    }),
  }),
  async (req, res) => {
    const paging = getPaging(req.valid.query);
    const { items, total } = await reports.listReports(req.valid.query, paging);
    paged(res, items, paging, total);
  });

router.get('/admin/reports/:reportId', validate({ params: reportIdParams }), async (req, res) => {
  ok(res, await reports.getReport(req.valid.params.reportId));
});

// hidePost = true: ẩn luôn bài và đóng các báo cáo bài đang mở khác của bài; resolutionNote là lý do chủ bài thấy
// hideReview = true (B5, chỉ báo cáo đánh giá): đặt is_hidden cho đánh giá và đóng các báo cáo đang mở khác của nó
router.patch('/admin/reports/:reportId',
  validate({
    params: reportIdParams,
    body: z.object({
      status: z.enum(['under_review', 'resolved', 'rejected'], { error: 'Trạng thái không hợp lệ' }),
      resolutionNote: z.string({ error: 'Ghi chú không hợp lệ' }).trim().max(500, 'Ghi chú tối đa 500 ký tự')
        .transform((v) => v || undefined).optional(),
      hidePost: z.boolean({ error: 'hidePost phải là true hoặc false' }).default(false),
      hideReview: z.boolean({ error: 'hideReview phải là true hoặc false' }).default(false),
      expectedUpdatedAt,
    }, { error: 'Thiếu nội dung xử lý' })
      .refine((b) => !b.hidePost || b.status === 'resolved',
        { message: 'Chỉ ẩn bài khi báo cáo được xử lý', path: ['hidePost'] })
      .refine((b) => !b.hideReview || b.status === 'resolved',
        { message: 'Chỉ ẩn đánh giá khi báo cáo được xử lý', path: ['hideReview'] })
      .refine((b) => !(b.hidePost && b.hideReview),
        { message: 'Không thể vừa ẩn bài vừa ẩn đánh giá', path: ['hideReview'] })
      .refine((b) => !b.hidePost || (b.resolutionNote || '').length >= 5,
        { message: 'Lý do ẩn bài cần ít nhất 5 ký tự', path: ['resolutionNote'] }),
  }),
  async (req, res) => {
    ok(res, await reports.updateReport(req.valid.params.reportId, req.user.userId, req.valid.body));
  });

module.exports = router;
