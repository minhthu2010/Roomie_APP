// B4: lịch sử giá phòng (bảng post_price_history, migration 010).
const db = require('../../db');
const AppError = require('../../common/AppError');
const { getOwnPostRow } = require('./posts.service');

const DEFAULT_MONTHS = 12;

// Gọi trong transaction duyệt bài (admin.service.js setApproved), sau khi UPDATE room_posts:
// thêm dòng khi bài chưa có lịch sử hoặc giá khác dòng mới nhất.
async function recordApprovedPrice(c, postId) {
  await c.query(
    `INSERT INTO post_price_history (post_id, monthly_rent)
     SELECT rp.post_id, rp.monthly_rent FROM room_posts rp
      WHERE rp.post_id = $1 AND rp.monthly_rent IS NOT NULL
        AND rp.monthly_rent IS DISTINCT FROM (
          SELECT h.monthly_rent FROM post_price_history h WHERE h.post_id = rp.post_id
           ORDER BY h.effective_from DESC, h.history_id DESC LIMIT 1)`, [postId]);
}

// Mốc giá trong months tháng gần nhất, cộng mốc gần nhất trước khoảng đó (giá đang áp dụng lúc
// khoảng bắt đầu), sắp theo thời gian tăng dần. months = null: toàn bộ (admin).
async function listPoints(postId, months, client = db) {
  const { rows } = await client.query(
    `WITH h AS (SELECT history_id, monthly_rent, effective_from FROM post_price_history WHERE post_id = $1),
          bounds AS (SELECT CASE WHEN $2::int IS NULL THEN NULL
                                 ELSE NOW() - make_interval(months => $2::int) END AS since)
     SELECT history_id, monthly_rent, effective_from FROM h, bounds
      WHERE bounds.since IS NULL OR h.effective_from >= bounds.since
     UNION ALL
     (SELECT history_id, monthly_rent, effective_from FROM h, bounds
       WHERE bounds.since IS NOT NULL AND h.effective_from < bounds.since
       ORDER BY effective_from DESC, history_id DESC LIMIT 1)
     ORDER BY effective_from, history_id`, [postId, months]);
  return rows.map((r) => ({ monthlyRent: Number(r.monthly_rent), effectiveFrom: r.effective_from }));
}

// So giá hiện tại (mốc cuối, giá đã duyệt) với giá đầu tiên trong khoảng
function summarize(points) {
  if (!points.length) return { changePercent: null, direction: 'same' };
  const first = points[0].monthlyRent;
  const last = points[points.length - 1].monthlyRent;
  const direction = last > first ? 'up' : last < first ? 'down' : 'same';
  const changePercent = first > 0 ? Math.round(((last - first) / first) * 1000) / 10 : null;
  return { changePercent, direction };
}

async function buildHistory(postId, months) {
  const data = await listPoints(postId, months);
  return { data, meta: summarize(data) };
}

// GET /room-posts/:postId/price-history: cùng điều kiện với chi tiết phòng (discovery/room.service.js):
// bài chưa xóa và (đã duyệt hoặc người xem là chủ bài). Không thỏa thì 404.
async function getPublicHistory(viewerId, postId, months = DEFAULT_MONTHS) {
  const { rows: [post] } = await db.query(
    'SELECT owner_id, moderation_status FROM room_posts WHERE post_id = $1 AND deleted_at IS NULL', [postId]);
  if (!post || (post.moderation_status !== 'approved' && post.owner_id !== viewerId)) {
    throw AppError.notFound('Không tìm thấy bài đăng');
  }
  return buildHistory(postId, months);
}

// GET /me/room-posts/:postId/price-history: chủ bài (không phải chủ -> 404)
async function getMyHistory(userId, postId, months = DEFAULT_MONTHS) {
  await getOwnPostRow(postId, userId);
  return buildHistory(postId, months);
}

module.exports = { recordApprovedPrice, listPoints, summarize, getPublicHistory, getMyHistory, DEFAULT_MONTHS };
