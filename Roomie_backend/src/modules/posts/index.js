const router = require('express').Router();
// B: đăng bài, quản lý bài và kiểm duyệt
router.use(require('./lookup.routes'));   // /amenities
router.use(require('./posts.routes'));    // /me/room-posts
router.use(require('./priceHistory.routes')); // /room-posts/:postId/price-history, /me/room-posts/:postId/price-history
router.use(require('./reports.routes'));  // /reports, /me/reports
router.use(require('./admin.routes'));    // /admin/room-posts, /admin/reports
module.exports = router;
