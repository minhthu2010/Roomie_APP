const router = require('express').Router();
const { z } = require('zod');
const validate = require('../../common/validate');
const { ok, getPaging, paged } = require('../../common/response');
const { requireAuth } = require('../../middleware/auth');
const posts = require('./posts.service');
const images = require('./images.service');
const videos = require('./videos.service');
const { VN_PHONE, normalizePhone } = require('./phone');
const { OCCUPATION_CODES } = require('./occupations');
const { uploadImages, uploadVideo } = require('../../common/upload');

// Chữ: cắt khoảng trắng, chuỗi rỗng => null (app gửi "" để xóa nội dung ô)
const text = (max, label) => z.string().trim()
  .max(max, `${label} tối đa ${max} ký tự`)
  .transform((v) => (v === '' ? null : v)).nullable().optional();
// Tiền VND: số nguyên, app tự đổi "3.800.000 đ" thành 3800000 trước khi gửi.
// Không dùng z.coerce.number() cho body: coerce biến null thành 0 ("cọc 0 đồng").
const money = (label) => z.number({ error: `${label} phải là số` }).int(`${label} phải là số nguyên`)
  .min(0, `${label} không được âm`).max(1_000_000_000, `${label} quá lớn`);

// Mã tỉnh/phường: chuỗi rỗng => null (bỏ chọn)
const areaCode = (label) => z.string({ error: `${label} không hợp lệ` }).trim().max(10, `${label} không hợp lệ`)
  .transform((v) => (v === '' ? null : v)).nullable().optional();
// Tọa độ trong lãnh thổ Việt Nam (gồm cả các đảo). null = xóa tọa độ.
const coordinate = (label, min, max) => z.number({ error: `${label} phải là số` })
  .min(min, `${label} phải nằm trong lãnh thổ Việt Nam`).max(max, `${label} phải nằm trong lãnh thổ Việt Nam`)
  .nullable().optional();

const postIdParams = z.object({ postId: z.guid('Mã bài đăng không hợp lệ') });

// Các trường bước 1-4. Trường nào không gửi thì giữ nguyên giá trị cũ.
const updatePostBody = z.object({
  // loại bài; chỉ đổi được khi bài còn là bản nháp (service kiểm tra)
  postKind: z.enum(['roommate', 'landlord'], { error: 'Loại bài không hợp lệ' }).optional(),
  // bước 1: thông tin cơ bản
  title: text(80, 'Tiêu đề'),
  description: text(3000, 'Mô tả'),
  roomType: z.enum(['shared_room', 'private_room', 'apartment', 'whole_house', 'studio'],
    { error: 'Loại phòng không hợp lệ' }).optional(),
  // 1..100; bài người ở ghép tối đa 10 (service kiểm tra theo loại bài)
  seekingRoommates: z.number().int().min(1, 'Cần tìm ít nhất 1 người').max(100, 'Tối đa 100 người').optional(),
  availableFrom: z.iso.date('Ngày chuyển vào phải có dạng YYYY-MM-DD').nullable().optional(),
  // bước 2: giá & tiện ích
  monthlyRent: money('Giá thuê').optional(),
  depositAmount: money('Tiền cọc').nullable().optional(),
  areaM2: z.number().positive('Diện tích phải lớn hơn 0').max(1000, 'Diện tích quá lớn').nullable().optional(),
  utilityCostNote: text(500, 'Ghi chú chi phí'),
  // 0..100; bài người ở ghép tối đa 10, bài chủ nhà bỏ qua trường này (service xử lý)
  currentOccupants: z.number().int().min(0, 'Số người đang ở không được âm').max(100, 'Tối đa 100 người')
    .nullable().optional(),
  amenityCodes: z.array(z.string().min(1).max(50)).max(30).optional(),
  // bước 3: bạn cùng phòng & liên hệ
  preferredGender: z.enum(['any', 'female', 'male']).optional(),
  // Cũ (app bản trước): vẫn nhận, service đổi sang mảng. Gửi cả hai thì lấy preferredOccupations.
  preferredOccupation: z.enum(['any', 'student', 'worker']).optional(),
  // Nhiều đối tượng; mảng rỗng = "Không yêu cầu"
  preferredOccupations: z.array(z.enum(OCCUPATION_CODES, { error: 'Đối tượng không hợp lệ' }))
    .max(OCCUPATION_CODES.length, `Tối đa ${OCCUPATION_CODES.length} đối tượng`)
    .refine((codes) => new Set(codes).size === codes.length, 'Đối tượng bị trùng')
    .optional(),
  smokingAllowed: z.boolean().nullable().optional(),   // chip "Không hút thuốc" => false
  petsAllowed: z.boolean().nullable().optional(),
  roommateExpectations: text(1000, 'Mong muốn về bạn cùng phòng'),
  // SĐT đúng 10 chữ số; "+84..."/"84..." được đổi thành "0..." trước khi kiểm tra
  contactPhone: z.string().trim().transform(normalizePhone)
    .pipe(z.union([z.literal(''), z.string().regex(VN_PHONE, 'Số điện thoại phải gồm đúng 10 chữ số')]))
    .transform((v) => (v === '' ? null : v)).nullable().optional(),
  allowZalo: z.boolean().optional(),
  allowCall: z.boolean().optional(),
  // bước 4: vị trí (backend tự ghép addressText)
  provinceCode: areaCode('Tỉnh/thành'),
  wardCode: areaCode('Phường/xã'),
  streetAddress: text(200, 'Số nhà, tên đường'),
  latitude: coordinate('Vĩ độ', 7, 24),
  longitude: coordinate('Kinh độ', 102, 118),
  // bước đang làm, để "Tiếp tục chỉnh sửa" mở đúng chỗ
  draftStep: z.number().int().min(1).max(6).optional(),
}).refine((b) => !(b.allowZalo === false && b.allowCall === false),
  { message: 'Cần bật ít nhất một cách liên hệ (Zalo hoặc gọi điện)', path: ['allowCall'] })
  // Vĩ độ và kinh độ phải cùng gửi (cùng có giá trị hoặc cùng null)
  .refine((b) => (b.latitude === undefined) === (b.longitude === undefined)
      && (b.latitude === null) === (b.longitude === null),
  { message: 'Cần gửi cả vĩ độ và kinh độ', path: ['latitude'] });

