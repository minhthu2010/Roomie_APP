const crypto = require('crypto');
const db = require('../../db');
const AppError = require('../../common/AppError');
const { saveImages, removeUploadedFiles } = require('../../common/upload');

const MAX_ATTACHMENTS = 3;
const OPEN_REPORT_INDEX = 'uq_reports_open_per_reporter_post';

const REPORT_SELECT = `
  SELECT r.report_id, r.post_id, rp.title AS post_title, r.reason_code, r.description, r.status,
         r.created_at, r.reviewed_at,
         COALESCE((SELECT json_agg(a.file_url ORDER BY a.display_order)
                     FROM report_attachments a WHERE a.report_id = r.report_id), '[]'::json) AS attachment_urls
    FROM reports r
    LEFT JOIN room_posts rp ON rp.post_id = r.post_id`;

function toReport(r) {
  return {
    reportId: r.report_id,
    postId: r.post_id,
    postTitle: r.post_title,
    reasonCode: r.reason_code,
    description: r.description,
    status: r.status,
    attachmentUrls: r.attachment_urls,
    createdAt: r.created_at,
    reviewedAt: r.reviewed_at,
  };
}

function alreadyReported() {
  return new AppError(409, 'ALREADY_REPORTED', 'Bạn đã báo cáo bài này, chúng tôi đang xem xét');
}

// Bài báo cáo được: chưa xóa, đã duyệt, không phải của mình, mình chưa có báo cáo đang mở. Trả về owner_id.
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
      WHERE reporter_id = $1 AND post_id = $2 AND status IN ('submitted', 'under_review')`, [reporterId, postId]);
  if (open.length) throw alreadyReported();
  return post.owner_id;
}

// POST /reports
async function createReport(reporterId, { postId, reasonCode, description }, files) {
  // Kiểm tra trước khi ghi file: báo cáo không hợp lệ thì không ghi gì lên đĩa
  await checkReportable(postId, reporterId);

  // Tạo mã trước để biết thư mục lưu ảnh. Ghi file trước, DB sau; DB lỗi thì xóa các file vừa ghi.
  const reportId = crypto.randomUUID();
  const urls = files.length ? await saveImages(files, `reports/${reportId}`) : [];
  try {
    return await db.withTransaction(async (c) => {
      // Khóa bài rồi kiểm tra lại: hai request cùng lúc thì request sau nhận 409
      const ownerId = await checkReportable(postId, reporterId, c, true);
      await c.query(
        `INSERT INTO reports (report_id, reporter_id, post_id, reported_user_id, reason_code, description)
         VALUES ($1, $2, $3, $4, $5, $6)`,
        [reportId, reporterId, postId, ownerId, reasonCode, description ?? null]);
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
