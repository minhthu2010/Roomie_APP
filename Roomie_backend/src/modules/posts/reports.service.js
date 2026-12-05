const crypto = require('crypto');
const db = require('../../db');
const AppError = require('../../common/AppError');
const { saveImages, removeUploadedFiles } = require('../../common/upload');

const MAX_ATTACHMENTS = 3;
const OPEN_REPORT_INDEX = 'uq_reports_open_per_reporter_post';
const OPEN_REVIEW_REPORT_INDEX = 'uq_reports_open_per_reporter_review'; // B5

const REPORT_SELECT = `
  SELECT r.report_id, r.post_id, r.review_id, rp.title AS post_title, r.reason_code, r.description, r.status,
         r.created_at, r.reviewed_at,
         COALESCE((SELECT json_agg(a.file_url ORDER BY a.display_order)
                     FROM report_attachments a WHERE a.report_id = r.report_id), '[]'::json) AS attachment_urls
    FROM reports r
    LEFT JOIN room_posts rp ON rp.post_id = r.post_id`;

function toReport(r) {
  return {
    reportId: r.report_id,
    postId: r.post_id,
    reviewId: r.review_id, // B5: null = báo cáo bài
    postTitle: r.post_title,
    reasonCode: r.reason_code,
    description: r.description,
    status: r.status,
    attachmentUrls: r.attachment_urls,
    createdAt: r.created_at,
    reviewedAt: r.reviewed_at,
  };
}

function alreadyReported(isReview = false) {
  return new AppError(409, 'ALREADY_REPORTED', isReview
    ? 'Bạn đã báo cáo đánh giá này, chúng tôi đang xem xét'
    : 'Bạn đã báo cáo bài này, chúng tôi đang xem xét');
}

// Bài báo cáo được (báo cáo bài, không kèm reviewId): chưa xóa, đã duyệt, không phải của mình, mình chưa có báo cáo đang mở. Trả về owner_id.
async function checkReportable(postId, reporterId, client = db, forUpdate = false) {
  const { rows: [post] } = await client.query(
    `SELECT owner_id, moderation_status FROM room_posts
      WHERE post_id = $1 AND deleted_at IS NULL ${forUpdate ? 'FOR UPDATE' : ''}`, [postId]);
  if (post && post.owner_id === reporterId) {
    throw AppError.validation([{ field: 'postId', message: 'Bạn không thể báo cáo bài đăng của chính mình' }]);
  }
  // Bài chưa duyệt của người khác: như không tồn tại
  if (!post || post.moderation_status !== 'approved') throw AppError.notFound('Không tìm thấy bài đăng');

  const { rows: open } = await client.query(
    `SELECT 1 FROM reports
      WHERE reporter_id = $1 AND post_id = $2 AND review_id IS NULL
        AND status IN ('submitted', 'under_review')`, [reporterId, postId]);
  if (open.length) throw alreadyReported();
  return post.owner_id;
}

/**
 * B5: đánh giá báo cáo được: thuộc bài postId (bài đã duyệt, chưa xóa), chưa xóa, chưa bị ẩn, không phải của mình,
 * mình chưa có báo cáo đang mở về đánh giá này. Chủ bài được báo cáo đánh giá trên bài của mình.
 * Khóa bài trước, đánh giá sau (cùng thứ tự với admin ẩn đánh giá). Trả về người viết đánh giá.
 */