const listQuery = z.object({
  moderationStatus: z.enum(['draft', 'pending', 'approved', 'rejected']).optional(),
  group: z.enum(['active', 'draft'], { error: 'group phải là active hoặc draft' }).optional(),
  page: z.coerce.number().int().min(1).optional(),
  limit: z.coerce.number().int().min(1).max(50).optional(),
});

// Tạo bản nháp mới (bấm "Đăng bài" / "Tạo bài mới")
router.post('/me/room-posts', requireAuth, async (req, res) => {
  ok(res, await posts.createDraft(req.user.userId), 201);
});

// Danh sách bài của tôi; ?moderationStatus=draft cho màn Bản nháp, ?group=active cho màn Bài của tôi
router.get('/me/room-posts', requireAuth, validate({ query: listQuery }), async (req, res) => {
  const paging = getPaging(req.valid.query);
  const { items, total } = await posts.listMyPosts(req.user.userId, req.valid.query, paging);
  paged(res, items, paging, total);
});

// Số liệu đầu màn Bài của tôi (khai báo trước :postId để không bị hiểu là mã bài)
router.get('/me/room-posts/stats', requireAuth, async (req, res) => {
  ok(res, await posts.getMyStats(req.user.userId));
});

router.get('/me/room-posts/:postId', requireAuth, validate({ params: postIdParams }), async (req, res) => {
  ok(res, await posts.getMyPost(req.valid.params.postId, req.user.userId));
});

// Lưu từng bước (bấm "Tiếp tục" / tự lưu)
router.patch('/me/room-posts/:postId', requireAuth,
  validate({ params: postIdParams, body: updatePostBody }),
  async (req, res) => {
    ok(res, await posts.updateMyPost(req.valid.params.postId, req.user.userId, req.valid.body));
  });

// Bước 7: gửi duyệt ("Đăng phòng"). Thiếu thông tin thì 422 POST_INCOMPLETE kèm danh sách { field, message, step }.
router.post('/me/room-posts/:postId/submit', requireAuth, validate({ params: postIdParams }), async (req, res) => {
  ok(res, await posts.submitPost(req.valid.params.postId, req.user.userId));
});

// ---------- Bước 9: quản lý bài đã duyệt ----------

router.patch('/me/room-posts/:postId/listing-status', requireAuth,
  validate({
    params: postIdParams,
    body: z.object({
      listingStatus: z.enum(['searching', 'filled', 'hidden'], { error: 'Trạng thái không hợp lệ' }),
    }, { error: 'Trạng thái không hợp lệ' }),
  }),
  async (req, res) => {
    ok(res, await posts.setListingStatus(req.valid.params.postId, req.user.userId, req.valid.body.listingStatus));
  });

