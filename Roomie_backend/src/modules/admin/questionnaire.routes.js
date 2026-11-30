const router = require('express').Router();
const { z } = require('zod');
const db = require('../../db');
const validate = require('../../common/validate');
const AppError = require('../../common/AppError');
const { ok } = require('../../common/response');
const { logAction } = require('./audit');

/*
 * Quản lý phiên bản bộ câu hỏi lối sống.
 * - Chỉ một phiên bản "published" (app dùng). Người dùng và bài đăng đã trả lời theo phiên bản đó,
 *   nên phiên bản đã phát hành / lưu trữ chỉ được xem. Muốn sửa: tạo bản nháp từ nó, sửa, rồi phát hành.
 * - Phát hành bản nháp: phiên bản cũ chuyển sang "archived"; người dùng phải làm lại bài test.
 * - App hiện chỉ hỗ trợ câu hỏi một lựa chọn (single_choice).
 */

const versionId = z.coerce.number().int().positive();
const keyRe = /^[a-z0-9_]+$/;
const key = z.string().trim().min(1).max(50).regex(keyRe, 'Chỉ dùng chữ thường không dấu, số và dấu _');

const questionBody = z.object({
  questionKey: key,
  criterionId: z.coerce.number().int().positive(),
  questionText: z.string().trim().min(1, 'Nhập nội dung câu hỏi').max(500),
  roomQuestionText: z.string().trim().max(500).nullish(),
  description: z.string().trim().max(1000).nullish(),
  weight: z.coerce.number().min(0).max(10),
  isRequired: z.boolean().default(true),
  isActive: z.boolean().default(true),
  options: z.array(z.object({
    optionKey: key,
    label: z.string().trim().min(1, 'Nhập nội dung đáp án').max(150),
    roomLabel: z.string().trim().max(150).nullish(),
    score: z.coerce.number().int().min(-100).max(100),
  })).min(2, 'Cần ít nhất 2 đáp án').max(10),
}).superRefine((q, ctx) => {
  const keys = q.options.map((o) => o.optionKey);
  if (new Set(keys).size !== keys.length) {
    ctx.addIssue({ code: 'custom', path: ['options'], message: 'Mã đáp án bị trùng' });
  }
});

async function getVersion(client, id, { forUpdate = false } = {}) {
  const { rows } = await client.query(
    `SELECT * FROM questionnaire_versions WHERE questionnaire_version_id = $1 ${forUpdate ? 'FOR UPDATE' : ''}`, [id]);
  if (!rows[0]) throw AppError.notFound('Không tìm thấy phiên bản bộ câu hỏi');
  return rows[0];
}

function assertDraft(version) {
  if (version.status !== 'draft') {
    throw AppError.conflict('Phiên bản đã phát hành hoặc đã lưu trữ chỉ được xem. Hãy tạo bản nháp từ phiên bản này để sửa.');
  }
}

async function questionVersion(client, questionId) {
  const { rows } = await client.query(
    `SELECT v.* FROM lifestyle_questions q
       JOIN questionnaire_versions v ON v.questionnaire_version_id = q.questionnaire_version_id
      WHERE q.question_id = $1 FOR UPDATE OF v`, [questionId]);
  if (!rows[0]) throw AppError.notFound('Không tìm thấy câu hỏi');
  return rows[0];
}

async function insertOptions(client, questionId, options) {
  for (let i = 0; i < options.length; i++) {
    const o = options[i];
    await client.query(
      `INSERT INTO lifestyle_question_options (question_id, option_key, option_label, room_option_label, score, display_order)
       VALUES ($1, $2, $3, $4, $5, $6)`,
      [questionId, o.optionKey, o.label, o.roomLabel || null, o.score, i + 1]);
  }
}

function mapVersion(v) {
  return {
    versionId: Number(v.questionnaire_version_id),
    versionKey: v.version_key,
    versionName: v.version_name,
    description: v.description,
    status: v.status,
    createdAt: v.created_at,
    publishedAt: v.published_at,
    questionCount: v.question_count != null ? Number(v.question_count) : undefined,
    respondentCount: v.respondent_count != null ? Number(v.respondent_count) : undefined,
  };
}

// Tiêu chí (nhóm câu hỏi) để chọn khi thêm câu hỏi
router.get('/admin/questionnaire/criteria', async (req, res) => {
  const { rows } = await db.query(
    `SELECT criterion_id, criterion_key, criterion_name FROM lifestyle_criteria WHERE is_active ORDER BY display_order`);
  ok(res, rows.map((c) => ({ criterionId: c.criterion_id, key: c.criterion_key, name: c.criterion_name })));
});

