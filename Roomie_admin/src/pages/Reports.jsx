import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { api, errorText } from '../api';
import { Badge, Empty, formatDate, Notice, PageHeader } from '../components/ui';

// B: xử lý báo cáo (API trong Roomie_backend/src/modules/posts/admin.routes.js)
const PAGE_SIZE = 30;

export const REPORT_STATUS = {
  submitted: { label: 'Mới gửi', tone: 'warn' },
  under_review: { label: 'Đang xem xét', tone: 'info' },
  resolved: { label: 'Đã xử lý', tone: 'ok' },
  rejected: { label: 'Đã bác bỏ', tone: 'neutral' },
};

export const REPORT_REASONS = {
  false_information: 'Thông tin sai', scam: 'Lừa đảo', inappropriate_content: 'Nội dung không phù hợp',
  duplicate: 'Bài trùng lặp', other: 'Lý do khác',
};

// B5: báo cáo bài đăng hoặc báo cáo một đánh giá trong bài
export const REPORT_TARGETS = { post: 'Bài đăng', review: 'Đánh giá' };

export function Stars({ rating }) {
  return <span title={`${rating}/5 sao`}>{'★'.repeat(rating)}{'☆'.repeat(5 - rating)}</span>;
}

export function ReportBadge({ status }) {
  return <Badge tone={REPORT_STATUS[status].tone}>{REPORT_STATUS[status].label}</Badge>;
}

