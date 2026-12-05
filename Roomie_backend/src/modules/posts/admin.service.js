const db = require('../../db');
const AppError = require('../../common/AppError');
const { notify } = require('../../common/notify');
const { logAction } = require('../admin/audit');
const { POST_DETAIL_SELECT, buildPostDetail, POST_LIFETIME_DAYS } = require('./posts.service');
const { recordApprovedPrice, listPoints } = require('./priceHistory.service');

// Admin không xem bản nháp: bài chưa gửi duyệt là của riêng chủ bài
const VISIBLE = `rp.deleted_at IS NULL AND rp.moderation_status <> 'draft'`;

// GET /admin/room-posts: bài chờ duyệt xếp cũ nhất lên đầu, các bộ lọc khác xếp mới sửa lên đầu
async function listPosts({ moderationStatus, postKind, q }, { limit, offset }) {
  const params = [];
  const conds = [VISIBLE];
  if (moderationStatus !== 'all') {
    params.push(moderationStatus);
    conds.push(`rp.moderation_status = $${params.length}`);
  }
  if (postKind) {
    params.push(postKind);
    conds.push(`rp.post_kind = $${params.length}`);
  }
  if (q) {
    // Tìm không dấu; % và _ người dùng gõ được hiểu là ký tự thường
    params.push(q.replace(/[\\%_]/g, '\\$&'));
    conds.push(`immutable_unaccent(concat_ws(' | ', rp.title, rp.address_text, u.display_name, u.full_name, u.email))
                  ILIKE '%' || immutable_unaccent($${params.length}) || '%'`);
  }
  const from = `FROM room_posts rp JOIN users u ON u.user_id = rp.owner_id WHERE ${conds.join(' AND ')}`;
  const orderBy = moderationStatus === 'pending' ? 'rp.submitted_at, rp.post_id' : 'rp.updated_at DESC, rp.post_id';

  const [{ rows }, { rows: [{ total }] }] = await Promise.all([
    db.query(
      `SELECT rp.post_id, rp.post_kind, rp.title, rp.monthly_rent, rp.address_text, rp.room_type, rp.moderation_status,
              rp.listing_status, rp.submitted_at, rp.reviewed_at, rp.first_published_at,
              u.user_id, u.email, COALESCE(u.display_name, u.full_name) AS display_name,
              (SELECT image_url FROM post_images pi WHERE pi.post_id = rp.post_id
                ORDER BY is_cover DESC, display_order LIMIT 1) AS cover_image_url
         ${from}
        ORDER BY ${orderBy}
        LIMIT $${params.length + 1} OFFSET $${params.length + 2}`, [...params, limit, offset]),
    db.query(`SELECT COUNT(*)::int AS total ${from}`, params),
  ]);

  const items = rows.map((r) => ({
    postId: r.post_id,
    postKind: r.post_kind,
    title: r.title,
    coverImageUrl: r.cover_image_url,
    monthlyRent: r.monthly_rent,
    addressText: r.address_text,
    roomType: r.room_type,
    moderationStatus: r.moderation_status,
    listingStatus: r.listing_status,
    submittedAt: r.submitted_at,
    reviewedAt: r.reviewed_at,
    owner: { userId: r.user_id, displayName: r.display_name, email: r.email },
    isResubmission: r.first_published_at !== null, // bài từng đăng
  }));
  return { items, total };
}

