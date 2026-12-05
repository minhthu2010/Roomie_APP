const db = require('../../db');
const AppError = require('../../common/AppError');
const { notify } = require('../../common/notify');
const { logAction } = require('../admin/audit');
const { isStale, logModeration, notifyOwner } = require('./admin.service');

// B: admin xử lý báo cáo bài đăng và báo cáo đánh giá (B5, review_id khác NULL)
// (web admin: Roomie_admin/src/pages/Reports.jsx, ReportDetail.jsx)
const OPEN = `('submitted', 'under_review')`;
const EXCERPT_LENGTH = 120;

// Bài có thể đã bị xóa mềm (vẫn còn dòng) hoặc post_id = NULL: khi đó chủ bài lấy theo reported_user_id
// (chỉ với báo cáo bài; báo cáo đánh giá thì reported_user_id là người viết đánh giá)
const FROM = `
  FROM reports r
  JOIN users ru ON ru.user_id = r.reporter_id
  LEFT JOIN room_posts rp ON rp.post_id = r.post_id
  LEFT JOIN users ou ON ou.user_id = COALESCE(rp.owner_id, CASE WHEN r.review_id IS NULL THEN r.reported_user_id END)
  LEFT JOIN post_reviews rv ON rv.review_id = r.review_id
  LEFT JOIN users vu ON vu.user_id = rv.reviewer_id`;

// Báo cáo khác đang mở về cùng đối tượng: cùng đánh giá, hoặc cùng bài (chỉ báo cáo bài)
const SAME_TARGET = `
  CASE WHEN r.review_id IS NOT NULL THEN o.review_id = r.review_id
       ELSE o.post_id = r.post_id AND o.review_id IS NULL END`;

const COLUMNS = `
  r.*, rp.title, rp.moderation_status, rp.listing_status, rp.deleted_at, rp.address_text, rp.monthly_rent,
  rp.rejection_reason, rp.first_published_at,
  (SELECT image_url FROM post_images pi WHERE pi.post_id = rp.post_id
    ORDER BY is_cover DESC, display_order LIMIT 1) AS cover_image_url,
  ru.email AS reporter_email, COALESCE(ru.display_name, ru.full_name) AS reporter_name,
  ou.user_id AS owner_user_id, ou.email AS owner_email, COALESCE(ou.display_name, ou.full_name) AS owner_name,
  rv.rating AS review_rating, rv.comment AS review_comment, rv.is_hidden AS review_is_hidden,
  rv.deleted_at AS review_deleted_at, rv.created_at AS review_created_at,
  vu.user_id AS review_author_id, vu.email AS review_author_email,
  COALESCE(vu.display_name, vu.full_name) AS review_author_name`;

function toPost(r) {
  if (!r.post_id) return null;
  return {
    postId: r.post_id,
    title: r.title,
    coverImageUrl: r.cover_image_url,
    moderationStatus: r.moderation_status,
    listingStatus: r.listing_status,
    isResubmission: r.first_published_at !== null,
    isDeleted: r.deleted_at !== null,
  };
}

// B5: đánh giá bị báo cáo (null với báo cáo bài)
function toReview(r, full = false) {
  if (!r.review_id) return null;
  return {
    reviewId: r.review_id,
    rating: r.review_rating,
    comment: full ? r.review_comment : excerpt(r.review_comment),
    isHidden: r.review_is_hidden === true,
    isDeleted: r.review_deleted_at !== null,
    createdAt: r.review_created_at,
    reviewer: r.review_author_id
      ? { userId: r.review_author_id, displayName: r.review_author_name, email: r.review_author_email } : null,
  };
}

function toPeople(r) {
  return {
    reporter: { userId: r.reporter_id, displayName: r.reporter_name, email: r.reporter_email },
    owner: r.owner_user_id ? { userId: r.owner_user_id, displayName: r.owner_name, email: r.owner_email } : null,
  };
}

function excerpt(text) {
  const chars = Array.from(text || ''); // theo ký tự, không cắt đôi emoji
  return chars.length > EXCERPT_LENGTH ? `${chars.slice(0, EXCERPT_LENGTH).join('')}…` : text;
}

