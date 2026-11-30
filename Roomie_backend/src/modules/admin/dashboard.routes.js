const router = require('express').Router();
const { z } = require('zod');
const db = require('../../db');
const validate = require('../../common/validate');
const { ok } = require('../../common/response');

const TZ = 'Asia/Ho_Chi_Minh';

// Khung giá thuê cho biểu đồ phân bố (đồng / tháng)
const RENT_BUCKETS = [
  [0, 1e6, 'Dưới 1 tr'], [1e6, 2e6, '1–2 tr'], [2e6, 3e6, '2–3 tr'], [3e6, 4e6, '3–4 tr'],
  [4e6, 5e6, '4–5 tr'], [5e6, 7e6, '5–7 tr'], [7e6, null, 'Từ 7 tr'],
];

// Mỗi chỉ số theo thời gian: bảng + cột thời gian (+ điều kiện)
const METRICS = {
  newUsers: { table: 'users u', col: 'u.created_at', where: `u.deleted_at IS NULL AND NOT EXISTS (
      SELECT 1 FROM user_roles ur JOIN roles r ON r.role_id = ur.role_id WHERE ur.user_id = u.user_id AND r.role_code = 'admin')` },
  newPosts: { table: 'room_posts p', col: 'p.submitted_at', where: 'p.deleted_at IS NULL' },
  contacts: { table: 'post_contact_clicks c', col: 'c.clicked_at', where: 'TRUE' },
  saves: { table: 'saved_posts s', col: 's.saved_at', where: 'TRUE' },
};

/*
 * Số liệu trang Tổng quan. days = 7 | 30 | 90.
 * Ngày tính theo giờ Việt Nam; trả về dạng chuỗi YYYY-MM-DD (pg đổi kiểu date sang Date theo múi giờ máy sẽ lệch 1 ngày).
 * - kpis: chỉ số trong kỳ, so với kỳ liền trước cùng độ dài, kèm dãy theo ngày / tuần
 * - funnel, roomTypes, rent, topAreas, postStatus: toàn bộ dữ liệu hiện có (không theo kỳ)
 * - channels, heatmap: trong kỳ
 */
