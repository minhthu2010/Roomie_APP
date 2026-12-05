-- B4: lịch sử giá phòng. Chỉ ghi khi admin duyệt bài và giá khác dòng mới nhất của bài
-- (admin.service.js setApproved), nên lịch sử chỉ gồm giá người xem đã thực sự thấy.

CREATE TABLE IF NOT EXISTS post_price_history (
  history_id     BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  post_id        UUID NOT NULL REFERENCES room_posts(post_id) ON DELETE CASCADE,
  monthly_rent   BIGINT NOT NULL CHECK (monthly_rent >= 0),
  effective_from TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_price_history_post ON post_price_history(post_id, effective_from);

-- Dòng đầu cho bài đang ở trạng thái đã duyệt. Bài chờ duyệt có thể đang chứa giá mới chưa duyệt:
-- bài đó có dòng đầu khi admin duyệt. NOT EXISTS để chạy lại không thêm trùng.
INSERT INTO post_price_history (post_id, monthly_rent, effective_from)
SELECT rp.post_id, rp.monthly_rent, rp.first_published_at
  FROM room_posts rp
 WHERE rp.moderation_status = 'approved'
   AND rp.first_published_at IS NOT NULL
   AND rp.monthly_rent IS NOT NULL
   AND NOT EXISTS (SELECT 1 FROM post_price_history h WHERE h.post_id = rp.post_id);