// GET /admin/reports: báo cáo chưa đóng xếp cũ nhất lên đầu, còn lại xếp mới cập nhật lên đầu
async function listReports({ status, reasonCode, q, postId, target }, { limit, offset }) {
  const params = [];
  const conds = ['TRUE'];
  const add = (value, cond) => { params.push(value); conds.push(cond(`$${params.length}`)); };
  if (status === 'open') conds.push(`r.status IN ${OPEN}`);
  else if (status !== 'all') add(status, (p) => `r.status = ${p}`);
  if (reasonCode) add(reasonCode, (p) => `r.reason_code = ${p}`);
  if (postId) add(postId, (p) => `r.post_id = ${p}`);
  if (target === 'post') conds.push('r.review_id IS NULL');
  else if (target === 'review') conds.push('r.review_id IS NOT NULL');
  if (q) {
    // Tìm không dấu; % và _ người dùng gõ được hiểu là ký tự thường
    add(q.replace(/[\\%_]/g, '\\$&'), (p) =>
      `immutable_unaccent(concat_ws(' | ', rp.title, ru.display_name, ru.full_name, ru.email,
                                    ou.display_name, ou.full_name, ou.email,
                                    vu.display_name, vu.full_name, vu.email))
         ILIKE '%' || immutable_unaccent(${p}) || '%'`);
  }
  const from = `${FROM} WHERE ${conds.join(' AND ')}`;
  const oldestFirst = ['open', 'submitted', 'under_review'].includes(status);

  const [{ rows }, { rows: [{ total }] }] = await Promise.all([
    db.query(
      `SELECT ${COLUMNS},
              (SELECT COUNT(*)::int FROM report_attachments a WHERE a.report_id = r.report_id) AS attachment_count,
              (SELECT COUNT(*)::int FROM reports o WHERE ${SAME_TARGET} AND o.status IN ${OPEN}) AS open_on_target
         ${from}
        ORDER BY ${oldestFirst ? 'r.created_at' : 'r.updated_at DESC'}, r.report_id
        LIMIT $${params.length + 1} OFFSET $${params.length + 2}`, [...params, limit, offset]),
    db.query(`SELECT COUNT(*)::int AS total ${from}`, params),
  ]);

  const items = rows.map((r) => ({
    reportId: r.report_id,
    reasonCode: r.reason_code,
    description: excerpt(r.description),
    status: r.status,
    createdAt: r.created_at,
    updatedAt: r.updated_at,
    attachmentCount: r.attachment_count,
    targetType: r.review_id ? 'review' : 'post',
    post: toPost(r),
    review: toReview(r),
    ...toPeople(r),
    // Số báo cáo đang mở về cùng bài (báo cáo bài) hoặc cùng đánh giá (báo cáo đánh giá)
    openReportsOnPost: r.open_on_target,
  }));
  return { items, total };
}

// GET /admin/reports/:reportId
async function getReport(reportId, client = db) {
  const { rows: [r] } = await client.query(
    `SELECT ${COLUMNS}, COALESCE(au.display_name, au.full_name, au.email) AS reviewer_name
       ${FROM} LEFT JOIN users au ON au.user_id = r.reviewed_by
      WHERE r.report_id = $1`, [reportId]);
  if (!r) throw AppError.notFound('Không tìm thấy báo cáo');

  // Chạy lần lượt vì client có thể là client của transaction
  const { rows: attachments } = await client.query(
    'SELECT file_url, display_order FROM report_attachments WHERE report_id = $1 ORDER BY display_order', [reportId]);
  const { rows: others } = await client.query(
    `SELECT o.report_id, o.reason_code, o.status, o.created_at, COALESCE(u.display_name, u.full_name) AS reporter_name
       FROM reports o JOIN users u ON u.user_id = o.reporter_id
      WHERE o.report_id <> $1
        AND CASE WHEN $2::uuid IS NOT NULL THEN o.review_id = $2::uuid
                 ELSE o.post_id = $3 AND o.review_id IS NULL END
      ORDER BY o.created_at DESC, o.report_id`, [reportId, r.review_id, r.post_id]);

  const post = toPost(r);
  return {
    reportId: r.report_id,
    reasonCode: r.reason_code,
    description: r.description,
    status: r.status,
    createdAt: r.created_at,
    updatedAt: r.updated_at,
    targetType: r.review_id ? 'review' : 'post',
    review: toReview(r, true),
    resolutionNote: r.resolution_note,
    reviewedBy: r.reviewed_by ? { userId: r.reviewed_by, displayName: r.reviewer_name } : null,
    reviewedAt: r.reviewed_at,
    attachments: attachments.map((a) => ({ fileUrl: a.file_url, displayOrder: a.display_order })),
    post: post && {
      ...post, addressText: r.address_text, monthlyRent: r.monthly_rent, rejectionReason: r.rejection_reason,
    },
    ...toPeople(r),
    otherReports: others.map((o) => ({
      reportId: o.report_id, reasonCode: o.reason_code, status: o.status, createdAt: o.created_at,
      reporter: { displayName: o.reporter_name },
    })),
  };
}

