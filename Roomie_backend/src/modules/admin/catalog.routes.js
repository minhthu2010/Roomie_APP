const router = require('express').Router();
const { z } = require('zod');
const db = require('../../db');
const validate = require('../../common/validate');
const AppError = require('../../common/AppError');
const { ok, getPaging, paged } = require('../../common/response');
const { logAction } = require('./audit');

const id = z.coerce.number().int().positive();
const optText = (max) => z.string().trim().max(max).nullish().transform((v) => v || null);
const LANDMARK_TYPES = ['university', 'workplace', 'supermarket', 'bus_stop', 'hospital', 'other'];

// ---------- Trường học / địa điểm (landmarks) ----------
// Không xóa hẳn (hồ sơ và bài đăng có thể đang gắn với trường): ẩn bằng isActive = false.

function mapLandmark(l) {
  return {
    landmarkId: l.landmark_id,
    landmarkType: l.landmark_type,
    name: l.name,
    shortName: l.short_name,
    subtitle: l.subtitle,
    addressText: l.address_text,
    provinceCode: l.province_code,
    provinceName: l.province_name,
    wardCode: l.ward_code,
    wardName: l.ward_name,
    latitude: Number(l.latitude),
    longitude: Number(l.longitude),
    isActive: l.is_active,
    source: l.source_ref ? 'osm' : 'manual',
    roomCount: l.room_count != null ? Number(l.room_count) : undefined,
  };
}

const LANDMARK_SELECT = `
  SELECT l.*, p.province_name, w.ward_name,
         (SELECT COUNT(*) FROM room_posts r WHERE r.landmark_id = l.landmark_id) AS room_count
    FROM landmarks l
    JOIN provinces p ON p.province_code = l.province_code
    LEFT JOIN wards w ON w.ward_code = l.ward_code`;

router.get('/admin/landmarks',
  validate({
    query: z.object({
      q: z.string().trim().max(100).optional(),
      type: z.enum(LANDMARK_TYPES).optional(),
      provinceCode: z.string().max(10).optional(),
      active: z.enum(['true', 'false']).optional(),
    }).passthrough(),
  }),
  async (req, res) => {
    const paging = getPaging(req.query, 100);
    const { q, type, provinceCode, active } = req.valid.query;
    const params = [];
    const conds = [];
    if (type) { params.push(type); conds.push(`l.landmark_type = $${params.length}`); }
    if (provinceCode) { params.push(provinceCode); conds.push(`l.province_code = $${params.length}`); }
    if (active) { params.push(active === 'true'); conds.push(`l.is_active = $${params.length}`); }
    // Mỗi từ đều phải có trong tên / tên viết tắt / địa chỉ ("kinh te hcm" khớp "Đại học Kinh tế TP.HCM")
    for (const word of (q || '').split(/\s+/).filter(Boolean).slice(0, 6)) {
      params.push(`%${word}%`);
      conds.push(`immutable_unaccent(l.name || ' ' || COALESCE(l.short_name, '') || ' ' || COALESCE(l.address_text, ''))
                   ILIKE immutable_unaccent($${params.length})`);
    }
    const where = conds.length ? `WHERE ${conds.join(' AND ')}` : '';
    const [list, count] = await Promise.all([
      db.query(`${LANDMARK_SELECT} ${where} ORDER BY l.is_active DESC, l.name
                LIMIT $${params.length + 1} OFFSET $${params.length + 2}`, [...params, paging.limit, paging.offset]),
      db.query(`SELECT COUNT(*) AS total FROM landmarks l ${where}`, params),
    ]);
    paged(res, list.rows.map(mapLandmark), paging, Number(count.rows[0].total));
  });

const landmarkBody = z.object({
  landmarkType: z.enum(LANDMARK_TYPES),
  name: z.string().trim().min(1, 'Nhập tên').max(200),
  shortName: optText(50),
  subtitle: optText(150),
  addressText: optText(300),
  provinceCode: z.string().trim().min(1, 'Chọn tỉnh/thành').max(10),
  wardCode: optText(10),
  latitude: z.coerce.number().min(8).max(24, 'Vĩ độ phải nằm trong Việt Nam'),
  longitude: z.coerce.number().min(102).max(110, 'Kinh độ phải nằm trong Việt Nam'),
  isActive: z.boolean().default(true),
});

async function checkWard(provinceCode, wardCode) {
  if (!wardCode) return;
  const { rows } = await db.query('SELECT 1 FROM wards WHERE ward_code = $1 AND province_code = $2', [wardCode, provinceCode]);
  if (!rows[0]) throw AppError.badRequest('Phường/xã không thuộc tỉnh/thành đã chọn');
}

