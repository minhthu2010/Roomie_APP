const db = require('../../db');

// Danh sách tiện ích cho bước 2 đăng bài (và bộ lọc tìm phòng)
async function listAmenities() {
  const { rows } = await db.query(
    `SELECT amenity_id, amenity_code, amenity_name, icon_key
       FROM amenities
      WHERE is_active
      ORDER BY display_order, amenity_id`);
  return rows.map((r) => ({
    amenityId: r.amenity_id,
    code: r.amenity_code,
    name: r.amenity_name,
    iconKey: r.icon_key,
  }));
}

module.exports = { listAmenities };
