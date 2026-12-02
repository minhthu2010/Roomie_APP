// Ảnh phòng mẫu cho seed: lấy ảnh thật trong scripts/assets/rooms.
// Mỗi phòng dùng 1 ảnh cho mọi vị trí ảnh của phòng; hết ảnh thì quay lại ảnh đầu.
const fs = require('fs');
const path = require('path');

const ASSET_DIR = path.join(__dirname, 'assets', 'rooms');
const UPLOAD_DIR = path.join(__dirname, '..', 'uploads', 'seed');

const PHOTOS = fs.readdirSync(ASSET_DIR)
  .filter((f) => /\.(jpe?g|png|webp)$/i.test(f))
  .sort();

// Chép ảnh của phòng thứ postIndex (0-based) vào uploads/seed, trả về đường dẫn lưu vào post_images.image_url
function samplePhotoUrl(postIndex) {
  const src = PHOTOS[postIndex % PHOTOS.length];
  const file = `room${postIndex + 1}${path.extname(src).toLowerCase()}`;
  const full = path.join(UPLOAD_DIR, file);
  fs.mkdirSync(UPLOAD_DIR, { recursive: true });
  fs.copyFileSync(path.join(ASSET_DIR, src), full);
  return `/uploads/seed/${file}`;
}

// count vị trí ảnh, cùng một ảnh
function writeSampleImages(postIndex, count) {
  const url = samplePhotoUrl(postIndex);
  return Array.from({ length: count }, () => url);
}

module.exports = { writeSampleImages, samplePhotoUrl };