router.post('/me/room-posts/:postId/renew', requireAuth, validate({ params: postIdParams }), async (req, res) => {
  ok(res, await posts.renewPost(req.valid.params.postId, req.user.userId));
});

// ---------- Bước 5: ảnh ----------

// Thêm ảnh (multipart, field "images", 1..10 ảnh; app gửi từng ảnh một). validate params trước multer:
// params có sẵn, còn body multipart chỉ đọc sau multer.
router.post('/me/room-posts/:postId/images', requireAuth, validate({ params: postIdParams }),
  uploadImages({ field: 'images', maxFiles: images.MAX_IMAGES }),
  async (req, res) => {
    ok(res, await images.addImages(req.valid.params.postId, req.user.userId, req.files), 201);
  });

// Đổi thứ tự / ảnh bìa (khai báo trước route :imageId cho dễ đọc; khác method nên không đè nhau)
router.put('/me/room-posts/:postId/images/order', requireAuth,
  validate({
    params: postIdParams,
    body: z.object({
      imageIds: z.array(z.guid('Mã ảnh không hợp lệ'), { error: 'imageIds phải là danh sách mã ảnh' })
        .max(images.MAX_IMAGES, `Tối đa ${images.MAX_IMAGES} ảnh`),
      coverImageId: z.guid('Mã ảnh bìa không hợp lệ').optional(),
    }),
  }),
  async (req, res) => {
    ok(res, await images.reorderImages(req.valid.params.postId, req.user.userId, req.valid.body));
  });

router.delete('/me/room-posts/:postId/images/:imageId', requireAuth,
  validate({ params: postIdParams.extend({ imageId: z.guid('Mã ảnh không hợp lệ') }) }),
  async (req, res) => {
    const { postId, imageId } = req.valid.params;
    ok(res, await images.deleteImage(postId, req.user.userId, imageId));
  });

// ---------- B6: video (tối đa 3 video / bài, ≤ 120 giây, ≤ 200MB, MP4) ----------

// Multipart: video (MP4), thumbnail (ảnh JPG/PNG/WEBP), durationSec (tùy chọn, chỉ để đối chiếu: server tự đọc
// thời lượng từ file). Kiểm tra bài + số video TRƯỚC khi nhận body để không phải chờ tải hết rồi mới báo 409.
// validate xóa req.valid mỗi lần gọi nên lần sau multer validate lại cả params.
router.post('/me/room-posts/:postId/videos', requireAuth, validate({ params: postIdParams }),
  async (req, res, next) => {
    await videos.checkCanAddVideo(req.valid.params.postId, req.user.userId);
    next();
  },
  uploadVideo(),
  validate({
    params: postIdParams,
    body: z.object({
      durationSec: z.coerce.number({ error: 'durationSec phải là số giây' }).positive('durationSec phải lớn hơn 0')
        .max(100000, 'durationSec không hợp lệ').optional(),
    }).default({}),
  }),
  async (req, res) => {
    ok(res, await videos.addVideo(req.valid.params.postId, req.user.userId, {
      video: req.video, thumbnail: req.thumbnail, durationSec: req.valid.body.durationSec,
    }), 201);
  });

// Đổi thứ tự: videoIds đủ và đúng tập video của bài (không bắt duyệt lại)
router.put('/me/room-posts/:postId/videos/order', requireAuth,
  validate({
    params: postIdParams,
    body: z.object({
      videoIds: z.array(z.guid('Mã video không hợp lệ'), { error: 'videoIds phải là danh sách mã video' })
        .max(videos.MAX_VIDEOS, `Tối đa ${videos.MAX_VIDEOS} video`),
    }, { error: 'Thiếu danh sách video' }),
  }),
  async (req, res) => {
    ok(res, await videos.reorderVideos(req.valid.params.postId, req.user.userId, req.valid.body));
  });

router.delete('/me/room-posts/:postId/videos/:videoId', requireAuth,
  validate({ params: postIdParams.extend({ videoId: z.guid('Mã video không hợp lệ') }) }),
  async (req, res) => {
    const { postId, videoId } = req.valid.params;
    ok(res, await videos.deleteVideo(postId, req.user.userId, videoId));
  });

// "Bỏ bản nháp" / "Xóa bài đăng"
router.delete('/me/room-posts/:postId', requireAuth, validate({ params: postIdParams }), async (req, res) => {
  await posts.deleteMyPost(req.valid.params.postId, req.user.userId);
  res.status(204).end();
});

module.exports = router;
