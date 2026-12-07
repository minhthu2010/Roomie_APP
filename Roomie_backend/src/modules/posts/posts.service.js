const db = require('../../db');
const AppError = require('../../common/AppError');
const { removeUploadedFiles, removeUploadDir } = require('../../common/upload');
const { normalizePhone, isValidPhone } = require('./phone');
const { normalizeOccupations, legacyOccupation, fromLegacyOccupation } = require('./occupations');
const { getRatingSummary } = require('./reviews.service');

const MAX_DRAFTS = 10;
// Thời hạn hiển thị của bài khi duyệt / gia hạn (bước 8, 9, 13 dùng chung)
const POST_LIFETIME_DAYS = 30;
// Chỉ gia hạn được khi bài đã hết hạn hoặc còn từ ngần này ngày trở xuống
const RENEW_WINDOW_DAYS = 7;

// Hết hạn tính theo expires_at, không chờ job định kỳ đổi listing_status sang 'expired'
const IS_EXPIRED = `(rp.moderation_status = 'approved'
  AND (rp.listing_status = 'expired' OR COALESCE(rp.expires_at <= NOW(), FALSE)))`;
const CAN_RENEW = `(rp.moderation_status = 'approved' AND (rp.listing_status = 'expired'
  OR COALESCE(rp.expires_at <= NOW() + make_interval(days => ${RENEW_WINDOW_DAYS}), FALSE)))`;

// Tên trường JSON (camelCase) -> cột room_posts (snake_case). Các trường bước 1-4.
// provinceCode/wardCode/addressText do resolveLocation xử lý riêng (phải kiểm tra cùng nhau).
// Tên cột chỉ lấy từ object này (không lấy từ input) nên ghép vào câu UPDATE vẫn an toàn.
const POST_FIELDS = {
  postKind: 'post_kind',
  title: 'title',
  description: 'description',
  roomType: 'room_type',
  monthlyRent: 'monthly_rent',
  depositAmount: 'deposit_amount',
  areaM2: 'area_m2',
  utilityCostNote: 'utility_cost_note',
  availableFrom: 'available_from',
  currentOccupants: 'current_occupants',
  seekingRoommates: 'seeking_roommates',
  preferredGender: 'preferred_gender',
  smokingAllowed: 'smoking_allowed',
  petsAllowed: 'pets_allowed',
  roommateExpectations: 'roommate_expectations',
  contactPhone: 'contact_phone',
  allowZalo: 'allow_zalo',
  allowCall: 'allow_call',
  streetAddress: 'street_address',
  latitude: 'latitude',
  longitude: 'longitude',
};

// Trường không được xóa trống khi bài không còn là nháp -> tên hiển thị.
// Gồm các cột trong CHECK chk_room_posts_complete_when_submitted, cộng phường và vị trí ghim (DB không kiểm tra).
const REQUIRED_WHEN_SUBMITTED = {
  title: 'Tiêu đề',
  description: 'Mô tả',
  contactPhone: 'Số điện thoại liên hệ',
  provinceCode: 'Tỉnh/thành',
  wardCode: 'Phường/xã',
  streetAddress: 'Số nhà, tên đường',
  latitude: 'Vị trí ghim trên bản đồ',
  longitude: 'Vị trí ghim trên bản đồ',
};

// Lấy bài của chính mình (chưa xóa). Không phải chủ thì báo 404, không lộ bài người khác.
// forUpdate = true: khóa dòng trong transaction để hai request lưu cùng lúc không đè nhau.
async function getOwnPostRow(postId, userId, client = db, forUpdate = false) {
  const { rows } = await client.query(
    `SELECT post_id, moderation_status, allow_zalo, allow_call, contact_phone,
            province_code, ward_code, street_address,
            post_kind, seeking_roommates, current_occupants FROM room_posts
      WHERE post_id = $1 AND owner_id = $2 AND deleted_at IS NULL
      ${forUpdate ? 'FOR UPDATE' : ''}`, [postId, userId]);
  if (!rows[0]) throw AppError.notFound('Không tìm thấy bài đăng');
  return rows[0];
}

