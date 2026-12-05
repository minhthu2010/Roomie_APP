// B5: đánh giá bài đăng (bảng post_reviews, migration 011).
// Điểm trung bình và danh sách chỉ tính đánh giá chưa xóa và chưa bị admin ẩn.
const db = require('../../db');
const AppError = require('../../common/AppError');
const { notify } = require('../../common/notify');
const { summarizeRatings } = require('./reviewSummary');

const ONE_PER_USER_INDEX = 'uq_post_reviews_one_per_user';
const VISIBLE = 'r.deleted_at IS NULL AND r.is_hidden = FALSE';

const REVIEW_SELECT = `
  SELECT r.review_id, r.post_id, r.reviewer_id, r.rating, r.comment, r.is_hidden, r.created_at, r.updated_at,
         COALESCE(u.display_name, u.full_name) AS reviewer_name, u.avatar_url AS reviewer_avatar_url
    FROM post_reviews r
    JOIN users u ON u.user_id = r.reviewer_id`;

function toReview(r, viewerId) {
  return {
    reviewId: r.review_id,
    rating: r.rating,
    comment: r.comment,
    reviewer: { displayName: r.reviewer_name, avatarUrl: r.reviewer_avatar_url },
    createdAt: r.created_at,
    updatedAt: r.updated_at,
    isMine: Boolean(viewerId) && r.reviewer_id === viewerId,
  };
}

// Đánh giá của chính mình: kèm isHidden (danh sách công khai không bao giờ có đánh giá bị ẩn)
function toMyReview(r) {
  return { ...toReview(r, r.reviewer_id), isHidden: r.is_hidden };
}

function hiddenReview() {
  return new AppError(409, 'REVIEW_HIDDEN', 'Đánh giá của bạn đã bị ẩn do vi phạm nên không thể sửa hoặc xóa');
}

// Tóm tắt sao của bài, dùng cho GET danh sách và getMyPost
async function getRatingSummary(postId, client = db) {
  const { rows } = await client.query(
    `SELECT r.rating, COUNT(*)::int AS count FROM post_reviews r
      WHERE r.post_id = $1 AND ${VISIBLE} GROUP BY r.rating`, [postId]);
  return summarizeRatings(rows);
}

async function loadPost(postId, client = db, forShare = false) {
  const { rows: [post] } = await client.query(
    `SELECT post_id, owner_id, title, moderation_status FROM room_posts
      WHERE post_id = $1 AND deleted_at IS NULL ${forShare ? 'FOR SHARE' : ''}`, [postId]);
  return post;
}

// Xem: cùng điều kiện với chi tiết phòng (discovery/room.service.js): bài chưa xóa và
// (đã duyệt hoặc người xem là chủ bài). Không thỏa thì 404.
async function requireViewablePost(postId, viewerId) {
  const post = await loadPost(postId);
  if (!post || (post.moderation_status !== 'approved' && post.owner_id !== viewerId)) {
    throw AppError.notFound('Không tìm thấy bài đăng');
  }
  return post;
}

// Viết / sửa / xóa: bài phải đang hiển thị (đã duyệt, chưa xóa); chủ bài không tự đánh giá (403).
// FOR SHARE: admin không đổi trạng thái bài giữa lúc kiểm tra và lúc ghi.
async function requireReviewablePost(client, postId, userId) {
  const post = await loadPost(postId, client, true);
  if (!post) throw AppError.notFound('Không tìm thấy bài đăng');
  if (post.owner_id === userId) throw AppError.forbidden('Bạn không thể đánh giá bài đăng của chính mình');
  if (post.moderation_status !== 'approved') throw AppError.notFound('Không tìm thấy bài đăng');
  return post;
}

// GET /room-posts/:postId/reviews: mới nhất lên đầu
async function listReviews(viewerId, postId, { page, limit, offset }) {
  await requireViewablePost(postId, viewerId);
  const [{ rows }, summary] = await Promise.all([
    db.query(
      `${REVIEW_SELECT} WHERE r.post_id = $1 AND ${VISIBLE}
        ORDER BY r.created_at DESC, r.review_id LIMIT $2 OFFSET $3`, [postId, limit, offset]),
    getRatingSummary(postId),
  ]);
  return {
    data: rows.map((r) => toReview(r, viewerId)),
    meta: { page, limit, total: summary.ratingCount, ...summary },
  };
}