export default function Reports() {
  // Bộ lọc nằm trên URL để quay lại từ trang chi tiết vẫn giữ nguyên
  const [params, setParams] = useSearchParams();
  const [filters, setFilters] = useState(() => ({
    q: params.get('q') || '',
    status: params.get('status') in REPORT_STATUS || params.get('status') === 'all' ? params.get('status') : 'open',
    reasonCode: params.get('reason') in REPORT_REASONS ? params.get('reason') : '',
    postId: params.get('postId') || '', // mở từ trang chi tiết bài
    target: params.get('target') in REPORT_TARGETS ? params.get('target') : '',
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
    api('/admin/reports', { query: { ...query, page, limit: PAGE_SIZE } })
      .then((r) => { if (!stale) setResult(r); })
      .catch((e) => { if (!stale) { setResult(null); setError(errorText(e)); } });
    const next = {};
    if (query.q) next.q = query.q;
    if (query.status !== 'open') next.status = query.status;
    if (query.reasonCode) next.reason = query.reasonCode;
    if (query.postId) next.postId = query.postId;
    if (query.target) next.target = query.target;
    if (page > 1) next.page = String(page);
    setParams(next, { replace: true });
    return () => { stale = true; };
  }, [query, page]); // eslint-disable-line react-hooks/exhaustive-deps

  const set = (k, v) => setFilters((f) => ({ ...f, [k]: v }));
  const total = result ? result.meta.total : 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));
  const search = params.toString();
  const unfiltered = query.status === 'open' && !query.q.trim() && !query.reasonCode && !query.postId && !query.target
    && page === 1;

  return (
    <>
      <PageHeader
        title="Báo cáo vi phạm"
        subtitle="Xem báo cáo của người dùng về bài đăng và đánh giá. Báo cáo chưa xử lý xếp theo thời gian gửi, cũ nhất lên đầu."
      />
      <div className="filters">
        <input type="search" placeholder="Tìm theo tiêu đề bài, tên hoặc email người báo cáo, chủ bài, người viết đánh giá…" value={filters.q}
          maxLength={100} onChange={(e) => set('q', e.target.value)} aria-label="Tìm báo cáo" />
        <select value={filters.status} onChange={(e) => set('status', e.target.value)} aria-label="Trạng thái">
          <option value="open">Chưa xử lý</option>
          {Object.entries(REPORT_STATUS).map(([k, s]) => <option key={k} value={k}>{s.label}</option>)}
          <option value="all">Tất cả</option>
        </select>
        <select value={filters.reasonCode} onChange={(e) => set('reasonCode', e.target.value)} aria-label="Lý do">
          <option value="">Tất cả</option>
          {Object.entries(REPORT_REASONS).map(([k, label]) => <option key={k} value={k}>{label}</option>)}
        </select>
        <select value={filters.target} onChange={(e) => set('target', e.target.value)} aria-label="Loại báo cáo">
          <option value="">Bài đăng và đánh giá</option>
          {Object.entries(REPORT_TARGETS).map(([k, label]) => <option key={k} value={k}>{label}</option>)}
        </select>
      </div>
      {filters.postId && (
        <Notice>
          Đang xem báo cáo của một bài đăng.{' '}
          <button className="btn btn-sm" onClick={() => set('postId', '')}>Bỏ lọc theo bài</button>
        </Notice>
      )}
      {error && <Notice tone="error">{error}</Notice>}
      {!result && !error && <Empty>Đang tải…</Empty>}
      {result && result.data.length === 0 && (
        <Empty>{unfiltered ? 'Không có báo cáo nào cần xử lý.' : 'Không có báo cáo nào khớp bộ lọc.'}</Empty>
      )}
      {result && result.data.length > 0 && (
        <>
          <div className="muted small list-count">{total.toLocaleString('vi-VN')} báo cáo</div>
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>Bị báo cáo</th>
                  <th>Lý do</th>
                  <th>Người báo cáo</th>
                  <th>Trạng thái</th>
                  <th>Gửi lúc</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {result.data.map((r) => (
                  <tr key={r.reportId}>
                    <td>
                      <div className="post-cell">
                        {r.post && r.post.coverImageUrl
                          ? <img className="post-thumb" src={r.post.coverImageUrl} alt="" loading="lazy" />
                          : <span className="post-thumb" />}
                        <div>
                          <div className="strong">
                            {r.targetType === 'review' && <><Badge tone="info">Đánh giá</Badge>{' '}</>}
                            {r.post ? r.post.title : '(bài không còn)'}
                          </div>
                          {r.review && (
                            <div className="small post-text">
                              <Stars rating={r.review.rating} />
                              {' '}{r.review.comment || <span className="muted">(không có nhận xét)</span>}
                              <span className="muted">
                                {' · '}{r.review.reviewer ? (r.review.reviewer.displayName || r.review.reviewer.email) : '?'}
                                {r.review.isHidden && ' · Đã ẩn'}{r.review.isDeleted && ' · Người viết đã xóa'}
                              </span>
                            </div>
                          )}
                          <div className="muted small">
                            {[r.owner && (r.owner.displayName || r.owner.email), r.post && r.post.isDeleted && 'Đã xóa']
                              .filter(Boolean).join(' · ')}
                          </div>
                        </div>
                      </div>
                    </td>
                    <td>
                      <div>{REPORT_REASONS[r.reasonCode]}</div>
                      <div className="muted small post-text">
                        {[r.description, r.attachmentCount > 0 && `${r.attachmentCount} ảnh`].filter(Boolean).join(' · ')}
                      </div>
                    </td>
                    <td>
                      <div>{r.reporter.displayName || '(chưa đặt tên)'}</div>
                      <div className="muted small">{r.reporter.email}</div>
                    </td>
                    <td>
                      <ReportBadge status={r.status} />
                      {r.openReportsOnPost >= 2 && (
                        <>
                          {' '}
                          <span title={r.targetType === 'review'
                            ? 'Số báo cáo chưa xử lý của đánh giá này' : 'Số báo cáo chưa xử lý của bài này'}>
                            <Badge tone="warn">{r.openReportsOnPost} báo cáo</Badge>
                          </span>
                        </>
                      )}
                    </td>
                    <td>{formatDate(r.createdAt)}</td>
                    <td className="actions">
                      <Link className="btn btn-sm" to={`/reports/${r.reportId}`} state={{ search }}>Xem</Link>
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
