-- B3: chọn nhiều đối tượng người thuê + 2 tiện ích mới.
-- Giữ cột cũ preferred_occupation ('any' | 'student' | 'worker') cho tới khi C chuyển xong;
-- backend ghi cả hai cột (xem src/modules/posts/occupations.js).

-- 1. Cột mảng đối tượng: chỉ nhận 6 mã cố định, mảng rỗng = "Không yêu cầu".
--    Chống trùng và sắp thứ tự do server làm (CHECK không dùng được truy vấn con).
ALTER TABLE room_posts
  ADD COLUMN IF NOT EXISTS preferred_occupations TEXT[] NOT NULL DEFAULT '{}'
  CONSTRAINT chk_room_posts_preferred_occupations
  CHECK (preferred_occupations <@ ARRAY['student','worker','freelancer','couple','family','elderly']::text[]);

-- 2. Chuyển dữ liệu từ cột cũ. Chỉ đụng dòng còn mảng rỗng để chạy lại không ghi đè dữ liệu mới.
UPDATE room_posts SET preferred_occupations =
  CASE preferred_occupation WHEN 'student' THEN ARRAY['student']::text[]
                            WHEN 'worker'  THEN ARRAY['worker']::text[]
                            ELSE '{}'::text[] END
 WHERE preferred_occupations = '{}'::text[]
   AND preferred_occupation IN ('student', 'worker');

-- 3. Chỉ mục cho lọc "bài chấp nhận đối tượng X" (preferred_occupations && / @> ...)
CREATE INDEX IF NOT EXISTS idx_room_posts_occupations ON room_posts USING GIN (preferred_occupations);

-- 4. Hai tiện ích mới
INSERT INTO amenities (amenity_code, amenity_name, icon_key, display_order) VALUES
  ('ground_floor',          'Phòng tầng trệt',   NULL, 13),
  ('wheelchair_accessible', 'Lối đi cho xe lăn', NULL, 14)
ON CONFLICT (amenity_code) DO NOTHING;

-- 5. View công khai: giữ nguyên cột như 008, thêm preferred_occupations ở cuối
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
       rp.post_kind,
       rp.preferred_occupations
FROM room_posts rp
LEFT JOIN provinces p ON p.province_code = rp.province_code
LEFT JOIN wards w     ON w.ward_code = rp.ward_code
LEFT JOIN landmarks l ON l.landmark_id = rp.landmark_id
WHERE rp.moderation_status = 'approved'
  AND rp.listing_status = 'searching'
  AND rp.deleted_at IS NULL
  AND (rp.expires_at IS NULL OR rp.expires_at > NOW());
