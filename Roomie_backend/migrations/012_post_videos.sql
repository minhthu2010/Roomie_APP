-- B6: video trong bài. Tối đa 3 video / bài, mỗi video ≤ 120 giây và ≤ 200MB, mp4.
-- File lưu ở uploads/posts/<postId>/videos/ (video .mp4 + thumbnail ảnh). Video không bắt buộc khi gửi duyệt.

CREATE TABLE IF NOT EXISTS post_videos (
  video_id       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  post_id        UUID NOT NULL REFERENCES room_posts(post_id) ON DELETE CASCADE,
  video_url      TEXT NOT NULL,
  thumbnail_url  TEXT NOT NULL,
  duration_sec   SMALLINT NOT NULL CHECK (duration_sec BETWEEN 1 AND 120),
  size_bytes     BIGINT NOT NULL CHECK (size_bytes > 0 AND size_bytes <= 209715200),
  display_order  SMALLINT NOT NULL CHECK (display_order BETWEEN 1 AND 3),
  created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT uq_post_videos_order UNIQUE (post_id, display_order) DEFERRABLE INITIALLY DEFERRED
);

-- Thêm / xóa video là sửa quan trọng: bài đã duyệt quay về 'pending'. Chỉ đổi thứ tự (UPDATE) thì không.
-- Tạo lại hàm trigger (giữ nguyên bản ở 008) và chỉ tách điều kiện của post_images thành hai IF lồng nhau:
-- PL/pgSQL không chắc dừng sớm ở AND, nên với post_videos biểu thức cũ đọc OLD.image_url và lỗi
-- "record old has no field image_url". INSERT / DELETE video dùng nhánh cuối như ảnh.
CREATE OR REPLACE FUNCTION require_post_reapproval_on_material_edit()
RETURNS TRIGGER AS $$
DECLARE
    target_post_id UUID;
BEGIN
    IF TG_TABLE_NAME = 'room_posts' THEN
        IF OLD.moderation_status = 'approved' AND OLD.deleted_at IS NULL AND (
            OLD.post_kind IS DISTINCT FROM NEW.post_kind OR
            OLD.title IS DISTINCT FROM NEW.title OR
            OLD.description IS DISTINCT FROM NEW.description OR
            OLD.room_type IS DISTINCT FROM NEW.room_type OR
            OLD.monthly_rent IS DISTINCT FROM NEW.monthly_rent OR
            OLD.deposit_amount IS DISTINCT FROM NEW.deposit_amount OR
            OLD.area_m2 IS DISTINCT FROM NEW.area_m2 OR
            OLD.utility_cost_note IS DISTINCT FROM NEW.utility_cost_note OR
            OLD.roommate_expectations IS DISTINCT FROM NEW.roommate_expectations OR
            OLD.contact_phone IS DISTINCT FROM NEW.contact_phone OR
            OLD.province_code IS DISTINCT FROM NEW.province_code OR
            OLD.ward_code IS DISTINCT FROM NEW.ward_code OR
            OLD.street_address IS DISTINCT FROM NEW.street_address OR
            OLD.address_text IS DISTINCT FROM NEW.address_text OR
            OLD.latitude IS DISTINCT FROM NEW.latitude OR
            OLD.longitude IS DISTINCT FROM NEW.longitude
        ) THEN
            NEW.moderation_status := 'pending';
            NEW.submitted_at := NOW();
            NEW.reviewed_at := NULL;
            NEW.reviewed_by := NULL;
            NEW.rejection_reason := NULL;
        END IF;
        RETURN NEW;
    END IF;

    -- Photos: re-ordering or changing the cover is not a material edit.
    -- B6: hai IF lồng nhau vì PL/pgSQL không chắc dừng sớm ở AND: với post_videos, đọc OLD.image_url sẽ lỗi.
    IF TG_TABLE_NAME = 'post_images' AND TG_OP = 'UPDATE' THEN
        IF OLD.image_url IS NOT DISTINCT FROM NEW.image_url
           AND OLD.post_id IS NOT DISTINCT FROM NEW.post_id THEN
            RETURN NEW;
        END IF;
    END IF;

    IF TG_OP = 'DELETE' THEN target_post_id := OLD.post_id;
    ELSE target_post_id := NEW.post_id; END IF;

    UPDATE room_posts
       SET moderation_status = 'pending', submitted_at = NOW(), reviewed_at = NULL,
           reviewed_by = NULL, rejection_reason = NULL
     WHERE post_id = target_post_id AND moderation_status = 'approved' AND deleted_at IS NULL;

    IF TG_OP = 'DELETE' THEN RETURN OLD; ELSE RETURN NEW; END IF;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_post_videos_material_reapproval ON post_videos;
CREATE TRIGGER trg_post_videos_material_reapproval
AFTER INSERT OR DELETE ON post_videos
FOR EACH ROW EXECUTE FUNCTION require_post_reapproval_on_material_edit();