router.get('/admin/questionnaire/versions', async (req, res) => {
  const { rows } = await db.query(
    `SELECT v.*,
            (SELECT COUNT(*) FROM lifestyle_questions q WHERE q.questionnaire_version_id = v.questionnaire_version_id AND q.is_active) AS question_count,
            (SELECT COUNT(*) FROM user_lifestyle_test_progress p WHERE p.questionnaire_version_id = v.questionnaire_version_id AND p.is_completed) AS respondent_count
       FROM questionnaire_versions v
      ORDER BY CASE v.status WHEN 'draft' THEN 0 WHEN 'published' THEN 1 ELSE 2 END, v.created_at DESC`);
  ok(res, rows.map(mapVersion));
});

router.get('/admin/questionnaire/versions/:versionId',
  validate({ params: z.object({ versionId }) }),
  async (req, res) => {
    const version = await getVersion(db, req.valid.params.versionId);
    const { rows } = await db.query(
      `SELECT q.*, c.criterion_name,
              COALESCE(json_agg(json_build_object(
                  'optionKey', o.option_key, 'label', o.option_label,
                  'roomLabel', o.room_option_label, 'score', o.score) ORDER BY o.display_order)
                FILTER (WHERE o.option_id IS NOT NULL), '[]') AS options
         FROM lifestyle_questions q
         LEFT JOIN lifestyle_criteria c ON c.criterion_id = q.criterion_id
         LEFT JOIN lifestyle_question_options o ON o.question_id = q.question_id AND o.is_active
        WHERE q.questionnaire_version_id = $1
        GROUP BY q.question_id, c.criterion_name
        ORDER BY q.display_order`, [version.questionnaire_version_id]);
    ok(res, {
      ...mapVersion(version),
      questions: rows.map((q) => ({
        questionId: Number(q.question_id),
        questionKey: q.question_key,
        criterionId: q.criterion_id,
        criterionName: q.criterion_name,
        questionText: q.question_text,
        roomQuestionText: q.room_question_text,
        description: q.description,
        answerType: q.answer_type,
        weight: Number(q.weight),
        isRequired: q.is_required,
        isActive: q.is_active,
        displayOrder: q.display_order,
        options: q.options,
      })),
    });
  });

// Tạo bản nháp: trống, hoặc sao chép toàn bộ câu hỏi từ một phiên bản có sẵn (fromVersionId)
router.post('/admin/questionnaire/versions',
  validate({
    body: z.object({
      versionName: z.string().trim().min(1, 'Nhập tên phiên bản').max(100),
      description: z.string().trim().max(1000).nullish(),
      fromVersionId: versionId.optional(),
    }),
  }),
  async (req, res) => {
    const { versionName, description, fromVersionId } = req.valid.body;
    const created = await db.withTransaction(async (c) => {
      // Khóa bảng ngắn để không trùng mã phiên bản khi hai admin cùng tạo
      await c.query('LOCK TABLE questionnaire_versions IN SHARE ROW EXCLUSIVE MODE');
      const { rows: keys } = await c.query(`SELECT version_key FROM questionnaire_versions`);
      const used = new Set(keys.map((k) => k.version_key));
      let n = keys.length + 1;
      while (used.has(`v${n}`)) n++;
      if (fromVersionId) await getVersion(c, fromVersionId);

      const { rows } = await c.query(
        `INSERT INTO questionnaire_versions (version_key, version_name, description, status, created_by)
         VALUES ($1, $2, $3, 'draft', $4) RETURNING *`,
        [`v${n}`, versionName, description || null, req.user.userId]);
      const version = rows[0];

      if (fromVersionId) {
        const { rows: questions } = await c.query(
          `SELECT * FROM lifestyle_questions WHERE questionnaire_version_id = $1 ORDER BY display_order`, [fromVersionId]);
        for (const q of questions) {
          const { rows: inserted } = await c.query(
            `INSERT INTO lifestyle_questions (questionnaire_version_id, criterion_id, question_key, question_text,
                    room_question_text, description, answer_type, weight, is_required, display_order, is_active)
             VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11) RETURNING question_id`,
            [version.questionnaire_version_id, q.criterion_id, q.question_key, q.question_text, q.room_question_text,
              q.description, q.answer_type, q.weight, q.is_required, q.display_order, q.is_active]);
          await c.query(
            `INSERT INTO lifestyle_question_options (question_id, option_key, option_label, room_option_label, score, display_order, is_active)
             SELECT $1, option_key, option_label, room_option_label, score, display_order, is_active
               FROM lifestyle_question_options WHERE question_id = $2`, [inserted[0].question_id, q.question_id]);
        }
      }
      await logAction(c, req.user.userId, 'questionnaire_create', 'questionnaire_version',
        Number(version.questionnaire_version_id), { versionKey: version.version_key, fromVersionId: fromVersionId || null });
      return version;
    });
    ok(res, mapVersion(created), 201);
  });