// GET /admin/room-posts/:postId: bài đầy đủ + chủ bài + lịch sử kiểm duyệt
async function getPost(postId, client = db) {
  const { rows } = await client.query(`${POST_DETAIL_SELECT} WHERE rp.post_id = $1 AND ${VISIBLE}`, [postId]);
  const r = rows[0];
  if (!r) throw AppError.notFound('Không tìm thấy bài đăng');

  // Chạy lần lượt vì client có thể là client của transaction
  const post = await buildPostDetail(r, client);
  const { rows: [owner] } = await client.query(
    `SELECT user_id, email, COALESCE(display_name, full_name) AS display_name, created_at
       FROM users WHERE user_id = $1`, [r.owner_id]);
  const { rows: amenities } = await client.query(
    `SELECT a.amenity_code, a.amenity_name FROM room_post_amenities rpa
       JOIN amenities a ON a.amenity_id = rpa.amenity_id
      WHERE rpa.post_id = $1 ORDER BY a.display_order, a.amenity_id`, [postId]);
  const { rows: logs } = await client.query(
    `SELECT l.moderation_log_id, l.action, l.note, l.created_at, l.actor_id,
            COALESCE(u.display_name, u.full_name, u.email) AS actor_name
       FROM post_moderation_logs l
       LEFT JOIN users u ON u.user_id = l.actor_id
      WHERE l.post_id = $1 ORDER BY l.created_at DESC, l.moderation_log_id`, [postId]);
  const { rows: [{ open_reports: openReportCount }] } = await client.query(
    `SELECT COUNT(*)::int AS open_reports FROM reports
      WHERE post_id = $1 AND status IN ('submitted', 'under_review')`, [postId]);

  // Bị admin ẩn vì vi phạm (khác bị từ chối khi duyệt): dòng lịch sử mới nhất là hidden_by_admin
  const hiddenByAdmin = r.moderation_status === 'rejected' && logs[0]?.action === 'hidden_by_admin';
  const priceHistory = await listPoints(postId, null, client); // toàn bộ, cũ -> mới
  return {
    ...post,
    amenities: amenities.map((a) => ({ code: a.amenity_code, name: a.amenity_name })),
    submittedAt: r.submitted_at,
    reviewedAt: r.reviewed_at,
    firstPublishedAt: r.first_published_at,
    expiresAt: r.expires_at,
    isResubmission: r.first_published_at !== null,
    openReportCount,
    priceHistory,
    hiddenByAdmin,
    // Hai cờ cảnh báo trước khi "Hiển thị lại": nội dung hiện tại có thể chưa được ai duyệt.
    // Lúc ẩn, updated_at và created_at của log cùng là NOW() của transaction nên chỉ lớn hơn khi bài bị sửa sau đó.
    editedAfterHidden: hiddenByAdmin && r.updated_at > logs[0].created_at,
    hiddenBeforeApproval: hiddenByAdmin && (r.first_published_at === null
      || ['submitted', 'material_edit_submitted'].includes(logs[1]?.action)),
    owner: {
      userId: owner.user_id, displayName: owner.display_name, email: owner.email, createdAt: owner.created_at,
    },
    moderationLogs: logs.map((l) => ({
      logId: l.moderation_log_id, action: l.action, note: l.note, createdAt: l.created_at,
      actor: l.actor_id ? { userId: l.actor_id, displayName: l.actor_name } : null,
    })),
  };
}

// Khóa bài trong transaction
async function lockPost(postId, c) {
  const { rows } = await c.query(
    `SELECT rp.post_id, rp.title, rp.moderation_status, rp.updated_at,
            -- Lần duyệt đầu hoặc đã hết hạn thì tính thời hạn mới
            (rp.first_published_at IS NULL OR rp.listing_status = 'expired'
              OR COALESCE(rp.expires_at <= NOW(), FALSE)) AS starts_new_term
       FROM room_posts rp WHERE rp.post_id = $1 AND ${VISIBLE} FOR UPDATE`, [postId]);
  if (!rows[0]) throw AppError.notFound('Không tìm thấy bài đăng');
  return rows[0];
}

// So theo mili giây: JSON không giữ được phần micro giây của Postgres
function isStale(expectedUpdatedAt, updatedAt) {
  return Boolean(expectedUpdatedAt) && new Date(expectedUpdatedAt).getTime() !== updatedAt.getTime();
}

// Khóa bài và kiểm tra còn duyệt / từ chối được không
async function lockPendingPost(postId, expectedUpdatedAt, c) {
  const post = await lockPost(postId, c);
  if (post.moderation_status !== 'pending') {
    throw new AppError(409, 'NOT_PENDING', post.moderation_status === 'approved'
      ? 'Bài này đã được duyệt' : 'Bài này đã bị từ chối');
  }
  if (isStale(expectedUpdatedAt, post.updated_at)) {
    throw new AppError(409, 'POST_CHANGED', 'Chủ bài vừa sửa bài này, vui lòng xem lại trước khi duyệt');
  }
  return post;
}

/**
 * Đưa bài đã khóa (lockPost) về 'approved', dùng cho duyệt và hiển thị lại.
 * Bài còn hạn: giữ nguyên listing_status và expires_at, để bài đang ẩn / đã đủ người không tự hiện lại
 * và sửa bài không thành cách gia hạn. Lần đầu hoặc đã hết hạn: searching + thời hạn mới.
 */