// POST /me/room-posts: tạo bản nháp rỗng, điền sẵn SĐT liên hệ từ hồ sơ
async function createDraft(userId) {
  return db.withTransaction(async (c) => {
    // Khóa theo user để hai request tạo nháp cùng lúc không vượt giới hạn
    await c.query('SELECT 1 FROM users WHERE user_id = $1 FOR UPDATE', [userId]);
    const { rows: [{ count }] } = await c.query(
      `SELECT COUNT(*)::int AS count FROM room_posts
        WHERE owner_id = $1 AND moderation_status = 'draft' AND deleted_at IS NULL`, [userId]);
    if (count >= MAX_DRAFTS) {
      throw new AppError(409, 'TOO_MANY_DRAFTS',
        `Bạn đang có ${count} bản nháp. Hãy hoàn thành hoặc bỏ bớt trước khi tạo bài mới.`);
    }
    // SĐT hồ sơ (9-15 số) chỉ được điền sẵn khi chuẩn hóa xong là đúng 10 số
    const { rows: [user] } = await c.query('SELECT phone_number FROM users WHERE user_id = $1', [userId]);
    const profilePhone = normalizePhone(user && user.phone_number);
    const { rows } = await c.query(
      `INSERT INTO room_posts (owner_id, contact_phone) VALUES ($1, $2)
       RETURNING post_id`, [userId, isValidPhone(profilePhone) ? profilePhone : null]);
    return getMyPost(rows[0].post_id, userId, c);
  });
}

// Bài đầy đủ, dùng chung cho chủ bài và admin (admin.service.js); nơi gọi tự thêm WHERE
const POST_DETAIL_SELECT = `
  SELECT rp.*, p.province_name, w.ward_name,
         -- DATE đổi thành chuỗi ngay trong SQL; để pg tự đổi sang Date của JS sẽ lệch múi giờ
         to_char(rp.available_from, 'YYYY-MM-DD') AS available_from_text,
         ${IS_EXPIRED} AS is_expired, ${CAN_RENEW} AS can_renew
    FROM room_posts rp
    LEFT JOIN provinces p ON p.province_code = rp.province_code
    LEFT JOIN wards w ON w.ward_code = rp.ward_code`;

// GET /me/room-posts/:postId: đủ dữ liệu để mở lại form, màn xem trước, màn sửa bài
async function getMyPost(postId, userId, client = db) {
  const { rows } = await client.query(
    `${POST_DETAIL_SELECT}
      WHERE rp.post_id = $1 AND rp.owner_id = $2 AND rp.deleted_at IS NULL`, [postId, userId]);
  if (!rows[0]) throw AppError.notFound('Không tìm thấy bài đăng');
  const post = await buildPostDetail(rows[0], client);
  const { rows: [stats] } = await client.query(
    'SELECT interested_count, saved_count FROM my_post_stats WHERE post_id = $1', [postId]);
  const rating = await getRatingSummary(postId, client);
  return {
    ...post,
    firstPublishedAt: rows[0].first_published_at,
    expiresAt: rows[0].expires_at,
    isExpired: rows[0].is_expired,
    canRenew: rows[0].can_renew,
    interestedCount: stats.interested_count,
    savedCount: stats.saved_count,
    // B5: điểm đánh giá (không tính đánh giá đã xóa / bị ẩn); chưa có thì averageRating = null
    averageRating: rating.averageRating,
    ratingCount: rating.ratingCount,
  };
}

