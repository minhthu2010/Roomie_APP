-- B5: đánh giá bài đăng. Mỗi người 1 đánh giá / bài (sửa, xóa mềm được), admin ẩn sau khi xử lý báo cáo.
-- Điểm trung bình chỉ tính đánh giá chưa xóa và chưa bị ẩn.

CREATE TABLE IF NOT EXISTS post_reviews (
  review_id    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  post_id      UUID NOT NULL REFERENCES room_posts(post_id) ON DELETE CASCADE,
  reviewer_id  UUID NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
  rating       SMALLINT NOT NULL CHECK (rating BETWEEN 1 AND 5),
  comment      TEXT CHECK (comment IS NULL OR char_length(comment) <= 1000),
  is_hidden    BOOLEAN NOT NULL DEFAULT FALSE,     -- admin ẩn sau khi xử lý báo cáo
  created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  deleted_at   TIMESTAMPTZ
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_post_reviews_one_per_user
  ON post_reviews(post_id, reviewer_id) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_post_reviews_post ON post_reviews(post_id, created_at DESC);

DROP TRIGGER IF EXISTS trg_post_reviews_updated_at ON post_reviews;
CREATE TRIGGER trg_post_reviews_updated_at BEFORE UPDATE ON post_reviews
  FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Báo cáo đánh giá dùng lại bảng reports: review_id = đánh giá bị báo cáo, post_id = bài chứa đánh giá,
-- reported_user_id = người viết đánh giá. Các CHECK cũ của reports vẫn thỏa:
--   * post_id IS NOT NULL OR reported_user_id IS NOT NULL: reported_user_id luôn có (người viết);
--     bài bị xóa cứng thì post_id thành NULL nhưng reported_user_id vẫn còn.
--   * reported_user_id <> reporter_id: service chặn tự báo cáo đánh giá của mình (400) trước khi ghi.
ALTER TABLE reports ADD COLUMN IF NOT EXISTS review_id UUID REFERENCES post_reviews(review_id) ON DELETE SET NULL;
CREATE INDEX IF NOT EXISTS idx_reports_review ON reports(review_id) WHERE review_id IS NOT NULL;

-- Index "1 báo cáo đang mở / người / bài" chỉ áp cho báo cáo bài; báo cáo đánh giá có index riêng,
-- để báo cáo bài và báo cáo một đánh giá trong bài đó không chặn nhau.
DROP INDEX IF EXISTS uq_reports_open_per_reporter_post;
CREATE UNIQUE INDEX uq_reports_open_per_reporter_post
  ON reports(reporter_id, post_id)
  WHERE post_id IS NOT NULL AND review_id IS NULL AND status IN ('submitted', 'under_review');
CREATE UNIQUE INDEX IF NOT EXISTS uq_reports_open_per_reporter_review
  ON reports(reporter_id, review_id)
  WHERE review_id IS NOT NULL AND status IN ('submitted', 'under_review');