async function setApproved(c, post, adminId) {
  await c.query(
    `UPDATE room_posts
        SET moderation_status = 'approved', reviewed_by = $2, reviewed_at = NOW(), rejection_reason = NULL,
            first_published_at = COALESCE(first_published_at, NOW()),
            listing_status = CASE WHEN $3::boolean THEN 'searching' ELSE listing_status END,
            expires_at = CASE WHEN $3::boolean THEN NOW() + make_interval(days => $4::int) ELSE expires_at END,
            -- Thời hạn mới thì job (jobs.js) được nhắc lại
            expiry_reminded_at = CASE WHEN $3::boolean THEN NULL ELSE expiry_reminded_at END
      WHERE post_id = $1`, [post.post_id, adminId, post.starts_new_term, POST_LIFETIME_DAYS]);
  // B4: giá người xem thấy từ lúc này; chỉ thêm dòng khi khác giá mới nhất trong lịch sử
  await recordApprovedPrice(c, post.post_id);
}

async function logModeration(c, postId, adminId, action, note = null) {
  await c.query(
    'INSERT INTO post_moderation_logs (post_id, actor_id, action, note) VALUES ($1, $2, $3, $4)',
    [postId, adminId, action, note]);
}

// Gọi sau khi commit: thông báo lỗi không làm hỏng việc duyệt đã xong
async function notifyOwner(ownerId, title, body, postId) {
  try {
    await notify(ownerId, 'post_moderation', title, body, { postId });
  } catch (err) {
    console.error('Gửi thông báo kiểm duyệt thất bại:', err.message);
  }
}

// POST /admin/room-posts/:postId/approve
async function approvePost(postId, adminId, { expectedUpdatedAt }) {
  const post = await db.withTransaction(async (c) => {
    const locked = await lockPendingPost(postId, expectedUpdatedAt, c);
    await setApproved(c, locked, adminId);
    await logModeration(c, postId, adminId, 'approved');
    await logAction(c, adminId, 'post_approve', 'room_post', postId, { title: locked.title });
    return getPost(postId, c);
  });
  await notifyOwner(post.owner.userId, 'Bài đăng đã được duyệt',
    post.listingStatus === 'searching'
      ? `"${post.title}" đã hiển thị trên Roomie`
      : `Nội dung mới của "${post.title}" đã được duyệt`, postId);
  return post;
}

// POST /admin/room-posts/:postId/reject
async function rejectPost(postId, adminId, { reason, expectedUpdatedAt }) {
  const post = await db.withTransaction(async (c) => {
    const locked = await lockPendingPost(postId, expectedUpdatedAt, c);
    await c.query(
      `UPDATE room_posts
          SET moderation_status = 'rejected', rejection_reason = $3, reviewed_by = $2, reviewed_at = NOW()
        WHERE post_id = $1`, [postId, adminId, reason]);
    await logModeration(c, postId, adminId, 'rejected', reason);
    await logAction(c, adminId, 'post_reject', 'room_post', postId, { title: locked.title, reason });
    return getPost(postId, c);
  });
  await notifyOwner(post.owner.userId, 'Bài đăng bị từ chối', `"${post.title}": ${reason}`, postId);
  return post;
}

// POST /admin/room-posts/:postId/restore: hiển thị lại bài bị ẩn vì báo cáo (reports.admin.service.js).
// Bài bị từ chối bình thường thì không: chủ bài tự sửa và gửi lại. Báo cáo đã đóng giữ nguyên.
async function restorePost(postId, adminId, { expectedUpdatedAt }) {
  const post = await db.withTransaction(async (c) => {
    const locked = await lockPost(postId, c);
    const { rows: [lastLog] } = await c.query(
      `SELECT action FROM post_moderation_logs WHERE post_id = $1
        ORDER BY created_at DESC, moderation_log_id LIMIT 1`, [postId]);
    if (locked.moderation_status !== 'rejected' || lastLog?.action !== 'hidden_by_admin') {
      throw new AppError(409, 'NOT_HIDDEN_BY_ADMIN', 'Bài này không ở trạng thái bị ẩn do vi phạm');
    }
    if (isStale(expectedUpdatedAt, locked.updated_at)) {
      throw new AppError(409, 'POST_CHANGED', 'Chủ bài vừa sửa bài này, vui lòng xem lại trước khi hiển thị lại');
    }
    await setApproved(c, locked, adminId);
    await logModeration(c, postId, adminId, 'restored_by_admin');
    await logAction(c, adminId, 'post_restore', 'room_post', postId, { title: locked.title });
    return getPost(postId, c);
  });
  await notifyOwner(post.owner.userId, 'Bài đăng đã được hiển thị lại',
    post.listingStatus === 'searching'
      ? `"${post.title}" đã hiển thị trên Roomie`
      : `"${post.title}" không còn bị ẩn do vi phạm`, postId);
  return post;
}

module.exports = {
  listPosts, getPost, approvePost, rejectPost, restorePost,
  // dùng ở reports.admin.service.js
  isStale, logModeration, notifyOwner,
};