// Dòng của POST_DETAIL_SELECT -> object JSON, kèm tiện ích và ảnh
async function buildPostDetail(r, client = db) {
  const postId = r.post_id;
  // Chạy lần lượt, không dùng Promise.all: client có thể là client của transaction,
  // và pg không cho chạy song song nhiều câu trên cùng một client.
  const amenities = await client.query(
    `SELECT a.amenity_code FROM room_post_amenities rpa
       JOIN amenities a ON a.amenity_id = rpa.amenity_id
      WHERE rpa.post_id = $1 ORDER BY a.display_order, a.amenity_id`, [postId]);
  const images = await listImages(postId, client);
  const videos = await listVideos(postId, client); // B6

  return {
    postId: r.post_id,
    postKind: r.post_kind, // 'roommate' | 'landlord'
    // bước 1
    title: r.title,
    description: r.description,
    roomType: r.room_type,
    seekingRoommates: r.seeking_roommates,
    availableFrom: r.available_from_text, // "2026-12-15"
    // bước 2
    monthlyRent: r.monthly_rent,
    depositAmount: r.deposit_amount,
    areaM2: r.area_m2,
    utilityCostNote: r.utility_cost_note,
    currentOccupants: r.current_occupants,
    amenityCodes: amenities.rows.map((a) => a.amenity_code),
    // bước 3
    preferredGender: r.preferred_gender,
    preferredOccupations: normalizeOccupations(r.preferred_occupations || []), // thứ tự cố định
    preferredOccupation: r.preferred_occupation, // cũ, giữ cho tới khi C chuyển xong
    smokingAllowed: r.smoking_allowed,
    petsAllowed: r.pets_allowed,
    roommateExpectations: r.roommate_expectations,
    contactPhone: r.contact_phone,
    allowZalo: r.allow_zalo,
    allowCall: r.allow_call,
    // bước 4
    provinceCode: r.province_code,
    provinceName: r.province_name,
    wardCode: r.ward_code,
    wardName: r.ward_name,
    streetAddress: r.street_address,
    addressText: r.address_text,
    latitude: r.latitude,
    longitude: r.longitude,
    landmarkId: r.landmark_id, // chỉ đọc, app không gửi
    // bước 5
    images,
    videos, // B6: [{ videoId, videoUrl, thumbnailUrl, durationSec, displayOrder }]
    // trạng thái
    draftStep: r.draft_step,
    moderationStatus: r.moderation_status,
    listingStatus: r.listing_status,
    rejectionReason: r.rejection_reason,
    createdAt: r.created_at,
    updatedAt: r.updated_at,
  };
}

// Ảnh của bài theo thứ tự hiển thị (getMyPost và các API ảnh ở images.service.js dùng chung)
async function listImages(postId, client = db) {
  const { rows } = await client.query(
    `SELECT image_id, image_url, display_order, is_cover, caption FROM post_images
      WHERE post_id = $1 ORDER BY display_order`, [postId]);
  return rows.map((i) => ({
    imageId: i.image_id, imageUrl: i.image_url, displayOrder: i.display_order,
    isCover: i.is_cover, caption: i.caption,
  }));
}

// B6: video của bài theo thứ tự hiển thị
async function listVideos(postId, client = db) {
  const { rows } = await client.query(
    `SELECT video_id, video_url, thumbnail_url, duration_sec, display_order FROM post_videos
      WHERE post_id = $1 ORDER BY display_order`, [postId]);
  return rows.map((v) => ({
    videoId: v.video_id, videoUrl: v.video_url, thumbnailUrl: v.thumbnail_url,
    durationSec: v.duration_sec, displayOrder: v.display_order,
  }));
}

