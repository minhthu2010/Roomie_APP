// SĐT liên hệ của bài đăng: số Việt Nam đúng 10 chữ số, bắt đầu bằng 0.

const VN_PHONE = /^0[0-9]{9}$/;

// Bỏ khoảng trắng, dấu chấm, gạch ngang; "+84..." và "84" + 9 số => "0...".
// "0912 345 678" / "+84912345678" / "84912345678" => "0912345678".
function normalizePhone(value) {
  if (value == null) return value;
  const v = String(value).trim().replace(/[\s.-]/g, '');
  if (v.startsWith('+84')) return `0${v.slice(3)}`;
  if (/^84[0-9]{9}$/.test(v)) return `0${v.slice(2)}`;
  return v;
}

function isValidPhone(value) {
  return typeof value === 'string' && VN_PHONE.test(value);
}

module.exports = { VN_PHONE, normalizePhone, isValidPhone };
