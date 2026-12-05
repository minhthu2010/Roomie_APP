// B3: đối tượng người thuê (nhiều lựa chọn). Thứ tự trong mảng là thứ tự lưu và trả về.
const OCCUPATION_CODES = ['student', 'worker', 'freelancer', 'couple', 'family', 'elderly'];

// Bỏ trùng + sắp theo thứ tự cố định ở trên
function normalizeOccupations(codes) {
  const set = new Set(codes);
  return OCCUPATION_CODES.filter((code) => set.has(code));
}

// Giá trị cho cột cũ preferred_occupation (chỉ nhận 'any' | 'student' | 'worker'):
// đúng 1 mã student/worker -> mã đó; rỗng, nhiều mã hoặc 1 mã khác -> 'any'
function legacyOccupation(codes) {
  return codes.length === 1 && (codes[0] === 'student' || codes[0] === 'worker') ? codes[0] : 'any';
}

// App cũ chỉ gửi preferredOccupation: 'any' -> [], 'student'/'worker' -> [mã]
function fromLegacyOccupation(value) {
  return value === 'any' ? [] : [value];
}

module.exports = { OCCUPATION_CODES, normalizeOccupations, legacyOccupation, fromLegacyOccupation };
