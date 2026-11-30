import { useCallback, useEffect, useState } from 'react';
import { api, errorText } from '../api';
import { useAuth } from '../auth';
import { Badge, Empty, Field, formatDate, Modal, Notice, PageHeader, useConfirm, useToast } from '../components/ui';

// A: tìm người dùng, khóa / mở tài khoản (API trong Roomie_backend/src/modules/accounts/admin.routes.js)
const PAGE_SIZE = 30;

export default function Users() {
  const toast = useToast();
  const confirm = useConfirm();
  const { admin } = useAuth();
  const [filters, setFilters] = useState({ q: '', status: '' });
  const [query, setQuery] = useState(filters);
  const [page, setPage] = useState(1);
  const [result, setResult] = useState(null);
  const [error, setError] = useState('');
  const [locking, setLocking] = useState(null);

  // Gõ ô tìm kiếm: chờ 350ms sau phím cuối mới tải
  useEffect(() => {
    const t = setTimeout(() => { setQuery(filters); setPage(1); }, filters.q !== query.q ? 350 : 0);
    return () => clearTimeout(t);
  }, [filters]); // eslint-disable-line react-hooks/exhaustive-deps

  const load = useCallback(() => {
    setError('');
    api('/admin/users', { query: { ...query, page, limit: PAGE_SIZE } })
      .then(setResult)
      .catch((e) => setError(errorText(e)));
  }, [query, page]);
  useEffect(load, [load]);

  async function unlock(u) {
    const yes = await confirm({
      title: 'Mở khóa tài khoản',
      message: `Mở khóa cho ${u.displayName || u.email}? Người này sẽ đăng nhập lại được.`,
      confirmText: 'Mở khóa',
    });
    if (!yes) return;
    try {
      await api(`/admin/users/${u.userId}/status`, { method: 'PATCH', body: { status: 'active' } });
      toast(`Đã mở khóa ${u.email}`);
      load();
    } catch (err) {
      toast(errorText(err), 'error');
    }
  }

  const set = (k, v) => setFilters((f) => ({ ...f, [k]: v }));
  const total = result ? result.meta.total : 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));

  return (
    <>
      <PageHeader
        title="Người dùng"
        subtitle="Tìm tài khoản và khóa những tài khoản vi phạm. Tài khoản bị khóa bị đăng xuất ngay và không đăng nhập lại được."
      />
      <div className="filters">
        <input type="search" placeholder="Tìm theo email, tên hoặc số điện thoại…" value={filters.q}
          onChange={(e) => set('q', e.target.value)} aria-label="Tìm người dùng" />
        <select value={filters.status} onChange={(e) => set('status', e.target.value)} aria-label="Trạng thái">
          <option value="">Mọi trạng thái</option>
          <option value="active">Đang hoạt động</option>
          <option value="suspended">Đã khóa</option>
        </select>
      </div>
      {error && <Notice tone="error">{error}</Notice>}
      {!result && !error && <Empty>Đang tải…</Empty>}
      {result && result.data.length === 0 && <Empty>Không có người dùng nào khớp bộ lọc.</Empty>}
      {result && result.data.length > 0 && (
        <>
          <div className="muted small list-count">{total.toLocaleString('vi-VN')} người dùng</div>
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>Người dùng</th>
                  <th>Vai trò</th>
                  <th>Trạng thái</th>
                  <th>Đăng nhập gần nhất</th>
                  <th>Ngày tạo</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {result.data.map((u) => {
                  const isAdmin = u.roles.includes('admin');
                  const isMe = admin && u.userId === admin.userId;
                  const suspended = u.accountStatus === 'suspended';
                  return (
                    <tr key={u.userId} className={suspended ? 'is-off' : ''}>
                      <td>
                        <div className="strong">{u.displayName || '(chưa đặt tên)'}{isMe && <span className="muted"> (bạn)</span>}</div>
                        <div className="muted small">
                          {u.email}
                          {u.phoneNumber && <> · {u.phoneNumber}</>}
                          {!u.emailVerified && <> · <Badge tone="warn">Chưa xác thực email</Badge></>}
                        </div>
                      </td>
                      <td>{isAdmin ? <Badge tone="info">Quản trị viên</Badge> : 'Người dùng'}</td>
                      <td>{suspended ? <Badge tone="warn">Đã khóa</Badge> : <Badge tone="ok">Hoạt động</Badge>}</td>
                      <td>{formatDate(u.lastLoginAt)}</td>
                      <td>{formatDate(u.createdAt)}</td>
                      <td className="actions">
                        {isAdmin || isMe ? (
                          <span className="muted small">Không khóa được</span>
                        ) : suspended ? (
                          <button className="btn btn-sm" onClick={() => unlock(u)}>Mở khóa</button>
                        ) : (
                          <button className="btn btn-sm btn-danger-outline" onClick={() => setLocking(u)}>Khóa</button>
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          {pages > 1 && (
            <div className="pager">
              <button className="btn btn-sm" disabled={page <= 1} onClick={() => setPage(page - 1)}>← Trước</button>
              <span className="muted">Trang {page} / {pages}</span>
              <button className="btn btn-sm" disabled={page >= pages} onClick={() => setPage(page + 1)}>Sau →</button>
            </div>
          )}
        </>
      )}
      {locking && (
        <LockModal
          user={locking}
          onClose={() => setLocking(null)}
          onLocked={() => { toast(`Đã khóa ${locking.email}`); setLocking(null); load(); }}
        />
      )}
    </>
  );
}

// Khóa tài khoản kèm lý do (lưu vào nhật ký quản trị admin_action_logs)
function LockModal({ user, onClose, onLocked }) {
  const [reason, setReason] = useState('');
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);

  async function submit(e) {
    e.preventDefault();
    setError('');
    setSaving(true);
    try {
      await api(`/admin/users/${user.userId}/status`, {
        method: 'PATCH',
        body: { status: 'suspended', reason: reason.trim() || undefined },
      });
      onLocked();
    } catch (err) {
      setError(errorText(err));
      setSaving(false);
    }
  }

  return (
    <Modal
      title="Khóa tài khoản"
      onClose={onClose}
      footer={(
        <>
          <button className="btn" type="button" onClick={onClose}>Hủy</button>
          <button className="btn btn-danger" form="lock-form" disabled={saving}>Khóa tài khoản</button>
        </>
      )}
    >
      <form id="lock-form" className="form" onSubmit={submit}>
        <p className="confirm-text">
          Khóa <strong>{user.displayName || user.email}</strong> ({user.email})? Người này bị đăng xuất khỏi mọi
          thiết bị ngay và không đăng nhập lại được cho tới khi được mở khóa.
        </p>
        <Field label="Lý do (không bắt buộc)" hint="Chỉ lưu trong nhật ký quản trị, người dùng không thấy.">
          <textarea rows={3} maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} autoFocus
            placeholder="VD: Đăng tin lừa đảo" />
        </Field>
        {error && <Notice tone="error">{error}</Notice>}
      </form>
    </Modal>
  );
}
