const router = require('express').Router();
const { z } = require('zod');
const db = require('../../db');
const validate = require('../../common/validate');
const AppError = require('../../common/AppError');
const { ok } = require('../../common/response');
const { logAction } = require('./audit');

const id = z.coerce.number().int().positive();
const optText = (max) => z.string().trim().max(max).nullish().transform((v) => v || null);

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
