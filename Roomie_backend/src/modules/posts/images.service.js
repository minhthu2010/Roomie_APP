const db = require('../../db');
const AppError = require('../../common/AppError');
const { saveImages, removeUploadedFiles } = require('../../common/upload');
const { getOwnPostRow, listImages, logIfSentBack } = require('./posts.service');

const MAX_IMAGES = 10;

// Kết quả chung của các API ảnh. Thêm/xóa ảnh của bài đã duyệt thì trigger đưa bài về 'pending':
// ghi lịch sử và trả requiresReapproval để app báo người dùng. post = dòng đã khóa trước khi sửa.
async function imagesResult(postId, userId, post, c) {
  const requiresReapproval = await logIfSentBack(postId, userId, post.moderation_status, c);
  const { rows } = await c.query('SELECT moderation_status FROM room_posts WHERE post_id = $1', [postId]);
  return { images: await listImages(postId, c), moderationStatus: rows[0].moderation_status, requiresReapproval };
}

// Đổi ảnh không UPDATE room_posts nên trigger updated_at không chạy: tự cập nhật
// (màn Bản nháp hiện "Vừa lưu"). Chỉ đổi updated_at nên không bị tính là sửa nội dung.
function touchPost(postId, c) {
  return c.query('UPDATE room_posts SET updated_at = NOW() WHERE post_id = $1', [postId]);
}

function tooMany(count) {
  return AppError.validation([{
    field: 'images', message: `Tối đa ${MAX_IMAGES} ảnh mỗi bài (đang có ${count} ảnh)`,
  }]);
}

// POST /me/room-posts/:postId/images: thêm 1..n ảnh vào cuối danh sách
async function addImages(postId, userId, files) {
  // Kiểm tra trước khi ghi file: bài của người khác (404) hoặc đã đủ ảnh thì không ghi gì lên đĩa
  await getOwnPostRow(postId, userId);
  const { rows: [{ count: before }] } = await db.query(
    'SELECT COUNT(*)::int AS count FROM post_images WHERE post_id = $1', [postId]);
  if (before + files.length > MAX_IMAGES) throw tooMany(before);

  // Ghi file trước, DB sau; DB lỗi thì xóa các file vừa ghi
  const urls = await saveImages(files, `posts/${postId}`);
  try {
    return await db.withTransaction(async (c) => {
      const post = await getOwnPostRow(postId, userId, c, true); // khóa bài: hai request tải ảnh cùng lúc không vượt 10
      const { rows: [s] } = await c.query(
        `SELECT COUNT(*)::int AS count, COALESCE(MAX(display_order), 0)::int AS max_order,
                COALESCE(BOOL_OR(is_cover), FALSE) AS has_cover
           FROM post_images WHERE post_id = $1`, [postId]);
      if (s.count + urls.length > MAX_IMAGES) throw tooMany(s.count);

      // Bài chưa có ảnh bìa thì ảnh đầu tiên vừa tải thành ảnh bìa
      await c.query(
        `INSERT INTO post_images (post_id, image_url, display_order, is_cover)
         SELECT $1, u.url, $2 + u.n, (NOT $3 AND u.n = 1)
           FROM unnest($4::text[]) WITH ORDINALITY AS u(url, n)`,
        [postId, s.max_order, s.has_cover, urls]);
      await touchPost(postId, c);
      return imagesResult(postId, userId, post, c);
    });
  } catch (err) {
    await removeUploadedFiles(urls);
    throw err;
  }
}

// DELETE /me/room-posts/:postId/images/:imageId
async function deleteImage(postId, userId, imageId) {
  let removedUrl;
  const result = await db.withTransaction(async (c) => {
    const post = await getOwnPostRow(postId, userId, c, true);
    const { rows: [{ count }] } = await c.query(
      'SELECT COUNT(*)::int AS count FROM post_images WHERE post_id = $1', [postId]);
    const { rows } = await c.query(
      'DELETE FROM post_images WHERE post_id = $1 AND image_id = $2 RETURNING image_url, is_cover',
      [postId, imageId]);
    if (!rows[0]) throw AppError.notFound('Không tìm thấy ảnh');
    // Bài đã gửi duyệt / đã duyệt phải còn ít nhất 1 ảnh; bản nháp thì xóa hết được
    if (count === 1 && post.moderation_status !== 'draft') {
      throw AppError.validation([{ field: 'images', message: 'Bài đã gửi duyệt cần ít nhất 1 ảnh' }]);
    }
    removedUrl = rows[0].image_url;

    // Đánh số lại 1..n cho liên tục (unique DEFERRABLE nên đổi chỗ trong một câu được)
    await c.query(
      `UPDATE post_images pi SET display_order = r.n
         FROM (SELECT image_id, ROW_NUMBER() OVER (ORDER BY display_order) AS n
                 FROM post_images WHERE post_id = $1) r
        WHERE pi.image_id = r.image_id AND pi.display_order <> r.n`, [postId]);
    // Xóa ảnh bìa thì ảnh đứng đầu thành ảnh bìa
    if (rows[0].is_cover) {
      await c.query('UPDATE post_images SET is_cover = TRUE WHERE post_id = $1 AND display_order = 1', [postId]);
    }
    await touchPost(postId, c);
    return imagesResult(postId, userId, post, c);
  });
  await removeUploadedFiles([removedUrl]); // xóa file sau khi DB đã commit
  return result;
}

// PUT /me/room-posts/:postId/images/order: { imageIds (đủ và đúng tập ảnh của bài), coverImageId? }
async function reorderImages(postId, userId, { imageIds, coverImageId }) {
  return db.withTransaction(async (c) => {
    const post = await getOwnPostRow(postId, userId, c, true);
    const { rows } = await c.query('SELECT image_id FROM post_images WHERE post_id = $1', [postId]);
    const current = new Set(rows.map((r) => r.image_id));
    const sent = new Set(imageIds);
    if (sent.size !== imageIds.length || sent.size !== current.size || imageIds.some((id) => !current.has(id))) {
      throw AppError.validation([{
        field: 'imageIds', message: 'Danh sách ảnh không khớp với ảnh của bài, hãy tải lại rồi thử lại',
      }]);
    }
    if (coverImageId !== undefined && !current.has(coverImageId)) {
      throw AppError.validation([{ field: 'coverImageId', message: 'Ảnh bìa không thuộc bài này' }]);
    }

    if (imageIds.length) {
      await c.query(
        `UPDATE post_images pi SET display_order = u.n
           FROM unnest($2::uuid[]) WITH ORDINALITY AS u(id, n)
          WHERE pi.post_id = $1 AND pi.image_id = u.id AND pi.display_order <> u.n`, [postId, imageIds]);
    }
    if (coverImageId !== undefined) {
      // Bỏ ảnh bìa cũ trước (chỉ được có một ảnh bìa), rồi mới đặt ảnh mới
      await c.query('UPDATE post_images SET is_cover = FALSE WHERE post_id = $1 AND is_cover AND image_id <> $2',
        [postId, coverImageId]);
      await c.query('UPDATE post_images SET is_cover = TRUE WHERE image_id = $1 AND NOT is_cover', [coverImageId]);
    }
    await touchPost(postId, c);
    return imagesResult(postId, userId, post, c);
  });
}

module.exports = { addImages, deleteImage, reorderImages, MAX_IMAGES };