router.get('/admin/dashboard',
  validate({ query: z.object({ days: z.coerce.number().int().refine((d) => [7, 30, 90].includes(d)).default(30) }) }),
  async (req, res) => {
    const { days } = req.valid.query;
    const unit = days > 31 ? 'week' : 'day';

    const { rows: [range] } = await db.query(
      `SELECT ((NOW() AT TIME ZONE $1)::date - ($2::int - 1))::text AS start_day,
              ((NOW() AT TIME ZONE $1)::date - (2 * $2::int - 1))::text AS prev_start,
              (NOW() AT TIME ZONE $1)::date::text AS today`, [TZ, days]);

    const { rows: buckets } = await db.query(
      `SELECT generate_series(date_trunc($1, $2::timestamp), $3::timestamp, ('1 ' || $1)::interval)::date::text AS bucket`,
      [unit, range.start_day, range.today]);
    const bucketKeys = buckets.map((b) => b.bucket);

    const metric = async ({ table, col, where }) => {
      const local = `(${col} AT TIME ZONE '${TZ}')`;
      const [totals, series] = await Promise.all([
        db.query(
          `SELECT COUNT(*) FILTER (WHERE ${local}::date >= $1) AS cur,
                  COUNT(*) FILTER (WHERE ${local}::date >= $2 AND ${local}::date < $1) AS prev
             FROM ${table} WHERE ${where} AND ${local}::date >= $2`, [range.start_day, range.prev_start]),
        db.query(
          `SELECT date_trunc($2, ${local})::date::text AS bucket, COUNT(*)::int AS n
             FROM ${table} WHERE ${where} AND ${local}::date >= $1 GROUP BY 1`, [range.start_day, unit]),
      ]);
      const map = new Map(series.rows.map((r) => [r.bucket, r.n]));
      return {
        value: Number(totals.rows[0].cur),
        previous: Number(totals.rows[0].prev),
        series: bucketKeys.map((k) => map.get(k) || 0),
      };
    };

    const [kpiList, todo, funnel, roomTypes, rent, topAreas, postStatus, channels, heatmap] = await Promise.all([
      Promise.all(Object.entries(METRICS).map(async ([k, m]) => [k, await metric(m)])),

      db.query(
        `SELECT
           (SELECT COUNT(*) FROM room_posts WHERE deleted_at IS NULL AND moderation_status = 'pending') AS pending_posts,
           (SELECT MIN(submitted_at) FROM room_posts WHERE deleted_at IS NULL AND moderation_status = 'pending') AS oldest_pending_at,
           (SELECT COUNT(*) FROM reports WHERE status IN ('submitted', 'under_review')) AS open_reports,
           (SELECT COUNT(*) FROM room_posts WHERE deleted_at IS NULL AND moderation_status = 'approved'
               AND listing_status = 'searching' AND (expires_at IS NULL OR expires_at > NOW())) AS live_posts`),

      // Phễu: người dùng (không tính admin) đã làm xong bước này VÀ mọi bước trước (đếm dồn nên luôn giảm dần)
      db.query(
        `WITH u AS (
           SELECT u.user_id,
                  EXISTS (SELECT 1 FROM user_profiles p WHERE p.user_id = u.user_id AND p.profile_completed_at IS NOT NULL) AS profile,
                  EXISTS (SELECT 1 FROM user_lifestyle_test_progress t
                            JOIN questionnaire_versions v ON v.questionnaire_version_id = t.questionnaire_version_id
                                                         AND v.status = 'published'
                           WHERE t.user_id = u.user_id AND t.is_completed) AS quiz,
                  EXISTS (SELECT 1 FROM saved_posts s WHERE s.user_id = u.user_id) AS saved,
                  EXISTS (SELECT 1 FROM post_contact_clicks c WHERE c.user_id = u.user_id) AS contacted
             FROM users u
            WHERE u.deleted_at IS NULL AND NOT EXISTS (
              SELECT 1 FROM user_roles ur JOIN roles r ON r.role_id = ur.role_id
               WHERE ur.user_id = u.user_id AND r.role_code = 'admin'))
         SELECT COUNT(*) AS registered,
                COUNT(*) FILTER (WHERE profile) AS profile,
                COUNT(*) FILTER (WHERE profile AND quiz) AS quiz,
                COUNT(*) FILTER (WHERE profile AND quiz AND saved) AS saved,
                COUNT(*) FILTER (WHERE profile AND quiz AND saved AND contacted) AS contacted
           FROM u`),

      db.query(
        `SELECT room_type, COUNT(*)::int AS n, MIN(monthly_rent)::bigint AS min,
                percentile_cont(0.5) WITHIN GROUP (ORDER BY monthly_rent)::bigint AS median,
                MAX(monthly_rent)::bigint AS max
           FROM room_posts WHERE deleted_at IS NULL AND moderation_status = 'approved' AND room_type IS NOT NULL
          GROUP BY room_type ORDER BY median`),

      db.query(
        `SELECT monthly_rent FROM room_posts
          WHERE deleted_at IS NULL AND moderation_status = 'approved' AND monthly_rent IS NOT NULL`),

      db.query(
        `SELECT w.ward_name, p.province_name, COUNT(*)::int AS n, AVG(r.monthly_rent)::bigint AS avg_rent
           FROM room_posts r
           JOIN wards w ON w.ward_code = r.ward_code
           JOIN provinces p ON p.province_code = w.province_code
          WHERE r.deleted_at IS NULL AND r.moderation_status = 'approved'
          GROUP BY w.ward_code, w.ward_name, p.province_name
          ORDER BY n DESC, avg_rent LIMIT 8`),

      db.query(
        `SELECT CASE
                  WHEN moderation_status = 'pending' THEN 'pending'
                  WHEN moderation_status = 'rejected' THEN 'rejected'
                  WHEN listing_status = 'searching' AND expires_at IS NOT NULL AND expires_at <= NOW() THEN 'expired'
                  ELSE listing_status END AS status,
                COUNT(*)::int AS n
           FROM room_posts WHERE deleted_at IS NULL AND moderation_status <> 'draft'
          GROUP BY 1`),

      db.query(
        `SELECT channel, COUNT(*)::int AS n FROM post_contact_clicks
          WHERE (clicked_at AT TIME ZONE $1)::date >= $2 GROUP BY channel`, [TZ, range.start_day]),

      // Thời điểm hoạt động: thứ trong tuần (1 = thứ Hai) × khung 2 giờ, gộp đăng ký, đăng bài, lưu, liên hệ
      db.query(
        `WITH e AS (
           SELECT created_at AS t FROM users WHERE deleted_at IS NULL
           UNION ALL SELECT submitted_at FROM room_posts WHERE deleted_at IS NULL AND submitted_at IS NOT NULL
           UNION ALL SELECT saved_at FROM saved_posts
           UNION ALL SELECT clicked_at FROM post_contact_clicks)
         SELECT EXTRACT(ISODOW FROM t AT TIME ZONE $1)::int AS dow,
                (EXTRACT(HOUR FROM t AT TIME ZONE $1)::int / 2) AS slot, COUNT(*)::int AS n
           FROM e WHERE (t AT TIME ZONE $1)::date >= $2 GROUP BY 1, 2`, [TZ, range.start_day]),
    ]);

    const t = todo.rows[0];
    const f = funnel.rows[0];
    const rents = rent.rows.map((r) => Number(r.monthly_rent));
    const grid = Array.from({ length: 7 }, () => Array(12).fill(0));
    heatmap.rows.forEach((r) => { grid[r.dow - 1][r.slot] = r.n; });

    ok(res, {
      days,
      unit,
      from: range.start_day,
      to: range.today,
      buckets: bucketKeys,
      kpis: Object.fromEntries(kpiList),
      todo: {
        pendingPosts: Number(t.pending_posts),
        oldestPendingAt: t.oldest_pending_at,
        openReports: Number(t.open_reports),
        livePosts: Number(t.live_posts),
      },
      funnel: [
        { key: 'registered', count: Number(f.registered) },
        { key: 'profile', count: Number(f.profile) },
        { key: 'quiz', count: Number(f.quiz) },
        { key: 'saved', count: Number(f.saved) },
        { key: 'contacted', count: Number(f.contacted) },
      ],
      roomTypes: roomTypes.rows.map((r) => ({
        roomType: r.room_type, count: r.n, min: Number(r.min), median: Number(r.median), max: Number(r.max),
      })),
      rent: {
        count: rents.length,
        median: rents.length ? [...rents].sort((a, b) => a - b)[Math.floor((rents.length - 1) / 2)] : null,
        buckets: RENT_BUCKETS.map(([lo, hi, label]) => ({
          label, count: rents.filter((v) => v >= lo && (hi === null || v < hi)).length,
        })),
      },
      topAreas: topAreas.rows.map((r) => ({
        ward: r.ward_name, province: r.province_name, count: r.n, avgRent: Number(r.avg_rent),
      })),
      postStatus: postStatus.rows.map((r) => ({ status: r.status, count: r.n })),
      channels: channels.rows.map((r) => ({ channel: r.channel, count: r.n })),
      heatmap: grid,
    });
  });

module.exports = router;
