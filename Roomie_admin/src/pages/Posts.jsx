import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { api, errorText } from '../api';
import { Badge, Empty, formatDate, Notice, PageHeader } from '../components/ui';

// B: duyệt bài đăng (API trong Roomie_backend/src/modules/posts/admin.routes.js)
const PAGE_SIZE = 30;

export const MODERATION = {
  pending: { label: 'Chờ duyệt', tone: 'warn' },
  approved: { label: 'Đã duyệt', tone: 'ok' },
  rejected: { label: 'Bị từ chối', tone: 'neutral' },
};

export const ROOM_TYPES = {
  shared_room: 'Phòng ở ghép', private_room: 'Phòng riêng', studio: 'Studio',
  apartment: 'Căn hộ', whole_house: 'Nhà nguyên căn',
};

export const POST_KINDS = { roommate: 'Người ở ghép', landlord: 'Chủ nhà cho thuê' };

/** Nhãn "Chủ nhà cho thuê"; bài ở ghép (mặc định) không gắn nhãn */
export function PostKindBadge({ post }) {
  return post.postKind === 'landlord' ? <Badge tone="info">{POST_KINDS.landlord}</Badge> : null;
}

export function formatMoney(v) {
  return `${Number(v).toLocaleString('vi-VN')} đ`;
}

/** Nhãn trạng thái duyệt, kèm "Duyệt lại" nếu bài từng đăng nay đang chờ duyệt */
export function ModerationBadges({ post }) {
  const status = MODERATION[post.moderationStatus];
  return (
    <>
      <Badge tone={status.tone}>{status.label}</Badge>
      {post.isResubmission && post.moderationStatus === 'pending' && (
        <>
          {' '}
          <span title="Bài đã từng được đăng, chủ bài vừa sửa nội dung nên cần duyệt lại">
            <Badge tone="info">Duyệt lại</Badge>
          </span>
        </>
      )}
    </>
  );
}

export default function Posts() {
  // Bộ lọc nằm trên URL để quay lại từ trang chi tiết vẫn giữ nguyên
  const [params, setParams] = useSearchParams();
  const [filters, setFilters] = useState(() => ({
    q: params.get('q') || '',
    moderationStatus: params.get('status') in MODERATION || params.get('status') === 'all' ? params.get('status') : 'pending',
    postKind: params.get('kind') in POST_KINDS ? params.get('kind') : '',
  }));
  const [query, setQuery] = useState(filters);
  const [page, setPage] = useState(() => Math.max(1, parseInt(params.get('page'), 10) || 1));
  const [result, setResult] = useState(null);
  const [error, setError] = useState('');

  // Gõ ô tìm kiếm: chờ 350ms sau phím cuối mới tải
  useEffect(() => {
    if (filters === query) return undefined;
    const t = setTimeout(() => { setQuery(filters); setPage(1); }, filters.q !== query.q ? 350 : 0);
    return () => clearTimeout(t);
  }, [filters]); // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    let stale = false; // kết quả của bộ lọc cũ về muộn thì bỏ qua
    setError('');
    const { postKind, ...rest } = query;
    api('/admin/room-posts', { query: { ...rest, ...(postKind && { postKind }), page, limit: PAGE_SIZE } })
      .then((r) => { if (!stale) setResult(r); })
      .catch((e) => { if (!stale) { setResult(null); setError(errorText(e)); } });
    const next = {};
    if (query.q) next.q = query.q;
    if (query.moderationStatus !== 'pending') next.status = query.moderationStatus;
    if (query.postKind) next.kind = query.postKind;
    if (page > 1) next.page = String(page);
    setParams(next, { replace: true });
    return () => { stale = true; };
  }, [query, page]); // eslint-disable-line react-hooks/exhaustive-deps

  const set = (k, v) => setFilters((f) => ({ ...f, [k]: v }));
  const total = result ? result.meta.total : 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));
  const search = params.toString();

  return (
    <>
      <PageHeader
        title="Duyệt bài đăng"
        subtitle="Xem bài chủ phòng gửi lên rồi duyệt hoặc từ chối. Bài chờ duyệt xếp theo thời gian gửi, cũ nhất lên đầu."
      />
      <div className="filters">
        <input type="search" placeholder="Tìm theo tiêu đề, địa chỉ, tên hoặc email chủ bài…" value={filters.q} maxLength={100}
          onChange={(e) => set('q', e.target.value)} aria-label="Tìm bài đăng" />
        <select value={filters.moderationStatus} onChange={(e) => set('moderationStatus', e.target.value)} aria-label="Trạng thái">
          <option value="pending">Chờ duyệt</option>
          <option value="approved">Đã duyệt</option>
          <option value="rejected">Bị từ chối</option>
          <option value="all">Tất cả</option>
        </select>
        <select value={filters.postKind} onChange={(e) => set('postKind', e.target.value)} aria-label="Loại bài">
          <option value="">Mọi loại bài</option>
          <option value="roommate">{POST_KINDS.roommate}</option>
          <option value="landlord">{POST_KINDS.landlord}</option>
        </select>
      </div>
      {error && <Notice tone="error">{error}</Notice>}
      {!result && !error && <Empty>Đang tải…</Empty>}
      {result && result.data.length === 0 && (
        <Empty>
          {query.moderationStatus === 'pending' && !query.q.trim() && !query.postKind && page === 1
            ? 'Không có bài nào đang chờ duyệt.' : 'Không có bài nào khớp bộ lọc.'}
        </Empty>
      )}
      {result && result.data.length > 0 && (
        <>
          <div className="muted small list-count">{total.toLocaleString('vi-VN')} bài đăng</div>
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>Bài đăng</th>
                  <th>Chủ bài</th>
                  <th>Trạng thái</th>
                  <th>Gửi lúc</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {result.data.map((p) => (
                  <tr key={p.postId}>
                    <td>
                      <div className="post-cell">
                        {p.coverImageUrl
                          ? <img className="post-thumb" src={p.coverImageUrl} alt="" loading="lazy" />
                          : <span className="post-thumb" />}
                        <div>
                          <div className="strong">{p.title} <PostKindBadge post={p} /></div>
                          <div className="muted small">
                            {[ROOM_TYPES[p.roomType], `${formatMoney(p.monthlyRent)}/tháng`, p.addressText].filter(Boolean).join(' · ')}
                          </div>
                        </div>
                      </div>
                    </td>
                    <td>
                      <div>{p.owner.displayName || '(chưa đặt tên)'}</div>
                      <div className="muted small">{p.owner.email}</div>
                    </td>
                    <td><ModerationBadges post={p} /></td>
                    <td>{formatDate(p.submittedAt)}</td>
                    <td className="actions">
                      <Link className="btn btn-sm" to={`/posts/${p.postId}`} state={{ search }}>Xem</Link>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
      {result && (pages > 1 || page > 1) && (
        <div className="pager">
          <button className="btn btn-sm" disabled={page <= 1} onClick={() => setPage(Math.min(page - 1, pages))}>← Trước</button>
          <span className="muted">Trang {page} / {pages}</span>
          <button className="btn btn-sm" disabled={page >= pages} onClick={() => setPage(page + 1)}>Sau →</button>
        </div>
      )}
    </>
  );
}