// B5: báo người viết khi đánh giá bị ẩn. Không kèm resolutionNote (ghi chú nội bộ).
async function notifyReviewHidden({ reviewer, reviewId }, postId, postTitle) {
  if (!reviewer) return;
  try {
    await notify(reviewer.userId, 'system', 'Đánh giá của bạn đã bị ẩn',
      `Đánh giá của bạn trên bài "${postTitle || ''}" đã bị ẩn do vi phạm quy định.`, { postId, reviewId });
  } catch (err) {
    console.error('Gửi thông báo ẩn đánh giá thất bại:', err.message);
  }
}

// Câu chung, không kèm resolutionNote: ghi chú xử lý là nội bộ
async function notifyReporter({ report_id: reportId, reporter_id: reporterId, post_id: postId }, status, postTitle,
  isReview = false) {
  const where = postTitle ? ` "${postTitle}"` : '';
  const about = isReview ? ` về một đánh giá trong bài${where}` : (postTitle ? ` về${where}` : '');
  try {
    await notify(reporterId, 'report_update',
      status === 'resolved' ? 'Báo cáo của bạn đã được xử lý' : 'Báo cáo của bạn đã được xem xét',
      status === 'resolved'
        ? `Roomie đã xử lý báo cáo${about}. Cảm ơn bạn đã giúp cộng đồng an toàn hơn.`
        : `Roomie đã xem xét báo cáo${about}. Cảm ơn bạn đã gửi thông tin.`,
      { reportId, postId });
  } catch (err) {
    console.error('Gửi thông báo báo cáo thất bại:', err.message);
  }
}

/**
 * PATCH /admin/reports/:reportId
 * Thứ tự khóa: bài trước, báo cáo sau (POST /reports cũng khóa bài trước), nên báo cáo gửi đúng lúc bài bị ẩn
 * hoặc được đóng kèm, hoặc nhận 404 vì bài không còn 'approved'.
 */