// PATCH /me/room-posts/:postId: lưu các trường của một bước (chỉ trường nào gửi lên mới đổi)
async function updateMyPost(postId, userId, input) {
  return db.withTransaction(async (c) => {
    const post = await getOwnPostRow(postId, userId, c, true);

    // Ghép giá trị mới với giá trị đang lưu: không cho tắt cả Zalo lẫn gọi điện
    const allowZalo = input.allowZalo ?? post.allow_zalo;
    const allowCall = input.allowCall ?? post.allow_call;
    if (!allowZalo && !allowCall) {
      throw AppError.validation([{ field: 'allowCall', message: 'Cần bật ít nhất một cách liên hệ (Zalo hoặc gọi điện)' }]);
    }

    // Loại bài và số người: gộp giá trị mới với giá trị đang lưu rồi kiểm tra theo loại bài
    const postKind = input.postKind ?? post.post_kind;
    const kindErrors = [];
    if (input.postKind !== undefined && input.postKind !== post.post_kind && post.moderation_status !== 'draft') {
      kindErrors.push({ field: 'postKind', message: 'Chỉ đổi được loại bài khi bài còn là bản nháp' });
    }
    const seekingRoommates = input.seekingRoommates ?? post.seeking_roommates;
    if (postKind === 'roommate' && seekingRoommates > 10) {
      kindErrors.push({ field: 'seekingRoommates', message: 'Bài người ở ghép tối đa 10 người' });
    }
    // Chỉ kiểm tra khi có gửi: bài cũ có số lớn vẫn sửa được các trường khác
    if (postKind === 'roommate' && input.currentOccupants != null && input.currentOccupants > 10) {
      kindErrors.push({ field: 'currentOccupants', message: 'Bài người ở ghép tối đa 10 người đang ở' });
    }
    if (kindErrors.length) throw AppError.validation(kindErrors);

    // Bài đã gửi duyệt/đã duyệt phải đủ thông tin (CHECK chk_room_posts_complete_when_submitted):
    // chặn trước việc xóa trống các trường bắt buộc để trả thông báo dễ hiểu thay vì lỗi CHECK của DB
    if (post.moderation_status !== 'draft') {
      const cleared = Object.keys(REQUIRED_WHEN_SUBMITTED).filter((key) => input[key] === null);
      if (cleared.length) {
        throw AppError.validation(cleared.map((key) => ({
          field: key, message: `${REQUIRED_WHEN_SUBMITTED[key]} không được để trống với bài đã gửi duyệt`,
        })));
      }
    }

    const sets = [];
    const values = [postId];
    const setColumn = (column, value) => {
      values.push(value);
      sets.push(`${column} = $${values.length}`);
    };
    // SĐT cũ lưu dạng "+84..." (trước khi bắt buộc 10 số): gửi lại cùng số ở dạng "0..." thì không ghi,
    // tránh trigger coi là đổi SĐT và đưa bài đã duyệt về chờ duyệt.
    const samePhone = input.contactPhone != null
      && input.contactPhone === normalizePhone(post.contact_phone);
    for (const [key, column] of Object.entries(POST_FIELDS)) {
      if (key === 'contactPhone' && samePhone) continue;
      // Bài chủ nhà không dùng "Số người đang ở": bỏ qua giá trị app gửi lên
      if (key === 'currentOccupants' && postKind === 'landlord') continue;
      if (input[key] !== undefined) setColumn(column, input[key]);
    }
    if (postKind === 'landlord' && post.current_occupants !== null) setColumn('current_occupants', null);
    // Đối tượng: ghi mảng (đã bỏ trùng, sắp thứ tự) và cột cũ cùng lúc
    const occupations = input.preferredOccupations !== undefined
      ? normalizeOccupations(input.preferredOccupations)
      : input.preferredOccupation !== undefined ? fromLegacyOccupation(input.preferredOccupation) : undefined;
    if (occupations !== undefined) {
      setColumn('preferred_occupations', occupations);
      setColumn('preferred_occupation', legacyOccupation(occupations));
    }
    const location = await resolveLocation(post, input, c);
    if (location) {
      setColumn('province_code', location.provinceCode);
      setColumn('ward_code', location.wardCode);
      setColumn('address_text', location.addressText);
    }
    // draft_step chỉ có nghĩa khi còn là bản nháp
    if (input.draftStep !== undefined && post.moderation_status === 'draft') {
      values.push(input.draftStep);
      sets.push(`draft_step = $${values.length}`);
    }
    if (sets.length) {
      await c.query(`UPDATE room_posts SET ${sets.join(', ')} WHERE post_id = $1`, values);
    }

    if (input.amenityCodes !== undefined) {
      await replaceAmenities(postId, input.amenityCodes, c);
      // Chỉ đổi tiện ích thì room_posts không bị UPDATE, trigger không chạy: tự cập nhật updated_at
      if (!sets.length) await c.query('UPDATE room_posts SET updated_at = NOW() WHERE post_id = $1', [postId]);
    }
    const requiresReapproval = await logIfSentBack(postId, userId, post.moderation_status, c);
    return { ...await getMyPost(postId, userId, c), requiresReapproval };
  });
}

/**
 * Gọi sau khi sửa nội dung hoặc ảnh, trong cùng transaction. Trigger của DB tự đưa bài đã duyệt về 'pending'
 * khi sửa phần quan trọng; ở đây ghi lịch sử và cho app biết để báo người dùng.
 */
