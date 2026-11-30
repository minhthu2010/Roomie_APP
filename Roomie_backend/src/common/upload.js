const fs = require('fs/promises');
const path = require('path');
const crypto = require('crypto');
const multer = require('multer');
const AppError = require('./AppError');

// Thư mục gốc chứa file tải lên, app.js đã phục vụ tĩnh tại /uploads
const UPLOAD_ROOT = path.join(__dirname, '..', '..', 'uploads');

const MIME_EXT = { 'image/jpeg': '.jpg', 'image/png': '.png', 'image/webp': '.webp' };

// Kiểm tra vài byte đầu của file, vì mimetype do app gửi lên có thể bị giả
function looksLikeImage(buf, mimetype) {
  if (!buf || buf.length < 12) return false;
  if (mimetype === 'image/jpeg') return buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff;
  if (mimetype === 'image/png') return buf.subarray(0, 4).equals(Buffer.from([0x89, 0x50, 0x4e, 0x47]));
  if (mimetype === 'image/webp') {
    return buf.subarray(0, 4).toString('ascii') === 'RIFF' && buf.subarray(8, 12).toString('ascii') === 'WEBP';
  }
  return false;
}

/**
 * Middleware nhận nhiều ảnh (multipart/form-data). Kết quả nằm ở req.files (mảng, có thể rỗng).
 *   router.post('/x', requireAuth, uploadImages({ field: 'images', maxFiles: 10 }), validate(...), handler)
 * Đặt validate SAU middleware này: với multipart, req.body chỉ có sau khi multer đọc xong
 * và mọi giá trị đều là chuỗi (dùng z.coerce cho số).
 * required = false: cho phép không gửi ảnh nào (báo cáo, phản hồi).
 */
function uploadImages({ field = 'images', maxFiles = 10, maxSizeMB = 5, required = true } = {}) {
  const upload = multer({
    storage: multer.memoryStorage(),
    limits: { fileSize: maxSizeMB * 1024 * 1024, files: maxFiles },
    fileFilter: (req, file, cb) => {
      if (MIME_EXT[file.mimetype]) return cb(null, true);
      cb(new AppError(422, 'INVALID_FILE', 'Chỉ nhận ảnh JPG, PNG hoặc WEBP'));
    },
  }).array(field, maxFiles);

  return (req, res, next) => {
    upload(req, res, (err) => {
      if (err instanceof multer.MulterError) {
        const messages = {
          LIMIT_FILE_SIZE: `Mỗi ảnh tối đa ${maxSizeMB}MB`,
          LIMIT_FILE_COUNT: `Tối đa ${maxFiles} ảnh`,
          LIMIT_UNEXPECTED_FILE: `Gửi ảnh trong field "${field}", tối đa ${maxFiles} ảnh`,
        };
        return next(new AppError(422, 'INVALID_FILE', messages[err.code] || 'File tải lên không hợp lệ'));
      }
      if (err) return next(err);

      req.files = req.files || [];
      if (required && req.files.length === 0) {
        return next(new AppError(422, 'INVALID_FILE', `Vui lòng chọn ít nhất 1 ảnh (field "${field}")`));
      }
      if (req.files.some((f) => !looksLikeImage(f.buffer, f.mimetype))) {
        return next(new AppError(422, 'INVALID_FILE', 'File không phải ảnh hợp lệ'));
      }
      next();
    });
  };
}

/**
 * Ghi các file (từ req.files) vào uploads/<subdir>/ và trả về URL tương đối theo đúng thứ tự,
 * ví dụ ['/uploads/posts/<postId>/9f1c....jpg']. Lưu URL này vào DB.
 * Nếu ghi lỗi giữa chừng thì xóa các file đã ghi rồi mới throw.
 */
async function saveImages(files, subdir) {
  if (!/^[a-z0-9-]+(\/[a-z0-9-]+)*$/i.test(subdir)) throw new Error(`subdir không hợp lệ: ${subdir}`);
  const dir = path.join(UPLOAD_ROOT, subdir);
  await fs.mkdir(dir, { recursive: true });

  const urls = [];
  try {
    for (const file of files || []) {
      const fileName = `${crypto.randomUUID()}${MIME_EXT[file.mimetype]}`;
      await fs.writeFile(path.join(dir, fileName), file.buffer);
      urls.push(`/uploads/${subdir}/${fileName}`);
    }
  } catch (err) {
    await removeUploadedFiles(urls);
    throw err;
  }
  return urls;
}

/**
 * Xóa file theo URL đã lưu trong DB. Bỏ qua ảnh seed, URL ngoài (Google...)
 * và file không còn tồn tại. Không bao giờ throw, nên gọi được trong catch.
 */
async function removeUploadedFiles(urls) {
  if (!Array.isArray(urls)) return;
  for (const url of urls) {
    if (typeof url !== 'string' || !url.startsWith('/uploads/') || url.startsWith('/uploads/seed/')) continue;
    const filePath = path.resolve(UPLOAD_ROOT, url.slice('/uploads/'.length));
    if (!filePath.startsWith(UPLOAD_ROOT + path.sep)) continue; // chặn "../"
    if (filePath.startsWith(path.join(UPLOAD_ROOT, 'seed') + path.sep)) continue; // chặn "/uploads/x/../seed/..."
    await fs.unlink(filePath).catch(() => {});
  }
}

module.exports = { uploadImages, saveImages, removeUploadedFiles, UPLOAD_ROOT };