async function checkReviewReportable(postId, reviewId, reporterId, client = db, forUpdate = false) {
  const lock = forUpdate ? 'FOR UPDATE' : '';
  const { rows: [post] } = await client.query(
    `SELECT moderation_status FROM room_posts WHERE post_id = $1 AND deleted_at IS NULL ${lock}`, [postId]);
  if (!post || post.moderation_status !== 'approved') throw AppError.notFound('Không tìm thấy bài đăng');

  const { rows: [review] } = await client.query(
    `SELECT reviewer_id, is_hidden FROM post_reviews
      WHERE review_id = $1 AND post_id = $2 AND deleted_at IS NULL ${lock}`, [reviewId, postId]);
  if (!review) throw AppError.notFound('Không tìm thấy đánh giá');
  // Phải chặn ở đây: reports có CHECK reported_user_id <> reporter_id
  if (review.reviewer_id === reporterId) {
    throw AppError.badRequest('Bạn không thể báo cáo đánh giá của chính mình',
      [{ field: 'reviewId', message: 'Bạn không thể báo cáo đánh giá của chính mình' }]);
  }
  if (review.is_hidden) throw new AppError(409, 'REVIEW_HIDDEN', 'Đánh giá này đã bị ẩn');

  const { rows: open } = await client.query(
    `SELECT 1 FROM reports
      WHERE reporter_id = $1 AND review_id = $2 AND status IN ('submitted', 'under_review')`, [reporterId, reviewId]);
  if (open.length) throw alreadyReported(true);
  return review.reviewer_id;
}

// Người bị báo cáo: chủ bài (báo cáo bài) hoặc người viết đánh giá (báo cáo đánh giá)
function checkTarget(postId, reviewId, reporterId, client, forUpdate) {
  return reviewId
    ? checkReviewReportable(postId, reviewId, reporterId, client, forUpdate)
    : checkReportable(postId, reporterId, client, forUpdate);
}

// POST /reports
async function createReport(reporterId, { postId, reviewId = null, reasonCode, description }, files) {
  // Kiểm tra trước khi ghi file: báo cáo không hợp lệ thì không ghi gì lên đĩa
  await checkTarget(postId, reviewId, reporterId);

  // Tạo mã trước để biết thư mục lưu ảnh. Ghi file trước, DB sau; DB lỗi thì xóa các file vừa ghi.
  const reportId = crypto.randomUUID();
  const urls = files.length ? await saveImages(files, `reports/${reportId}`) : [];
  try {
    return await db.withTransaction(async (c) => {
      // Khóa bài rồi kiểm tra lại: hai request cùng lúc thì request sau nhận 409
      const reportedUserId = await checkTarget(postId, reviewId, reporterId, c, true);
      await c.query(
        `INSERT INTO reports (report_id, reporter_id, post_id, review_id, reported_user_id, reason_code, description)
         VALUES ($1, $2, $3, $4, $5, $6, $7)`,
        [reportId, reporterId, postId, reviewId, reportedUserId, reasonCode, description ?? null]);
      if (urls.length) {
        await c.query(
          `INSERT INTO report_attachments (report_id, file_url, display_order)
           SELECT $1, u.url, u.n FROM unnest($2::text[]) WITH ORDINALITY AS u(url, n)`, [reportId, urls]);
      }
      const { rows } = await c.query(`${REPORT_SELECT} WHERE r.report_id = $1`, [reportId]);
      return toReport(rows[0]);
    });
  } catch (err) {
    await removeUploadedFiles(urls);
    if (err.code === '23505' && err.constraint === OPEN_REPORT_INDEX) throw alreadyReported();
    if (err.code === '23505' && err.constraint === OPEN_REVIEW_REPORT_INDEX) throw alreadyReported(true);
    throw err;
  }
}

// GET /me/reports: mới nhất lên đầu
async function listMyReports(reporterId, { limit, offset }) {
  const [{ rows }, { rows: [{ total }] }] = await Promise.all([
    db.query(
      `${REPORT_SELECT} WHERE r.reporter_id = $1
        ORDER BY r.created_at DESC, r.report_id LIMIT $2 OFFSET $3`, [reporterId, limit, offset]),
    db.query('SELECT COUNT(*)::int AS total FROM reports WHERE reporter_id = $1', [reporterId]),
  ]);
  return { items: rows.map(toReport), total };
}

module.exports = { createReport, listMyReports, MAX_ATTACHMENTS };