router.patch('/admin/questionnaire/versions/:versionId',
  validate({
    params: z.object({ versionId }),
    body: z.object({
      versionName: z.string().trim().min(1).max(100).optional(),
      description: z.string().trim().max(1000).nullish(),
    }),
  }),
  async (req, res) => {
    const { versionName, description } = req.valid.body;
    const updated = await db.withTransaction(async (c) => {
      const v = await getVersion(c, req.valid.params.versionId, { forUpdate: true });
      assertDraft(v);
      const { rows } = await c.query(
        `UPDATE questionnaire_versions SET version_name = COALESCE($2, version_name),
                description = CASE WHEN $3::boolean THEN $4 ELSE description END, updated_at = NOW()
          WHERE questionnaire_version_id = $1 RETURNING *`,
        [v.questionnaire_version_id, versionName || null, description !== undefined, description || null]);
      return rows[0];
    });
    ok(res, mapVersion(updated));
  });

// Xóa bản nháp (chưa ai trả lời nên xóa hẳn được)
router.delete('/admin/questionnaire/versions/:versionId',
  validate({ params: z.object({ versionId }) }),
  async (req, res) => {
    await db.withTransaction(async (c) => {
      const v = await getVersion(c, req.valid.params.versionId, { forUpdate: true });
      assertDraft(v);
      await c.query('DELETE FROM lifestyle_questions WHERE questionnaire_version_id = $1', [v.questionnaire_version_id]);
      await c.query('DELETE FROM questionnaire_versions WHERE questionnaire_version_id = $1', [v.questionnaire_version_id]);
      await logAction(c, req.user.userId, 'questionnaire_delete', 'questionnaire_version',
        Number(v.questionnaire_version_id), { versionKey: v.version_key });
    });
    ok(res, { deleted: true });
  });

// Phát hành bản nháp: kiểm tra đủ điều kiện, lưu trữ phiên bản đang dùng
router.post('/admin/questionnaire/versions/:versionId/publish',
  validate({ params: z.object({ versionId }) }),
  async (req, res) => {
    const published = await db.withTransaction(async (c) => {
      const v = await getVersion(c, req.valid.params.versionId, { forUpdate: true });
      assertDraft(v);
      const { rows: questions } = await c.query(
        `SELECT q.question_key, q.criterion_id,
                (SELECT COUNT(*) FROM lifestyle_question_options o WHERE o.question_id = q.question_id AND o.is_active) AS option_count
           FROM lifestyle_questions q WHERE q.questionnaire_version_id = $1 AND q.is_active`, [v.questionnaire_version_id]);
      const problems = [];
      if (questions.length === 0) problems.push('Bộ câu hỏi chưa có câu hỏi nào đang bật');
      for (const q of questions) {
        if (Number(q.option_count) < 2) problems.push(`Câu "${q.question_key}" cần ít nhất 2 đáp án`);
        if (!q.criterion_id) problems.push(`Câu "${q.question_key}" chưa chọn tiêu chí`);
      }
      if (problems.length) throw AppError.badRequest('Chưa phát hành được bộ câu hỏi', problems);

      const { rows: old } = await c.query(
        `UPDATE questionnaire_versions SET status = 'archived', updated_at = NOW()
          WHERE status = 'published' RETURNING questionnaire_version_id, version_key`);
      const { rows } = await c.query(
        `UPDATE questionnaire_versions SET status = 'published', published_at = NOW(), published_by = $2, updated_at = NOW()
          WHERE questionnaire_version_id = $1 RETURNING *`, [v.questionnaire_version_id, req.user.userId]);
      await logAction(c, req.user.userId, 'questionnaire_publish', 'questionnaire_version',
        Number(v.questionnaire_version_id), { versionKey: v.version_key, archived: old.map((o) => o.version_key) });
      return rows[0];
    });
    ok(res, mapVersion(published));
  });