async function logIfSentBack(postId, userId, statusBefore, c) {
  if (statusBefore !== 'approved') return false;
  const { rows } = await c.query('SELECT moderation_status FROM room_posts WHERE post_id = $1', [postId]);
  if (rows[0].moderation_status !== 'pending') return false;
  await c.query(
    `INSERT INTO post_moderation_logs (post_id, actor_id, action) VALUES ($1, $2, 'material_edit_submitted')`,
    [postId, userId]);
  return true;
}

/**
 * Bước 4: kiểm tra tỉnh/phường trước khi UPDATE và ghép lại address_text.
 * Trả null nếu input không đụng tới tỉnh, phường, đường (không cần đổi gì).
 * Khóa ngoại (province_code, ward_code) bỏ qua kiểm tra khi một cột NULL, nên các luật dưới
 * phải tự giữ: không có tỉnh thì không có phường, phường luôn thuộc tỉnh đang lưu.
 */
async function resolveLocation(post, input, c) {
  const { provinceCode: inProvince, wardCode: inWard, streetAddress: inStreet } = input;
  if (inProvince === undefined && inWard === undefined && inStreet === undefined) return null;

  const provinceCode = inProvince !== undefined ? inProvince : post.province_code;
  let wardCode;
  if (provinceCode === null) {
    wardCode = null;                                   // bỏ tỉnh thì bỏ luôn phường
  } else if (inWard !== undefined) {
    wardCode = inWard;
  } else {
    // Đổi sang tỉnh khác mà không gửi phường: phường cũ không còn đúng
    wardCode = provinceCode === post.province_code ? post.ward_code : null;
  }
  // Bài đã gửi duyệt / đã đăng không được mất phường (kể cả khi đổi tỉnh mà không gửi phường mới).
  // Chỉ chặn khi đang có phường: bài cũ chưa có phường vẫn sửa được số nhà.
  if (wardCode === null && post.ward_code !== null && post.moderation_status !== 'draft') {
    throw AppError.validation([{ field: 'wardCode', message: 'Phường/xã không được để trống với bài đã gửi duyệt' }]);
  }
  const street = inStreet !== undefined ? inStreet : post.street_address;

  let provinceName = null;
  if (provinceCode !== null) {
    const { rows } = await c.query('SELECT province_name FROM provinces WHERE province_code = $1', [provinceCode]);
    if (!rows[0]) throw AppError.validation([{ field: 'provinceCode', message: 'Tỉnh/thành không hợp lệ' }]);
    provinceName = rows[0].province_name;
  } else if (inWard) {
    throw AppError.validation([{ field: 'wardCode', message: 'Vui lòng chọn tỉnh/thành trước' }]);
  }

  let wardName = null;
  if (wardCode !== null) {
    const { rows } = await c.query(
      'SELECT ward_name, province_code FROM wards WHERE ward_code = $1', [wardCode]);
    if (!rows[0]) throw AppError.validation([{ field: 'wardCode', message: 'Phường/xã không hợp lệ' }]);
    if (rows[0].province_code !== provinceCode) {
      throw AppError.validation([{ field: 'wardCode', message: 'Phường/xã không thuộc tỉnh đã chọn' }]);
    }
    wardName = rows[0].ward_name;
  }

  const addressText = [street, wardName, provinceName].filter(Boolean).join(', ') || null;
  return { provinceCode, wardCode, addressText };
}

// Thay toàn bộ tiện ích của bài bằng danh sách mới (gửi [] để bỏ hết)
async function replaceAmenities(postId, codes, c) {
  const unique = [...new Set(codes)];
  const { rows } = await c.query(
    'SELECT amenity_id, amenity_code FROM amenities WHERE amenity_code = ANY($1) AND is_active', [unique]);
  if (rows.length !== unique.length) {
    const known = new Set(rows.map((r) => r.amenity_code));
    throw AppError.validation(unique.filter((code) => !known.has(code))
      .map((code) => ({ field: 'amenityCodes', message: `Tiện ích không tồn tại: ${code}` })));
  }
  await c.query('DELETE FROM room_post_amenities WHERE post_id = $1', [postId]);
  if (rows.length) {
    await c.query(
      `INSERT INTO room_post_amenities (post_id, amenity_id)
       SELECT $1, UNNEST($2::smallint[])`, [postId, rows.map((r) => r.amenity_id)]);
  }
}