async function updateReport(reportId, adminId,
  { status, resolutionNote = null, hidePost, hideReview = false, expectedUpdatedAt }) {
  const { report, closed } = await db.withTransaction(async (c) => {
    const { rows: [target] } = await c.query('SELECT post_id, review_id FROM reports WHERE report_id = $1', [reportId]);
    if (!target) throw AppError.notFound('Không tìm thấy báo cáo');
    // B5: báo cáo đánh giá chỉ ẩn đánh giá; báo cáo bài chỉ ẩn bài
    if (hidePost && target.review_id) {
      throw AppError.validation([{ field: 'hidePost', message: 'Báo cáo đánh giá: hãy ẩn đánh giá thay vì ẩn bài' }]);
    }
    if (hideReview && !target.review_id) {
      throw AppError.validation([{ field: 'hideReview', message: 'Báo cáo này không phải báo cáo đánh giá' }]);
    }
    let post = null;
    if (hidePost && target.post_id) {
      ({ rows: [post] } = await c.query(
        'SELECT post_id, title, moderation_status, deleted_at FROM room_posts WHERE post_id = $1 FOR UPDATE',
        [target.post_id]));
    }
    // Khóa đánh giá trước báo cáo: POST /reports khóa bài rồi đánh giá, nên báo cáo gửi đúng lúc đánh giá bị ẩn
    // hoặc được đóng kèm, hoặc nhận 409 vì đánh giá đã bị ẩn. Đánh giá đã bị người viết xóa vẫn ẩn được
    // (để người đó không viết lại được trên bài này).
    let review = null;
    if (hideReview) {
      ({ rows: [review] } = await c.query(
        'SELECT review_id, post_id, rating, comment, is_hidden FROM post_reviews WHERE review_id = $1 FOR UPDATE',
        [target.review_id]));
    }

    const { rows: [r] } = await c.query(
      'SELECT report_id, reporter_id, post_id, status, updated_at FROM reports WHERE report_id = $1 FOR UPDATE',
      [reportId]);
    if (r.status === 'resolved' || r.status === 'rejected') {
      throw new AppError(409, 'REPORT_CLOSED', 'Báo cáo đã được xử lý');
    }
    if (isStale(expectedUpdatedAt, r.updated_at)) {
      throw new AppError(409, 'REPORT_CHANGED', 'Báo cáo vừa được cập nhật, vui lòng tải lại');
    }
    if (status === r.status) {
      throw new AppError(409, 'INVALID_TRANSITION', 'Báo cáo đang được xem xét');
    }
    if (hidePost && (!post || post.deleted_at || !['approved', 'pending'].includes(post.moderation_status))) {
      throw new AppError(409, 'POST_NOT_HIDEABLE', 'Bài đã bị ẩn, bị từ chối hoặc đã xóa nên không thể ẩn');
    }
    if (hideReview && (!review || review.is_hidden)) {
      throw new AppError(409, 'REVIEW_NOT_HIDEABLE', 'Đánh giá đã bị ẩn hoặc không còn tồn tại');
    }

    const closing = status !== 'under_review';
    await c.query(
      `UPDATE reports
          SET status = $2, resolution_note = COALESCE($3, resolution_note),
              reviewed_by = CASE WHEN $4::boolean THEN $5::uuid ELSE reviewed_by END,
              reviewed_at = CASE WHEN $4::boolean THEN NOW() ELSE reviewed_at END
        WHERE report_id = $1`, [reportId, status, resolutionNote, closing, adminId]);
    const closedRows = closing ? [r] : [];

    if (hidePost) {
      await c.query(
        `UPDATE room_posts
            SET moderation_status = 'rejected', rejection_reason = $2, reviewed_by = $3, reviewed_at = NOW()
          WHERE post_id = $1`, [post.post_id, resolutionNote, adminId]);
      await logModeration(c, post.post_id, adminId, 'hidden_by_admin', resolutionNote);
      // Bài đã ẩn: đóng luôn các báo cáo bài đang mở khác (báo cáo đánh giá trong bài để admin xử lý riêng)
      const { rows: others } = await c.query(
        `UPDATE reports SET status = 'resolved', resolution_note = $3, reviewed_by = $4, reviewed_at = NOW()
          WHERE post_id = $1 AND review_id IS NULL AND report_id <> $2 AND status IN ${OPEN}
          RETURNING report_id, reporter_id, post_id`, [post.post_id, reportId, resolutionNote, adminId]);
      closedRows.push(...others);
      await logAction(c, adminId, 'post_hide', 'room_post', post.post_id,
        { title: post.title, reason: resolutionNote, reportId });
    }
    if (hideReview) {
      await c.query('UPDATE post_reviews SET is_hidden = TRUE WHERE review_id = $1', [review.review_id]);
      // Đánh giá đã ẩn: đóng luôn các báo cáo đang mở khác của đánh giá này
      const { rows: others } = await c.query(
        `UPDATE reports SET status = 'resolved', resolution_note = $3, reviewed_by = $4, reviewed_at = NOW()
          WHERE review_id = $1 AND report_id <> $2 AND status IN ${OPEN}
          RETURNING report_id, reporter_id, post_id`, [review.review_id, reportId, resolutionNote, adminId]);
      closedRows.push(...others);
      await logAction(c, adminId, 'review_hide', 'post_review', review.review_id,
        { postId: review.post_id, rating: review.rating, comment: excerpt(review.comment), reason: resolutionNote, reportId });
    }
    await logAction(c, adminId, `report_${status}`, 'report', reportId, {
      postId: r.post_id, note: resolutionNote, alsoClosed: closedRows.slice(1).map((x) => x.report_id),
    });
    return { report: await getReport(reportId, c), closed: closedRows };
  });

  for (const row of closed) await notifyReporter(row, status, report.post?.title, Boolean(report.review));
  if (hideReview) await notifyReviewHidden(report.review, report.post?.postId, report.post?.title);
  if (hidePost) {
    await notifyOwner(report.owner.userId, 'Bài đăng bị ẩn do vi phạm',
      `"${report.post.title}": ${resolutionNote}`, report.post.postId);
  }
  return { ...report, alsoClosedCount: Math.max(0, closed.length - 1) };
}

module.exports = { listReports, getReport, updateReport };
