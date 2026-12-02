// Đổi ảnh của các phòng mẫu đã seed sang ảnh thật trong scripts/assets/rooms.
// Chỉ đụng tới ảnh trong /uploads/seed (ảnh người dùng tải lên giữ nguyên). Chạy lại nhiều lần được.
// Chạy: npm run seed:photos   (DB seed mới đã dùng ảnh thật, không cần chạy)
const { samplePhotoUrl } = require('./sampleImages');

async function applyRoomPhotos(c) {
  const { rows } = await c.query(
    `SELECT image_id, image_url FROM post_images WHERE image_url ~ '^/uploads/seed/room[0-9]+[-.]'`);
  // Đổi ảnh của bài đã duyệt sẽ kích hoạt trigger duyệt lại: tắt trong transaction này
  await c.query('ALTER TABLE post_images DISABLE TRIGGER trg_post_images_material_reapproval');
  let changed = 0;
  for (const r of rows) {
    const n = Number(r.image_url.match(/^\/uploads\/seed\/room(\d+)/)[1]);
    const url = samplePhotoUrl(n - 1);
    if (url !== r.image_url) {
      await c.query('UPDATE post_images SET image_url = $2 WHERE image_id = $1', [r.image_id, url]);
      changed++;
    }
  }
  await c.query('ALTER TABLE post_images ENABLE TRIGGER trg_post_images_material_reapproval');
  return { total: rows.length, changed };
}

if (require.main === module) {
  const { pool, withTransaction } = require('../src/db');
  withTransaction((c) => applyRoomPhotos(c))
    .then((r) => console.log(`Ảnh phòng mẫu: ${r.changed}/${r.total} ảnh đã đổi`))
    .catch((err) => { console.error(err); process.exitCode = 1; })
    .finally(() => pool.end());
}

module.exports = { applyRoomPhotos };
