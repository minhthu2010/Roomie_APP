-- B2: loại bài "Người ở ghép" (roommate) / "Chủ nhà cho thuê" (landlord) + số người cần tìm nhập số.
-- Bài cũ mặc định là roommate.

-- 1. Cột loại bài
ALTER TABLE room_posts
    ADD COLUMN IF NOT EXISTS post_kind VARCHAR(10) NOT NULL DEFAULT 'roommate'
        CONSTRAINT chk_room_posts_post_kind CHECK (post_kind IN ('roommate', 'landlord'));

-- 2. Xóa CHECK cũ của seeking_roommates (1..10) và current_occupants (>= 0) — PHẢI chạy trước khi thêm CHECK mới.
-- Hai CHECK này khai báo không tên trong 001_init.sql nên Postgres tự đặt tên; xóa theo tên tự sinh,
-- rồi quét pg_constraint để chắc chắn không sót (chỉ CHECK của room_posts nhắc tới hai cột này).
ALTER TABLE room_posts DROP CONSTRAINT IF EXISTS room_posts_seeking_roommates_check;
ALTER TABLE room_posts DROP CONSTRAINT IF EXISTS room_posts_current_occupants_check;

DO $$
DECLARE
    con RECORD;
BEGIN
    FOR con IN
        SELECT conname FROM pg_constraint
         WHERE conrelid = 'room_posts'::regclass
           AND contype = 'c'
           AND conname <> 'chk_room_posts_complete_when_submitted'
           AND (pg_get_constraintdef(oid) LIKE '%seeking_roommates%'
                OR pg_get_constraintdef(oid) LIKE '%current_occupants%')
    LOOP
        EXECUTE format('ALTER TABLE room_posts DROP CONSTRAINT %I', con.conname);
    END LOOP;
END $$;

-- 3. CHECK mới: số người cần tìm theo loại bài; số người đang ở 0..100
-- (giới hạn 10 với bài ở ghép do backend kiểm tra khi có gửi trường này).
ALTER TABLE room_posts ADD CONSTRAINT chk_room_posts_seeking_by_kind CHECK (
    seeking_roommates BETWEEN 1 AND CASE WHEN post_kind = 'landlord' THEN 100 ELSE 10 END);

ALTER TABLE room_posts ADD CONSTRAINT chk_room_posts_current_occupants
    CHECK (current_occupants IS NULL OR current_occupants BETWEEN 0 AND 100);

-- 4. Đổi loại bài là sửa quan trọng: bài đã duyệt phải duyệt lại (thêm post_kind, phần còn lại giữ như 001)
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
    IF TG_TABLE_NAME = 'post_images' AND TG_OP = 'UPDATE'
       AND OLD.image_url IS NOT DISTINCT FROM NEW.image_url
       AND OLD.post_id IS NOT DISTINCT FROM NEW.post_id THEN
        RETURN NEW;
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

-- 5. View công khai: giữ nguyên các cột cũ, thêm post_kind ở cuối
DROP VIEW IF EXISTS public_room_posts;
CREATE VIEW public_room_posts AS
SELECT rp.post_id, rp.owner_id, rp.title, rp.description, rp.room_type,
       rp.monthly_rent, rp.deposit_amount, rp.area_m2, rp.utility_cost_note,
       rp.available_from, rp.current_occupants, rp.seeking_roommates,
       rp.preferred_gender, rp.preferred_occupation, rp.smoking_allowed, rp.pets_allowed,
       rp.roommate_expectations, rp.allow_zalo, rp.allow_call,
       rp.province_code, p.province_name, rp.ward_code, w.ward_name, rp.district_legacy,
       rp.street_address, rp.address_text, rp.landmark_id, l.name AS landmark_name,
       rp.latitude, rp.longitude, rp.first_published_at, rp.expires_at, rp.search_document,
       (SELECT pi.image_url FROM post_images pi
         WHERE pi.post_id = rp.post_id
         ORDER BY pi.is_cover DESC, pi.display_order LIMIT 1) AS cover_image_url,
       rp.post_kind
FROM room_posts rp
LEFT JOIN provinces p ON p.province_code = rp.province_code
LEFT JOIN wards w     ON w.ward_code = rp.ward_code
LEFT JOIN landmarks l ON l.landmark_id = rp.landmark_id
WHERE rp.moderation_status = 'approved'
  AND rp.listing_status = 'searching'
  AND rp.deleted_at IS NULL
  AND (rp.expires_at IS NULL OR rp.expires_at > NOW());