// Thêm câu hỏi vào bản nháp (thêm vào cuối)
router.post('/admin/questionnaire/versions/:versionId/questions',
  validate({ params: z.object({ versionId }), body: questionBody }),
  async (req, res) => {
    const q = req.valid.body;
    const questionId = await db.withTransaction(async (c) => {
      const v = await getVersion(c, req.valid.params.versionId, { forUpdate: true });
      assertDraft(v);
      const { rows: next } = await c.query(
        `SELECT COALESCE(MAX(display_order), 0) + 1 AS n FROM lifestyle_questions WHERE questionnaire_version_id = $1`,
        [v.questionnaire_version_id]);
      const { rows } = await c.query(
        `INSERT INTO lifestyle_questions (questionnaire_version_id, criterion_id, question_key, question_text,
                room_question_text, description, answer_type, weight, is_required, display_order, is_active)
         VALUES ($1, $2, $3, $4, $5, $6, 'single_choice', $7, $8, $9, $10) RETURNING question_id`,
        [v.questionnaire_version_id, q.criterionId, q.questionKey, q.questionText, q.roomQuestionText || null,
          q.description || null, q.weight, q.isRequired, next[0].n, q.isActive]);
      await insertOptions(c, rows[0].question_id, q.options);
      await logAction(c, req.user.userId, 'question_create', 'lifestyle_question', Number(rows[0].question_id),
        { versionKey: v.version_key, questionKey: q.questionKey });
      return Number(rows[0].question_id);
    });
    ok(res, { questionId }, 201);
  });

// Sửa câu hỏi trong bản nháp (thay toàn bộ đáp án)
router.put('/admin/questionnaire/questions/:questionId',
  validate({ params: z.object({ questionId: versionId }), body: questionBody }),
  async (req, res) => {
    const q = req.valid.body;
    const { questionId } = req.valid.params;
    await db.withTransaction(async (c) => {
      const v = await questionVersion(c, questionId);
      assertDraft(v);
      await c.query(
        `UPDATE lifestyle_questions SET criterion_id = $2, question_key = $3, question_text = $4, room_question_text = $5,
                description = $6, weight = $7, is_required = $8, is_active = $9, updated_at = NOW()
          WHERE question_id = $1`,
        [questionId, q.criterionId, q.questionKey, q.questionText, q.roomQuestionText || null, q.description || null,
          q.weight, q.isRequired, q.isActive]);
      await c.query('DELETE FROM lifestyle_question_options WHERE question_id = $1', [questionId]);
      await insertOptions(c, questionId, q.options);
      await logAction(c, req.user.userId, 'question_update', 'lifestyle_question', questionId,
        { versionKey: v.version_key, questionKey: q.questionKey });
    });
    ok(res, { questionId });
  });

router.delete('/admin/questionnaire/questions/:questionId',
  validate({ params: z.object({ questionId: versionId }) }),
  async (req, res) => {
    const { questionId } = req.valid.params;
    await db.withTransaction(async (c) => {
      const v = await questionVersion(c, questionId);
      assertDraft(v);
      const { rows } = await c.query(
        'DELETE FROM lifestyle_questions WHERE question_id = $1 RETURNING question_key, display_order', [questionId]);
      // Dồn thứ tự các câu phía sau lên
      await c.query('SET CONSTRAINTS ALL DEFERRED');
      await c.query(
        `UPDATE lifestyle_questions SET display_order = display_order - 1
          WHERE questionnaire_version_id = $1 AND display_order > $2`,
        [v.questionnaire_version_id, rows[0].display_order]);
      await logAction(c, req.user.userId, 'question_delete', 'lifestyle_question', questionId,
        { versionKey: v.version_key, questionKey: rows[0].question_key });
    });
    ok(res, { deleted: true });
  });

// Sắp xếp lại thứ tự câu hỏi: gửi đủ danh sách questionId theo thứ tự mới
router.put('/admin/questionnaire/versions/:versionId/order',
  validate({
    params: z.object({ versionId }),
    body: z.object({ questionIds: z.array(z.coerce.number().int().positive()).min(1) }),
  }),
  async (req, res) => {
    const { questionIds } = req.valid.body;
    await db.withTransaction(async (c) => {
      const v = await getVersion(c, req.valid.params.versionId, { forUpdate: true });
      assertDraft(v);
      const { rows } = await c.query(
        'SELECT question_id FROM lifestyle_questions WHERE questionnaire_version_id = $1', [v.questionnaire_version_id]);
      const current = rows.map((r) => Number(r.question_id)).sort((a, b) => a - b);
      const given = [...new Set(questionIds)].sort((a, b) => a - b);
      if (current.length !== given.length || current.some((id, i) => id !== given[i])) {
        throw AppError.badRequest('Danh sách câu hỏi không khớp với phiên bản');
      }
      await c.query('SET CONSTRAINTS ALL DEFERRED');
      for (let i = 0; i < questionIds.length; i++) {
        await c.query('UPDATE lifestyle_questions SET display_order = $2 WHERE question_id = $1', [questionIds[i], i + 1]);
      }
    });
    ok(res, { reordered: true });
  });

module.exports = router;
