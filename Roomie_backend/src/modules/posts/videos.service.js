// B6: video trong bài (bảng post_videos, migration 012). File ở uploads/posts/<postId>/videos/.
const db = require('../../db');
const AppError = require('../../common/AppError');
const { saveUploadedFile, removeUploadedFiles } = require('../../common/upload');
const { getOwnPostRow, listVideos, logIfSentBack } = require('./posts.service');
const { readMp4Info } = require('./mp4');

const MAX_VIDEOS = 3;
const MAX_DURATION_SEC = 120;
// Thời lượng làm tròn tới giây: 120,4 giây vẫn nhận (lưu 120), 120,5 giây trở lên thì từ chối
const DURATION_TOLERANCE_SEC = 0.5;

function videosDir(postId) {
  return `posts/${postId}/videos`;
}

function tooMany(count) {
  return new AppError(409, 'TOO_MANY_VIDEOS', `Tối đa ${MAX_VIDEOS} video mỗi bài (đang có ${count} video)`);
}

function invalidVideo(message) {
  return new AppError(422, 'INVALID_FILE', message);
}

// Kết quả chung của các API video (giống API ảnh). post = dòng đã khóa trước khi sửa.
async function videosResult(postId, userId, post, c) {
  const requiresReapproval = await logIfSentBack(postId, userId, post.moderation_status, c);
  const { rows } = await c.query('SELECT moderation_status FROM room_posts WHERE post_id = $1', [postId]);
  return { videos: await listVideos(postId, c), moderationStatus: rows[0].moderation_status, requiresReapproval };
}

// Đổi video không UPDATE room_posts nên tự cập nhật updated_at (như images.service.js)
function touchPost(postId, c) {
  return c.query('UPDATE room_posts SET updated_at = NOW() WHERE post_id = $1', [postId]);
}

/**
 * Gọi TRƯỚC khi nhận body upload: bài của người khác (404) hoặc đã đủ 3 video (409) thì từ chối ngay,
 * không phải chờ tải hết video lên.
 */
async function checkCanAddVideo(postId, userId) {
  await getOwnPostRow(postId, userId);
  const { rows: [{ count }] } = await db.query(
    'SELECT COUNT(*)::int AS count FROM post_videos WHERE post_id = $1', [postId]);
  if (count >= MAX_VIDEOS) throw tooMany(count);
}

/**
 * POST /me/room-posts/:postId/videos. video, thumbnail: file tạm của uploadVideo() (đã kiểm tra ftyp và ảnh).
 * Thời lượng do server đọc từ moov/mvhd; durationSec của app chỉ để đối chiếu (lệch nhiều thì ghi log).
 */
