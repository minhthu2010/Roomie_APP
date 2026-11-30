const router = require('express').Router();
// B: đăng bài, quản lý bài và kiểm duyệt
router.use(require('./lookup.routes'));   // /amenities
module.exports = router;