router.post('/admin/landmarks',
  validate({ body: landmarkBody }),
  async (req, res) => {
    const b = req.valid.body;
    await checkWard(b.provinceCode, b.wardCode);
    const { rows } = await db.query(
      `INSERT INTO landmarks (landmark_type, name, short_name, subtitle, address_text, province_code, ward_code,
              latitude, longitude, is_active)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10) RETURNING landmark_id`,
      [b.landmarkType, b.name, b.shortName, b.subtitle, b.addressText, b.provinceCode, b.wardCode,
        b.latitude, b.longitude, b.isActive]);
    await logAction(null, req.user.userId, 'landmark_create', 'landmark', rows[0].landmark_id, { name: b.name });
    const { rows: out } = await db.query(`${LANDMARK_SELECT} WHERE l.landmark_id = $1`, [rows[0].landmark_id]);
    ok(res, mapLandmark(out[0]), 201);
  });

router.put('/admin/landmarks/:landmarkId',
  validate({ params: z.object({ landmarkId: id }), body: landmarkBody }),
  async (req, res) => {
    const b = req.valid.body;
    const { landmarkId } = req.valid.params;
    await checkWard(b.provinceCode, b.wardCode);
    const { rowCount } = await db.query(
      `UPDATE landmarks SET landmark_type = $2, name = $3, short_name = $4, subtitle = $5, address_text = $6,
              province_code = $7, ward_code = $8, latitude = $9, longitude = $10, is_active = $11
        WHERE landmark_id = $1`,
      [landmarkId, b.landmarkType, b.name, b.shortName, b.subtitle, b.addressText, b.provinceCode, b.wardCode,
        b.latitude, b.longitude, b.isActive]);
    if (!rowCount) throw AppError.notFound('Không tìm thấy địa điểm');
    await logAction(null, req.user.userId, 'landmark_update', 'landmark', landmarkId, { name: b.name, isActive: b.isActive });
    const { rows } = await db.query(`${LANDMARK_SELECT} WHERE l.landmark_id = $1`, [landmarkId]);
    ok(res, mapLandmark(rows[0]));
  });

// Bật / ẩn nhanh từ danh sách
router.patch('/admin/landmarks/:landmarkId/active',
  validate({ params: z.object({ landmarkId: id }), body: z.object({ isActive: z.boolean() }) }),
  async (req, res) => {
    const { landmarkId } = req.valid.params;
    const { isActive } = req.valid.body;
    const { rowCount } = await db.query('UPDATE landmarks SET is_active = $2 WHERE landmark_id = $1', [landmarkId, isActive]);
    if (!rowCount) throw AppError.notFound('Không tìm thấy địa điểm');
    await logAction(null, req.user.userId, isActive ? 'landmark_show' : 'landmark_hide', 'landmark', landmarkId);
    ok(res, { landmarkId, isActive });
  });

// ---------- Tiện ích phòng ----------
// amenity_code được app dùng để lọc / hiện icon nên không cho đổi sau khi tạo.

function mapAmenity(a) {
  return {
    amenityId: a.amenity_id,
    code: a.amenity_code,
    name: a.amenity_name,
    iconKey: a.icon_key,
    displayOrder: a.display_order,
    isActive: a.is_active,
    roomCount: a.room_count != null ? Number(a.room_count) : undefined,
  };
}

router.get('/admin/amenities', async (req, res) => {
  const { rows } = await db.query(
    `SELECT a.*, (SELECT COUNT(*) FROM room_post_amenities r WHERE r.amenity_id = a.amenity_id) AS room_count
       FROM amenities a ORDER BY a.display_order, a.amenity_name`);
  ok(res, rows.map(mapAmenity));
});

const amenityFields = {
  name: z.string().trim().min(1, 'Nhập tên tiện ích').max(100),
  iconKey: optText(50),
  displayOrder: z.coerce.number().int().min(1).max(1000).default(100),
  isActive: z.boolean().default(true),
};

router.post('/admin/amenities',
  validate({
    body: z.object({
      code: z.string().trim().min(1).max(50).regex(/^[a-z0-9_]+$/, 'Chỉ dùng chữ thường không dấu, số và dấu _'),
      ...amenityFields,
    }),
  }),
  async (req, res) => {
    const b = req.valid.body;
    const { rows } = await db.query(
      `INSERT INTO amenities (amenity_code, amenity_name, icon_key, display_order, is_active)
       VALUES ($1, $2, $3, $4, $5) RETURNING *`,
      [b.code, b.name, b.iconKey, b.displayOrder, b.isActive]);
    await logAction(null, req.user.userId, 'amenity_create', 'amenity', rows[0].amenity_id, { code: b.code });
    ok(res, mapAmenity(rows[0]), 201);
  });