async function addVideo(postId, userId, { video, thumbnail, durationSec }) {
  const info = await readMp4Info(video.path);
  if (!info.ok) {
    throw invalidVideo(info.reason === 'quicktime'
      ? 'Chỉ nhận video MP4 (video .mov chưa được hỗ trợ)'
      : info.reason === 'not_mp4'
        ? 'File không phải video MP4 hợp lệ'
        : 'Không đọc được thời lượng video, file có thể bị hỏng hoặc tải lên chưa hết');
  }
  if (info.durationSec >= MAX_DURATION_SEC + DURATION_TOLERANCE_SEC) {
    throw invalidVideo(`Video tối đa ${MAX_DURATION_SEC} giây (video này dài ${Math.round(info.durationSec)} giây)`);
  }
  const seconds = Math.min(MAX_DURATION_SEC, Math.max(1, Math.round(info.durationSec)));
  if (durationSec != null && Math.abs(durationSec - info.durationSec) > 2) {
    console.warn(`Video bài ${postId}: app báo ${durationSec}s, file dài ${info.durationSec.toFixed(1)}s`);
  }

  // Kiểm tra lại trước khi chuyển file (có thể đã đủ video trong lúc đang tải lên)
  await checkCanAddVideo(postId, userId);

  // Chuyển file vào chỗ lưu trước, DB sau; DB lỗi thì xóa các file vừa chuyển
  const urls = [];
  try {
    const videoUrl = await saveUploadedFile(video, videosDir(postId), '.mp4');
    urls.push(videoUrl);
    const thumbnailUrl = await saveUploadedFile(thumbnail, videosDir(postId));
    urls.push(thumbnailUrl);

    return await db.withTransaction(async (c) => {
      const post = await getOwnPostRow(postId, userId, c, true); // khóa bài: hai request cùng lúc không vượt 3
      const { rows: [s] } = await c.query(
        `SELECT COUNT(*)::int AS count, COALESCE(MAX(display_order), 0)::int AS max_order
           FROM post_videos WHERE post_id = $1`, [postId]);
      if (s.count >= MAX_VIDEOS) throw tooMany(s.count);
      await c.query(
        `INSERT INTO post_videos (post_id, video_url, thumbnail_url, duration_sec, size_bytes, display_order)
         VALUES ($1, $2, $3, $4, $5, $6)`,
        [postId, videoUrl, thumbnailUrl, seconds, video.size, s.max_order + 1]);
      await touchPost(postId, c);
      return videosResult(postId, userId, post, c);
    });
  } catch (err) {
    await removeUploadedFiles(urls);
    throw err;
  }
}

// DELETE /me/room-posts/:postId/videos/:videoId
async function deleteVideo(postId, userId, videoId) {
  let removed;
  const result = await db.withTransaction(async (c) => {
    const post = await getOwnPostRow(postId, userId, c, true);
    const { rows } = await c.query(
      'DELETE FROM post_videos WHERE post_id = $1 AND video_id = $2 RETURNING video_url, thumbnail_url',
      [postId, videoId]);
    if (!rows[0]) throw AppError.notFound('Không tìm thấy video');
    removed = [rows[0].video_url, rows[0].thumbnail_url];
    // Đánh số lại 1..n (unique DEFERRABLE nên đổi chỗ trong một câu được)
    await c.query(
      `UPDATE post_videos pv SET display_order = r.n
         FROM (SELECT video_id, ROW_NUMBER() OVER (ORDER BY display_order) AS n
                 FROM post_videos WHERE post_id = $1) r
        WHERE pv.video_id = r.video_id AND pv.display_order <> r.n`, [postId]);
    await touchPost(postId, c);
    return videosResult(postId, userId, post, c);
  });
  await removeUploadedFiles(removed); // xóa file sau khi DB đã commit
  return result;
}

// PUT /me/room-posts/:postId/videos/order: { videoIds } đủ và đúng tập video của bài. Không bắt duyệt lại.
async function reorderVideos(postId, userId, { videoIds }) {
  return db.withTransaction(async (c) => {
    const post = await getOwnPostRow(postId, userId, c, true);
    const { rows } = await c.query('SELECT video_id FROM post_videos WHERE post_id = $1', [postId]);
    const current = new Set(rows.map((r) => r.video_id));
    const sent = new Set(videoIds);
    if (sent.size !== videoIds.length || sent.size !== current.size || videoIds.some((id) => !current.has(id))) {
      throw AppError.validation([{
        field: 'videoIds', message: 'Danh sách video không khớp với video của bài, hãy tải lại rồi thử lại',
      }]);
    }
    if (videoIds.length) {
      await c.query(
        `UPDATE post_videos pv SET display_order = u.n
           FROM unnest($2::uuid[]) WITH ORDINALITY AS u(id, n)
          WHERE pv.post_id = $1 AND pv.video_id = u.id AND pv.display_order <> u.n`, [postId, videoIds]);
    }
    await touchPost(postId, c);
    return videosResult(postId, userId, post, c);
  });
}

module.exports = {
  checkCanAddVideo, addVideo, deleteVideo, reorderVideos, videosDir, MAX_VIDEOS, MAX_DURATION_SEC,
};
