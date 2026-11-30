const router = require('express').Router();
const { ok } = require('../../common/response');
const lookup = require('./lookup.service');

// GET /api/v1/amenities - không cần đăng nhập
router.get('/amenities', async (req, res) => {
  ok(res, await lookup.listAmenities());
});

module.exports = router;