router.put('/admin/amenities/:amenityId',
  validate({ params: z.object({ amenityId: id }), body: z.object(amenityFields) }),
  async (req, res) => {
    const b = req.valid.body;
    const { amenityId } = req.valid.params;
    const { rows } = await db.query(
      `UPDATE amenities SET amenity_name = $2, icon_key = $3, display_order = $4, is_active = $5
        WHERE amenity_id = $1 RETURNING *`, [amenityId, b.name, b.iconKey, b.displayOrder, b.isActive]);
    if (!rows[0]) throw AppError.notFound('Không tìm thấy tiện ích');
    await logAction(null, req.user.userId, 'amenity_update', 'amenity', amenityId, { name: b.name, isActive: b.isActive });
    ok(res, mapAmenity(rows[0]));
  });

// Chỉ xóa được tiện ích chưa phòng nào dùng; đang dùng thì ẩn
router.delete('/admin/amenities/:amenityId',
  validate({ params: z.object({ amenityId: id }) }),
  async (req, res) => {
    const { amenityId } = req.valid.params;
    const { rows: used } = await db.query('SELECT COUNT(*) AS n FROM room_post_amenities WHERE amenity_id = $1', [amenityId]);
    if (Number(used[0].n) > 0) throw AppError.conflict(`Có ${used[0].n} phòng đang dùng tiện ích này, hãy ẩn thay vì xóa`);
    const { rows } = await db.query('DELETE FROM amenities WHERE amenity_id = $1 RETURNING amenity_code', [amenityId]);
    if (!rows[0]) throw AppError.notFound('Không tìm thấy tiện ích');
    await logAction(null, req.user.userId, 'amenity_delete', 'amenity', amenityId, { code: rows[0].amenity_code });
    ok(res, { deleted: true });
  });

// ---------- Câu hỏi thường gặp ----------

function mapFaq(f) {
  return {
    faqId: f.faq_id,
    question: f.question,
    answer: f.answer,
    displayOrder: f.display_order,
    isPublished: f.is_published,
    updatedAt: f.updated_at,
  };
}

const faqBody = z.object({
  question: z.string().trim().min(1, 'Nhập câu hỏi').max(500),
  answer: z.string().trim().min(1, 'Nhập câu trả lời').max(5000),
  displayOrder: z.coerce.number().int().min(1).max(1000).default(1),
  isPublished: z.boolean().default(true),
});

router.get('/admin/faqs', async (req, res) => {
  const { rows } = await db.query('SELECT * FROM faqs ORDER BY display_order, created_at');
  ok(res, rows.map(mapFaq));
});

router.post('/admin/faqs',
  validate({ body: faqBody }),
  async (req, res) => {
    const b = req.valid.body;
    const { rows } = await db.query(
      `INSERT INTO faqs (question, answer, display_order, is_published) VALUES ($1, $2, $3, $4) RETURNING *`,
      [b.question, b.answer, b.displayOrder, b.isPublished]);
    await logAction(null, req.user.userId, 'faq_create', 'faq', rows[0].faq_id);
    ok(res, mapFaq(rows[0]), 201);
  });

router.put('/admin/faqs/:faqId',
  validate({ params: z.object({ faqId: z.guid() }), body: faqBody }),
  async (req, res) => {
    const b = req.valid.body;
    const { faqId } = req.valid.params;
    const { rows } = await db.query(
      `UPDATE faqs SET question = $2, answer = $3, display_order = $4, is_published = $5, updated_at = NOW()
        WHERE faq_id = $1 RETURNING *`, [faqId, b.question, b.answer, b.displayOrder, b.isPublished]);
    if (!rows[0]) throw AppError.notFound('Không tìm thấy câu hỏi');
    await logAction(null, req.user.userId, 'faq_update', 'faq', faqId, { isPublished: b.isPublished });
    ok(res, mapFaq(rows[0]));
  });

router.delete('/admin/faqs/:faqId',
  validate({ params: z.object({ faqId: z.guid() }) }),
  async (req, res) => {
    const { faqId } = req.valid.params;
    const { rowCount } = await db.query('DELETE FROM faqs WHERE faq_id = $1', [faqId]);
    if (!rowCount) throw AppError.notFound('Không tìm thấy câu hỏi');
    await logAction(null, req.user.userId, 'faq_delete', 'faq', faqId);
    ok(res, { deleted: true });
  });

module.exports = router;