// GET /room-posts/:postId/reviews/me: kể cả khi bị ẩn (kèm isHidden). Chưa có thì 404.
async function getMyReview(userId, postId) {
  await requireViewablePost(postId, userId);
  const { rows: [r] } = await db.query(
    `${REVIEW_SELECT} WHERE r.post_id = $1 AND r.reviewer_id = $2 AND r.deleted_at IS NULL`, [postId, userId]);
  if (!r) throw AppError.notFound('Bạn chưa đánh giá bài này');
  return toMyReview(r);
}

/**
 * PUT /room-posts/:postId/reviews/me: tạo mới hoặc sửa đánh giá của mình. Trả { review, created }.
 * Đánh giá bị ẩn: không sửa được; đã từng có đánh giá bị ẩn trên bài (kể cả đã xóa mềm) thì không tạo mới,
 * để nội dung vi phạm không quay lại bằng cách xóa rồi viết lại.
 */
async function upsertMyReview(userId, postId, { rating, comment }) {
  let result;
  try {
    result = await db.withTransaction(async (c) => {
      const post = await requireReviewablePost(c, postId, userId);
      const { rows: [existing] } = await c.query(
        `SELECT review_id, is_hidden FROM post_reviews
          WHERE post_id = $1 AND reviewer_id = $2 AND deleted_at IS NULL FOR UPDATE`, [postId, userId]);

      let reviewId;
      let created = false;
      let firstEver = false; // chưa từng có đánh giá nào trên bài (kể cả đã xóa mềm) -> mới báo chủ bài
      if (existing) {
        if (existing.is_hidden) throw hiddenReview();
        await c.query('UPDATE post_reviews SET rating = $2, comment = $3 WHERE review_id = $1',
          [existing.review_id, rating, comment]);
        reviewId = existing.review_id;
      } else {
        // Các đánh giá cũ (đều đã xóa mềm, vì không có đánh giá đang còn)
        const { rows: [past] } = await c.query(
          `SELECT COUNT(*)::int AS total, COUNT(*) FILTER (WHERE is_hidden)::int AS hidden
             FROM post_reviews WHERE post_id = $1 AND reviewer_id = $2`, [postId, userId]);
        if (past.hidden) throw hiddenReview();
        firstEver = past.total === 0;
        // Hai request tạo cùng lúc: request sau vướng unique index -> 409 bên dưới
        const { rows: [row] } = await c.query(
          `INSERT INTO post_reviews (post_id, reviewer_id, rating, comment)
           VALUES ($1, $2, $3, $4) RETURNING review_id`, [postId, userId, rating, comment]);
        reviewId = row.review_id;
        created = true;
      }
      const { rows: [r] } = await c.query(`${REVIEW_SELECT} WHERE r.review_id = $1`, [reviewId]);
      return { review: toMyReview(r), created, firstEver, post };
    });
  } catch (err) {
    if (err.code === '23505' && err.constraint === ONE_PER_USER_INDEX) {
      throw new AppError(409, 'REVIEW_EXISTS', 'Bạn vừa gửi đánh giá cho bài này, vui lòng tải lại');
    }
    throw err;
  }

  // Chỉ báo lần đầu người này đánh giá bài: sửa, hoặc xóa rồi viết lại, thì không gửi lại (tránh spam).
  // Gửi sau commit, lỗi không làm hỏng việc đánh giá.
  if (result.firstEver) await notifyOwnerNewReview(result.post, result.review);
  return { review: result.review, created: result.created };
}

// DELETE /room-posts/:postId/reviews/me: xóa mềm
async function deleteMyReview(userId, postId) {
  await db.withTransaction(async (c) => {
    await requireReviewablePost(c, postId, userId);
    const { rows: [existing] } = await c.query(
      `SELECT review_id, is_hidden FROM post_reviews
        WHERE post_id = $1 AND reviewer_id = $2 AND deleted_at IS NULL FOR UPDATE`, [postId, userId]);
    if (!existing) throw AppError.notFound('Bạn chưa đánh giá bài này');
    if (existing.is_hidden) throw hiddenReview();
    await c.query('UPDATE post_reviews SET deleted_at = NOW() WHERE review_id = $1', [existing.review_id]);
  });
}

// Loại post_activity: app mở MyPostDetailActivity theo loại này và postId trong payload
async function notifyOwnerNewReview(post, review) {
  try {
    const who = review.reviewer.displayName || 'Một người dùng';
    await notify(post.owner_id, 'post_activity', 'Bài của bạn có đánh giá mới',
      `${who} đã đánh giá ${review.rating}★ cho "${post.title}"`,
      { postId: post.post_id, reviewId: review.reviewId });
  } catch (err) {
    console.error('Gửi thông báo đánh giá thất bại:', err.message);
  }
}

module.exports = { listReviews, getMyReview, upsertMyReview, deleteMyReview, getRatingSummary };