// GET /me/room-posts: màn Bản nháp (moderationStatus=draft) và Bài của tôi (group=active: mọi bài không phải nháp)
async function listMyPosts(userId, { moderationStatus, group }, { limit, offset }) {
  const params = [userId];
  let filter = '';
  if (moderationStatus) {
    params.push(moderationStatus);
    filter = `AND rp.moderation_status = $${params.length}`;
  }
  if (group) filter += ` AND rp.moderation_status ${group === 'draft' ? '=' : '<>'} 'draft'`;
  const where = `WHERE rp.owner_id = $1 AND rp.deleted_at IS NULL ${filter}`;

  const [{ rows }, { rows: [{ total }] }] = await Promise.all([
    db.query(
      `SELECT rp.post_id, rp.post_kind, rp.title, rp.monthly_rent, rp.address_text, rp.draft_step,
              rp.moderation_status, rp.listing_status, rp.updated_at,
              rp.first_published_at, rp.expires_at, rp.rejection_reason,
              ${IS_EXPIRED} AS is_expired, ${CAN_RENEW} AS can_renew,
              s.interested_count, s.saved_count,
              (SELECT image_url FROM post_images pi WHERE pi.post_id = rp.post_id
                ORDER BY is_cover DESC, display_order LIMIT 1) AS cover_image_url
         FROM room_posts rp JOIN my_post_stats s ON s.post_id = rp.post_id ${where}
        ORDER BY rp.updated_at DESC, rp.post_id
        LIMIT $${params.length + 1} OFFSET $${params.length + 2}`, [...params, limit, offset]),
    db.query(`SELECT COUNT(*)::int AS total FROM room_posts rp ${where}`, params),
  ]);

  const items = rows.map((r) => ({
    postId: r.post_id,
    postKind: r.post_kind,       // 'landlord' -> nhãn "Chủ nhà cho thuê"
    title: r.title,              // null -> app hiện "Bài đăng chưa đặt tiêu đề"
    monthlyRent: r.monthly_rent,
    addressText: r.address_text, // null -> app hiện "Chưa chọn khu vực"
    coverImageUrl: r.cover_image_url,
    draftStep: r.draft_step,     // "BƯỚC 2/5", nút "Tiếp tục chỉnh sửa" mở đúng bước này
    moderationStatus: r.moderation_status,
    listingStatus: r.listing_status,
    updatedAt: r.updated_at,     // "Vừa lưu", "Hôm qua"
    firstPublishedAt: r.first_published_at,
    expiresAt: r.expires_at,
    isExpired: r.is_expired,
    canRenew: r.can_renew,
    rejectionReason: r.rejection_reason,
    interestedCount: r.interested_count,
    savedCount: r.saved_count,
  }));
  return { items, total };
}

// GET /me/room-posts/stats: ba ô số đầu màn Bài của tôi (không tính bản nháp)
async function getMyStats(userId) {
  const { rows: [r] } = await db.query(
    `SELECT COUNT(*)::int AS total_posts,
            COALESCE(SUM(s.interested_count), 0)::int AS interested_total,
            (COUNT(*) FILTER (WHERE rp.moderation_status = 'approved' AND rp.listing_status = 'searching'
                                AND NOT ${IS_EXPIRED}))::int AS active_count
       FROM room_posts rp JOIN my_post_stats s ON s.post_id = rp.post_id
      WHERE rp.owner_id = $1 AND rp.deleted_at IS NULL AND rp.moderation_status <> 'draft'`, [userId]);
  return { totalPosts: r.total_posts, interestedTotal: r.interested_total, activeCount: r.active_count };
}

// Khóa bài đã duyệt để đổi trạng thái hiển thị / gia hạn
async function lockApprovedPost(postId, userId, c) {
  const { rows } = await c.query(
    `SELECT rp.moderation_status, ${IS_EXPIRED} AS is_expired, ${CAN_RENEW} AS can_renew,
            to_char(rp.expires_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY') AS expires_text
       FROM room_posts rp
      WHERE rp.post_id = $1 AND rp.owner_id = $2 AND rp.deleted_at IS NULL FOR UPDATE`, [postId, userId]);
  if (!rows[0]) throw AppError.notFound('Không tìm thấy bài đăng');
  if (rows[0].moderation_status !== 'approved') {
    throw new AppError(409, 'NOT_APPROVED', 'Chỉ thực hiện được với bài đã được duyệt');
  }
  return rows[0];
}

