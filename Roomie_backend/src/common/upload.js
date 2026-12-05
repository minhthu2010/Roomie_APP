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

// ---------- B6: video ----------

// File tạm nằm NGOÀI uploads/ (express.static vẫn phục vụ file trong thư mục bắt đầu bằng dấu chấm),
// cùng ổ đĩa với uploads/ để chuyển vào chỗ lưu bằng rename.
const UPLOAD_TMP_ROOT = path.join(__dirname, '..', '..', '.upload_tmp');
const VIDEO_MIME = 'video/mp4';

async function readHead(filePath, length) {
  const fh = await fs.open(filePath, 'r');
  try {
    const buf = Buffer.alloc(length);
    const { bytesRead } = await fh.read(buf, 0, length, 0);
    return buf.subarray(0, bytesRead);
  } finally {
    await fh.close();
  }
}

// MP4 / ISO BMFF: box đầu tiên là ftyp, tức byte 4..7 là 'ftyp'
function looksLikeMp4(buf) {
  return Boolean(buf) && buf.length >= 12 && buf.subarray(4, 8).toString('latin1') === 'ftyp';
}

/**
 * Middleware nhận 1 video MP4 (field "video") + 1 ảnh thumbnail (field "thumbnail") bằng multer.diskStorage:
 * không đọc video vào RAM. Kết quả: req.video, req.thumbnail (file multer: path, size, mimetype, originalname).
 * Mỗi request ghi vào một thư mục tạm riêng và thư mục đó LUÔN bị xóa khi request kết thúc
 * (thành công, bị từ chối, vượt dung lượng, client ngắt giữa chừng). Service phải chuyển file đi bằng
 * saveUploadedFile() trước khi trả kết quả. Đặt validate body SAU middleware này (body multipart là chuỗi).
 */
function uploadVideo({ videoField = 'video', thumbnailField = 'thumbnail', maxSizeMB = 200, maxThumbnailMB = 5 } = {}) {
  const storage = multer.diskStorage({
    destination: (req, file, cb) => cb(null, req.uploadTmpDir),
    filename: (req, file, cb) => cb(null, crypto.randomUUID()),
  });
  const upload = multer({
    storage,
    limits: { fileSize: maxSizeMB * 1024 * 1024, files: 2, fields: 10 },
    fileFilter: (req, file, cb) => {
      if (file.fieldname === videoField) {
        if (file.mimetype === VIDEO_MIME) return cb(null, true);
        return cb(new AppError(422, 'INVALID_FILE', 'Chỉ nhận video MP4'));
      }
      if (file.fieldname === thumbnailField) {
        if (MIME_EXT[file.mimetype]) return cb(null, true);
        return cb(new AppError(422, 'INVALID_FILE', 'Ảnh thumbnail phải là JPG, PNG hoặc WEBP'));
      }
      cb(new AppError(422, 'INVALID_FILE', `Gửi video trong field "${videoField}" và ảnh trong field "${thumbnailField}"`));
    },
  }).fields([{ name: videoField, maxCount: 1 }, { name: thumbnailField, maxCount: 1 }]);

  const invalid = (message) => new AppError(422, 'INVALID_FILE', message);

  return async (req, res, next) => {
    const dir = path.join(UPLOAD_TMP_ROOT, crypto.randomUUID());
    try {
      await fs.mkdir(dir, { recursive: true });
    } catch (err) {
      return next(err);
    }
    req.uploadTmpDir = dir;
    // Dọn thư mục tạm khi request xong: 'close' luôn phát (kể cả khi client ngắt). Nếu multer còn đang ghi file
    // thì chờ multer xong mới xóa (file đang mở thì Windows không xóa được). File đã chuyển đi thì không còn ở đây.
    let multerDone = false;
    let closed = false;
    let cleaned = false;
    const cleanup = () => {
      if (cleaned) return;
      cleaned = true;
      fs.rm(dir, { recursive: true, force: true, maxRetries: 3, retryDelay: 200 }).catch(() => {});
    };
    res.on('close', () => {
      closed = true;
      if (multerDone) cleanup();
    });

    upload(req, res, async (err) => {
      multerDone = true;
      if (closed) {
        cleanup(); // client đã ngắt: không xử lý tiếp
        return;
      }
      try {
        if (err instanceof multer.MulterError) {
          const messages = {
            LIMIT_FILE_SIZE: `Video tối đa ${maxSizeMB}MB`,
            LIMIT_FILE_COUNT: 'Mỗi lần chỉ gửi 1 video và 1 ảnh thumbnail',
            LIMIT_UNEXPECTED_FILE: `Gửi video trong field "${videoField}" và ảnh trong field "${thumbnailField}", mỗi field 1 file`,
          };
          throw invalid(messages[err.code] || 'File tải lên không hợp lệ');
        }
        if (err) throw err;

        const video = req.files && req.files[videoField] && req.files[videoField][0];
        const thumbnail = req.files && req.files[thumbnailField] && req.files[thumbnailField][0];
        if (!video) throw invalid(`Vui lòng chọn video (field "${videoField}")`);
        if (!thumbnail) throw invalid(`Thiếu ảnh thumbnail (field "${thumbnailField}")`);
        if (thumbnail.size > maxThumbnailMB * 1024 * 1024) throw invalid(`Ảnh thumbnail tối đa ${maxThumbnailMB}MB`);
        if (!looksLikeImage(await readHead(thumbnail.path, 12), thumbnail.mimetype)) {
          throw invalid('Ảnh thumbnail không hợp lệ');
        }
        if (!looksLikeMp4(await readHead(video.path, 12))) throw invalid('File không phải video MP4 hợp lệ');
        req.video = video;
        req.thumbnail = thumbnail;
        next();
      } catch (e) {
        next(e); // file tạm được xóa khi request kết thúc
      }
    });
  };
}

