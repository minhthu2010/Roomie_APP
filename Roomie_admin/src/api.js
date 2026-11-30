// Gọi API backend. Hết hạn access token (401) thì tự đổi bằng refresh token một lần rồi gọi lại.
const BASE = '/api/v1';
const KEY = 'roomie_admin_tokens';

export class ApiError extends Error {
  constructor(status, code, message, details) {
    super(message);
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

export function getTokens() {
  try {
    return JSON.parse(localStorage.getItem(KEY));
  } catch {
    return null;
  }
}

export function saveTokens(t) {
  try {
    localStorage.setItem(KEY, JSON.stringify({ accessToken: t.accessToken, refreshToken: t.refreshToken }));
  } catch { /* trình duyệt chặn lưu trữ: chỉ đăng nhập trong phiên này */ }
}

export function clearTokens() {
  try {
    localStorage.removeItem(KEY);
  } catch { /* bỏ qua */ }
}

let onSessionExpired = () => {};
export function setSessionExpiredHandler(fn) {
  onSessionExpired = fn;
}

let refreshing = null;
function refreshTokens() {
  const t = getTokens();
  if (!t || !t.refreshToken) return Promise.resolve(false);
  // Nhiều request cùng gặp 401 thì chỉ đổi token một lần (token cũ dùng lại sẽ bị thu hồi)
  if (!refreshing) {
    refreshing = fetch(`${BASE}/auth/refresh`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken: t.refreshToken }),
    })
      .then(async (r) => {
        if (!r.ok) return false;
        saveTokens((await r.json()).data);
        return true;
      })
      .catch(() => false)
      .finally(() => { refreshing = null; });
  }
  return refreshing;
}

/** api('/admin/amenities'), api('/admin/amenities', { method: 'POST', body }), api(path, { query: { q, page } }) -> { data, meta } */
export async function api(path, { method = 'GET', body, query } = {}, canRetry = true) {
  let url = BASE + path;
  if (query) {
    const qs = new URLSearchParams();
    Object.entries(query).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') qs.set(k, String(v));
    });
    if ([...qs].length) url += `?${qs}`;
  }
  const t = getTokens();
  let res;
  try {
    res = await fetch(url, {
      method,
      headers: {
        ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
        ...(t && t.accessToken ? { Authorization: `Bearer ${t.accessToken}` } : {}),
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  } catch {
    throw new ApiError(0, 'NETWORK', 'Không kết nối được máy chủ. Kiểm tra backend đã chạy chưa.');
  }

  if (res.status === 401 && canRetry && t && (await refreshTokens())) {
    return api(path, { method, body, query }, false);
  }
  const json = await res.json().catch(() => ({}));
  if (res.status === 401 && t) {
    clearTokens();
    onSessionExpired();
  }
  if (!res.ok) {
    const e = json.error || {};
    throw new ApiError(res.status, e.code, e.message || `Lỗi ${res.status}`, e.details);
  }
  return json;
}

/** Thông báo lỗi kèm chi tiết (lỗi nhập liệu từng trường, danh sách lý do...) */
export function errorText(err) {
  if (!err) return '';
  const d = err.details;
  let extra = '';
  if (Array.isArray(d)) {
    extra = d.map((x) => (typeof x === 'string' ? x : x.message)).join('; ');
  }
  return extra ? `${err.message}: ${extra}` : err.message;
}
