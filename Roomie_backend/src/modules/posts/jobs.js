const db = require('../../db');
const { notify } = require('../../common/notify');

const INTERVAL_MS = 60 * 60 * 1000;
const REMIND_BEFORE_DAYS = 3;

// Gọi sau khi UPDATE xong: lỗi thông báo của một bài không ảnh hưởng các bài khác
async function notifyOwner(post, title, body) {
  try {
    await notify(post.owner_id, 'post_expiring', title, body, { postId: post.post_id });
  } catch (err) {
    console.error('[post-jobs] Gửi thông báo thất bại:', err.message);
  }
}

// Chỉ bài 'searching': chủ bài được đổi bài đã hết hạn sang 'filled', nếu job đổi ngược về 'expired'
// thì mỗi lần chọn lại sẽ bị gửi thông báo thêm một lần.
async function expirePosts() {
  const { rows } = await db.query(
    `UPDATE room_posts SET listing_status = 'expired'
      WHERE moderation_status = 'approved' AND listing_status = 'searching'
        AND expires_at <= NOW() AND deleted_at IS NULL
      RETURNING post_id, owner_id, title`);
  for (const post of rows) {
    await notifyOwner(post, 'Bài đăng đã hết hạn', `Gia hạn để "${post.title}" tiếp tục hiển thị`);
  }
  return rows.length;
}

// expiry_reminded_at được đặt ngay trong câu UPDATE nên không bao giờ nhắc hai lần.
// Gia hạn (renewPost) và duyệt lại với thời hạn mới (setApproved) đặt lại NULL.
async function remindExpiringPosts() {
  const { rows } = await db.query(
    `UPDATE room_posts SET expiry_reminded_at = NOW()
      WHERE moderation_status = 'approved' AND listing_status = 'searching' AND deleted_at IS NULL
        AND expires_at > NOW() AND expires_at <= NOW() + make_interval(days => $1::int)
        AND expiry_reminded_at IS NULL
      RETURNING post_id, owner_id, title,
                to_char(expires_at AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY') AS expires_text`,
    [REMIND_BEFORE_DAYS]);
  for (const post of rows) {
    await notifyOwner(post, 'Bài đăng sắp hết hạn',
      `"${post.title}" hết hạn ngày ${post.expires_text}. Gia hạn để bài tiếp tục hiển thị`);
  }
  return rows.length;
}

async function runJob(name, job) {
  try {
    console.log(`[post-jobs] ${name}: ${await job()} bài`);
  } catch (err) {
    console.error(`[post-jobs] ${name} lỗi:`, err.message);
  }
}

let running = false;

// Lần trước chưa xong thì bỏ qua lần này
async function runPostJobs() {
  if (running) return;
  running = true;
  try {
    await runJob('Hết hạn', expirePosts);
    await runJob('Nhắc sắp hết hạn', remindExpiringPosts);
  } finally {
    running = false;
  }
}

function startPostJobs() {
  let offReason = null;
  if (process.env.NODE_ENV === 'test') offReason = 'NODE_ENV=test';
  else if (process.env.POST_JOBS_ENABLED === 'false') offReason = 'POST_JOBS_ENABLED=false';
  if (offReason) {
    console.log(`[post-jobs] TẮT (${offReason})`);
    return;
  }
  console.log('[post-jobs] BẬT: chạy ngay và lặp lại mỗi giờ');
  runPostJobs();
  setInterval(runPostJobs, INTERVAL_MS);
}

module.exports = { startPostJobs, runPostJobs, expirePosts, remindExpiringPosts };