// PATCH /me/room-posts/:postId/listing-status: Đang tìm / Đã đủ người / Đã ẩn. Không cần duyệt lại.
async function setListingStatus(postId, userId, listingStatus) {
  return db.withTransaction(async (c) => {
    const post = await lockApprovedPost(postId, userId, c);
    if (listingStatus === 'searching' && post.is_expired) {
      throw new AppError(409, 'POST_EXPIRED', 'Bài đã hết hạn, hãy gia hạn');
    }
    await c.query('UPDATE room_posts SET listing_status = $2 WHERE post_id = $1', [postId, listingStatus]);
    return getMyPost(postId, userId, c);
  });
}

/**
 * POST /me/room-posts/:postId/renew: thêm POST_LIFETIME_DAYS ngày.
 * Bài đã hết hạn thì về 'searching'. Riêng bài 'hidden' (chủ bài đang ẩn) và 'filled' (đã đủ người) giữ
 * nguyên trạng thái khi gia hạn: gia hạn không tự mở lại bài chủ bài đã chủ động đóng; muốn mở thì dùng
 * "Mở lại tin" (PATCH listing-status = searching).
 */
async function renewPost(postId, userId) {
  return db.withTransaction(async (c) => {
    const post = await lockApprovedPost(postId, userId, c);
    if (!post.can_renew) {
      throw new AppError(409, 'RENEW_TOO_EARLY', post.expires_text
        ? `Bài còn hạn đến ${post.expires_text}, chỉ gia hạn được khi còn từ ${RENEW_WINDOW_DAYS} ngày trở xuống`
        : 'Bài này không có thời hạn nên không cần gia hạn');
    }
    await c.query(
      `UPDATE room_posts
          SET expires_at = GREATEST(expires_at, NOW()) + make_interval(days => $2::int),
              listing_status = CASE WHEN $3::boolean AND listing_status NOT IN ('hidden', 'filled') THEN 'searching'
                                    ELSE listing_status END,
              expiry_reminded_at = NULL
        WHERE post_id = $1`, [postId, POST_LIFETIME_DAYS, post.is_expired]);
    return getMyPost(postId, userId, c);
  });
}

/**
 * POST /me/room-posts/:postId/submit: gửi duyệt (bản nháp hoặc bài bị từ chối).
 * Thiếu gì thì trả 422 POST_INCOMPLETE kèm MỌI thiếu sót, mỗi mục có step để app nhảy tới đúng bước.
 */