/**
 * Chuyển một file tạm của uploadVideo() vào uploads/<subdir>/<uuid><ext>, trả URL tương đối
 * ('/uploads/posts/<postId>/videos/....mp4'). ext null: lấy theo mimetype ảnh.
 */
async function saveUploadedFile(file, subdir, ext = null) {
  if (!/^[a-z0-9-]+(\/[a-z0-9-]+)*$/i.test(subdir)) throw new Error(`subdir không hợp lệ: ${subdir}`);
  const extension = ext || MIME_EXT[file.mimetype];
  if (!extension) throw new Error(`Không biết đuôi file cho ${file.mimetype}`);
  const dir = path.join(UPLOAD_ROOT, subdir);
  await fs.mkdir(dir, { recursive: true });
  const fileName = `${crypto.randomUUID()}${extension}`;
  const target = path.join(dir, fileName);
  try {
    await fs.rename(file.path, target);
  } catch (err) {
    if (err.code !== 'EXDEV') throw err;
    // Thư mục tạm khác ổ đĩa: chép rồi xóa bản tạm
    await fs.copyFile(file.path, target);
    await fs.unlink(file.path).catch(() => {});
  }
  return `/uploads/${subdir}/${fileName}`;
}

/** Xóa cả thư mục uploads/<subdir> (vd. posts/<postId>/videos). Không bao giờ throw; bỏ qua seed và "../". */
async function removeUploadDir(subdir) {
  if (typeof subdir !== 'string' || !/^[a-z0-9-]+(\/[a-z0-9-]+)*$/i.test(subdir)) return;
  const dir = path.resolve(UPLOAD_ROOT, subdir);
  if (!dir.startsWith(UPLOAD_ROOT + path.sep)) return;
  if (dir === path.join(UPLOAD_ROOT, 'seed') || dir.startsWith(path.join(UPLOAD_ROOT, 'seed') + path.sep)) return;
  await fs.rm(dir, { recursive: true, force: true }).catch(() => {});
}

module.exports = {
  uploadImages, saveImages, removeUploadedFiles, UPLOAD_ROOT,
  uploadVideo, saveUploadedFile, removeUploadDir, UPLOAD_TMP_ROOT, // B6
};
