const router = require('express').Router();
const { z } = require('zod');
const db = require('../../db');
const validate = require('../../common/validate');
const { ok } = require('../../common/response');

const TZ = 'Asia/Ho_Chi_Minh';

// Số liệu tổng quan cho trang Dashboard.
// days = 7 | 30 | 90. Biểu đồ chia theo ngày (7, 30 ngày) hoặc theo tuần (90 ngày), tính theo giờ Việt Nam.
router.get('/admin/dashboard',
  validate({ query: z.object({ days: z.coerce.number().int().refine((d) => [7, 30, 90].includes(d)).default(30) }) }),
  async (req, res) => {
    const { days } = req.valid.query;
    const unit = days > 31 ? 'week' : 'day';

    // Mốc đầu kỳ (00:00 giờ VN của ngày đầu tiên) để đếm "mới trong kỳ"
    const { rows: [range] } = await db.query(
      `SELECT ((NOW() AT TIME ZONE $1)::date - ($2::int - 1))::text AS start_day,
              (NOW() AT TIME ZONE $1)::date::text AS today`, [TZ, days]);

    const counts = db.query(
      `SELECT
         (SELECT COUNT(*) FROM users WHERE deleted_at IS NULL) AS total_users,
         (SELECT COUNT(*) FROM users WHERE deleted_at IS NULL
             AND (created_at AT TIME ZONE $1)::date >= $2) AS new_users,
         (SELECT COUNT(*) FROM room_posts WHERE deleted_at IS NULL AND moderation_status = 'pending') AS pending_posts,
         (SELECT MIN(submitted_at) FROM room_posts WHERE deleted_at IS NULL AND moderation_status = 'pending') AS oldest_pending_at,
         (SELECT COUNT(*) FROM room_posts WHERE deleted_at IS NULL AND moderation_status = 'approved'
             AND listing_status = 'searching' AND (expires_at IS NULL OR expires_at > NOW())) AS live_posts,
         (SELECT COUNT(*) FROM reports WHERE status IN ('submitted', 'under_review')) AS open_reports,
         (SELECT COUNT(*) FROM feedback_tickets WHERE status = 'received') AS new_feedback`,
      [TZ, range.start_day]);

    // Mỗi bảng: đếm theo ngày / tuần, rồi ghép vào dãy mốc thời gian đầy đủ (mốc không có dữ liệu = 0)
    const series = (table, column, extra = '') => db.query(
      `SELECT date_trunc($3, ${column} AT TIME ZONE $1)::date::text AS bucket, COUNT(*)::int AS n
         FROM ${table}
        WHERE (${column} AT TIME ZONE $1)::date >= $2 ${extra}
        GROUP BY 1`, [TZ, range.start_day, unit]);

    const [c, posts, contacts, saves] = await Promise.all([
      counts,
      series('room_posts', 'submitted_at', 'AND deleted_at IS NULL'),
      series('post_contact_clicks', 'clicked_at'),
      series('saved_posts', 'saved_at'),
    ]);

    const { rows: buckets } = await db.query(
      `SELECT generate_series(date_trunc($1, $2::timestamp), $3::timestamp, ('1 ' || $1)::interval)::date::text AS bucket`,
      [unit, range.start_day, range.today]);
    // Ngày trả về dạng chuỗi YYYY-MM-DD (để pg không đổi sang Date theo múi giờ máy, lệch 1 ngày)
    const key = (d) => String(d);
    const fill = (rows) => {
      const map = new Map(rows.map((r) => [key(r.bucket), r.n]));
      return buckets.map((b) => map.get(key(b.bucket)) || 0);
    };

    const k = c.rows[0];
    ok(res, {
      days,
      unit,
      from: key(range.start_day),
      to: key(range.today),
      stats: {
        totalUsers: Number(k.total_users),
        newUsers: Number(k.new_users),
        pendingPosts: Number(k.pending_posts),
        oldestPendingAt: k.oldest_pending_at,
        livePosts: Number(k.live_posts),
        openReports: Number(k.open_reports),
        newFeedback: Number(k.new_feedback),
      },
      series: {
        buckets: buckets.map((b) => key(b.bucket)),
        newPosts: fill(posts.rows),
        contactClicks: fill(contacts.rows),
        saves: fill(saves.rows),
      },
    });
  });

module.exports = router;
