const router = require('express').Router();
const db = require('../../db');
const { ok } = require('../../common/response');

// Câu hỏi thường gặp đã đăng (màn Trợ giúp trong app)
router.get('/faqs', async (req, res) => {
  const { rows } = await db.query(
    `SELECT faq_id, question, answer FROM faqs WHERE is_published ORDER BY display_order, created_at`);
  ok(res, rows.map((f) => ({ faqId: f.faq_id, question: f.question, answer: f.answer })));
});

module.exports = router;