async function submitPost(postId, userId) {
  // require tại chỗ: tránh vòng phụ thuộc khi module discovery nạp sau
  const { isPostTestComplete } = require('../discovery/quiz.service');
  return db.withTransaction(async (c) => {
    const { rows } = await c.query(
      `SELECT rp.*,
              -- So ngày theo giờ Việt Nam (máy chủ có thể chạy UTC)
              (rp.available_from < (NOW() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date) AS available_in_past,
              (SELECT COUNT(*)::int FROM post_images pi WHERE pi.post_id = rp.post_id) AS image_count
         FROM room_posts rp
        WHERE rp.post_id = $1 AND rp.owner_id = $2 AND rp.deleted_at IS NULL
        FOR UPDATE OF rp`, [postId, userId]);
    const p = rows[0];
    if (!p) throw AppError.notFound('Không tìm thấy bài đăng');
    if (p.moderation_status === 'pending') {
      throw new AppError(409, 'ALREADY_SUBMITTED', 'Bài đã được gửi duyệt, vui lòng chờ');
    }
    if (p.moderation_status === 'approved') {
      throw new AppError(409, 'ALREADY_APPROVED', 'Bài đã được duyệt');
    }

    const issues = [];
    const need = (ok, field, step, message) => { if (!ok) issues.push({ field, step, message }); };
    const filled = (v) => v != null && String(v).trim() !== '';
    // bước 1
    need(filled(p.title), 'title', 1, 'Chưa có tiêu đề');
    need(filled(p.description), 'description', 1, 'Chưa có mô tả phòng');
    need(filled(p.room_type), 'roomType', 1, 'Chưa chọn loại phòng');
    need(!p.available_in_past, 'availableFrom', 1, 'Ngày chuyển vào đã qua, hãy chọn lại');
    // bước 2
    need(p.monthly_rent != null && p.monthly_rent > 0, 'monthlyRent', 2, 'Chưa nhập giá thuê');
    // bước 3
    need(filled(p.contact_phone), 'contactPhone', 3, 'Chưa có số điện thoại liên hệ');
    // bước 4
    need(filled(p.province_code), 'provinceCode', 4, 'Chưa chọn tỉnh/thành');
    need(filled(p.ward_code), 'wardCode', 4, 'Chưa chọn phường/xã');
    need(filled(p.street_address), 'streetAddress', 4, 'Chưa nhập số nhà, tên đường');
    need(p.latitude != null && p.longitude != null, 'location', 4, 'Chưa ghim vị trí trên bản đồ');
    // bước 5
    need(p.image_count > 0, 'images', 5, 'Cần ít nhất 1 ảnh');
    // bước 6: chỉ bài người ở ghép (bài chủ nhà không có bài test nếp sinh hoạt)
    if (p.post_kind !== 'landlord') {
      need(await isPostTestComplete(postId, c), 'roomTest', 6, 'Chưa làm xong bài test của phòng');
    }
    if (issues.length) throw new AppError(422, 'POST_INCOMPLETE', 'Bài đăng còn thiếu thông tin', issues);

    await c.query(
      `UPDATE room_posts
          SET moderation_status = 'pending', submitted_at = NOW(),
              rejection_reason = NULL, reviewed_by = NULL, reviewed_at = NULL
        WHERE post_id = $1`, [postId]);
    await c.query(
      `INSERT INTO post_moderation_logs (post_id, actor_id, action) VALUES ($1, $2, 'submitted')`,
      [postId, userId]);
    return getMyPost(postId, userId, c);
  });
}

// DELETE /me/room-posts/:postId. Bản nháp: xóa hẳn vì chưa từng hiển thị. Bài đã gửi duyệt / đã đăng: xóa mềm
// (còn báo cáo, lịch sử duyệt trỏ tới), nhưng ảnh thì xóa thật.
async function deleteMyPost(postId, userId) {
  const fileUrls = await db.withTransaction(async (c) => {
    const post = await getOwnPostRow(postId, userId, c, true);
    const { rows } = await c.query('SELECT image_url FROM post_images WHERE post_id = $1', [postId]);
    const { rows: videos } = await c.query(
      'SELECT video_url, thumbnail_url FROM post_videos WHERE post_id = $1', [postId]);
    if (post.moderation_status === 'draft') {
      // post_images, post_videos, room_post_amenities, post_lifestyle_answers tự xóa theo (ON DELETE CASCADE)
      await c.query('DELETE FROM room_posts WHERE post_id = $1', [postId]);
    } else {
      // deleted_at trước, ảnh / video sau: trigger duyệt lại bỏ qua bài đã xóa
      await c.query('UPDATE room_posts SET deleted_at = NOW() WHERE post_id = $1', [postId]);
      await c.query('DELETE FROM post_images WHERE post_id = $1', [postId]);
      await c.query('DELETE FROM post_videos WHERE post_id = $1', [postId]);
    }
    return [...rows.map((r) => r.image_url), ...videos.flatMap((v) => [v.video_url, v.thumbnail_url])];
  });
  // Xóa file sau khi DB đã xóa xong; B6: xóa luôn thư mục video của bài
  await removeUploadedFiles(fileUrls);
  await removeUploadDir(`posts/${postId}/videos`);
}

module.exports = {
  createDraft, getMyPost, updateMyPost, listMyPosts, deleteMyPost, getOwnPostRow, listImages, listVideos, submitPost,
  getMyStats, setListingStatus, renewPost, logIfSentBack,
  POST_DETAIL_SELECT, buildPostDetail, POST_LIFETIME_DAYS,
};
