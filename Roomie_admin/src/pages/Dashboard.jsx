import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api, errorText } from '../api';
import ColumnChart from '../components/ColumnChart';
import { Badge, Empty, formatDate, Notice, PageHeader } from '../components/ui';

const RANGES = [
  { days: 7, label: '7 ngày' },
  { days: 30, label: '30 ngày' },
  { days: 90, label: '90 ngày' },
];
const RANGE_KEY = 'roomie_admin_dashboard_days';

const CHARTS = [
  { key: 'newPosts', title: 'Bài đăng mới', unit: 'bài đăng', note: 'Bài chủ phòng gửi lên (kể cả chờ duyệt)' },
  { key: 'contactClicks', title: 'Lượt liên hệ chủ phòng', unit: 'lượt liên hệ', note: 'Bấm nút liên hệ trên trang chi tiết phòng' },
  { key: 'saves', title: 'Lượt lưu phòng', unit: 'lượt lưu', note: 'Phòng được người tìm phòng lưu lại' },
];

function readRange() {
  try {
    const d = Number(localStorage.getItem(RANGE_KEY));
    return RANGES.some((r) => r.days === d) ? d : 30;
  } catch {
    return 30;
  }
}

const dm = (iso) => `${iso.slice(8, 10)}/${iso.slice(5, 7)}`;

export default function Dashboard() {
  const [days, setDays] = useState(readRange);
  const [data, setData] = useState(null);
  const [error, setError] = useState('');
  const [asTable, setAsTable] = useState(false);

  useEffect(() => {
    let alive = true;
    setError('');
    api('/admin/dashboard', { query: { days } })
      .then(({ data: d }) => alive && setData(d))
      .catch((e) => alive && setError(errorText(e)));
    try { localStorage.setItem(RANGE_KEY, String(days)); } catch { /* bỏ qua */ }
    return () => { alive = false; };
  }, [days]);

  const s = data && data.stats;
  const weekly = data && data.unit === 'week';
  const labels = data ? data.series.buckets.map(dm) : [];
  const tooltipLabels = data ? data.series.buckets.map((b, i) => {
    if (!weekly) return new Date(`${b}T00:00:00`).toLocaleDateString('vi-VN', { weekday: 'long', day: '2-digit', month: '2-digit' });
    const end = data.series.buckets[i + 1];
    // Tính theo UTC để không bị lệch ngày do múi giờ máy
    const last = end ? new Date(Date.parse(`${end}T00:00:00Z`) - 864e5).toISOString().slice(0, 10) : data.to;
    return `Tuần ${dm(b)} – ${dm(last)}`;
  }) : [];

  return (
    <>
      <PageHeader
        title="Tổng quan"
        subtitle={data ? `Từ ${dm(data.from)} đến ${dm(data.to)}/${data.to.slice(0, 4)}${weekly ? ' · biểu đồ theo tuần' : ' · biểu đồ theo ngày'}` : 'Tình hình hoạt động của app'}
        actions={(
          <div className="segmented" role="group" aria-label="Khoảng thời gian">
            {RANGES.map((r) => (
              <button key={r.days} type="button" className={r.days === days ? 'active' : ''} aria-pressed={r.days === days}
                onClick={() => setDays(r.days)}>{r.label}</button>
            ))}
          </div>
        )}
      />
      {error && <Notice tone="error">{error}</Notice>}
      {!data && !error && <Empty>Đang tải…</Empty>}
      {s && (
        <>
          <div className="tiles">
            <StatTile label="Bài đăng chờ duyệt" value={s.pendingPosts} attention={s.pendingPosts > 0}
              sub={s.oldestPendingAt ? `Bài cũ nhất gửi ${formatDate(s.oldestPendingAt)}` : 'Không có bài nào đang chờ'} />
            <StatTile label="Báo cáo chưa xử lý" value={s.openReports} attention={s.openReports > 0}
              sub="Đã gửi hoặc đang xem xét" />
            <StatTile label="Góp ý mới" value={s.newFeedback} attention={s.newFeedback > 0}
              sub="Chưa ai phản hồi" />
            <StatTile label={`Người dùng mới (${days} ngày)`} value={s.newUsers}
              sub={`Tổng ${s.totalUsers.toLocaleString('vi-VN')} người dùng`} />
            <StatTile label="Phòng đang hiển thị" value={s.livePosts}
              sub="Đã duyệt, còn tìm người, chưa hết hạn" />
          </div>

          <div className="section-head">
            <h2>Hoạt động</h2>
            <button type="button" className="btn btn-sm" onClick={() => setAsTable((v) => !v)}>
              {asTable ? 'Xem dạng biểu đồ' : 'Xem dạng bảng'}
            </button>
          </div>

          {asTable ? (
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>{weekly ? 'Tuần bắt đầu' : 'Ngày'}</th>
                    {CHARTS.map((c) => <th key={c.key} className="num">{c.title}</th>)}
                  </tr>
                </thead>
                <tbody>
                  {data.series.buckets.map((b, i) => (
                    <tr key={b}>
                      <td>{dm(b)}/{b.slice(0, 4)}</td>
                      {CHARTS.map((c) => <td key={c.key} className="num">{data.series[c.key][i]}</td>)}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : (
            <div className="charts">
              {CHARTS.map((c) => {
                const values = data.series[c.key];
                const total = values.reduce((a, b) => a + b, 0);
                return (
                  <section key={c.key} className="chart-card">
                    <div className="chart-head">
                      <h3>{c.title}</h3>
                      <div className="chart-total">{total.toLocaleString('vi-VN')}</div>
                      <div className="muted small">{c.note}</div>
                    </div>
                    <ColumnChart values={values} labels={labels} tooltipLabels={tooltipLabels} unitLabel={c.unit} />
                    {total === 0 && <div className="chart-empty muted small">Chưa có {c.unit} nào trong {days} ngày qua</div>}
                  </section>
                );
              })}
            </div>
          )}
          <p className="muted small">
            Duyệt bài, báo cáo và người dùng sẽ có trang riêng (đang ở mục <Link to="/posts">Sắp có</Link>).
          </p>
        </>
      )}
    </>
  );
}

function StatTile({ label, value, sub, attention }) {
  return (
    <div className="tile">
      <div className="tile-label">
        {label}
        {attention && <Badge tone="warn">Cần xử lý</Badge>}
      </div>
      <div className="tile-value">{value.toLocaleString('vi-VN')}</div>
      <div className="muted small">{sub}</div>
    </div>
  );
}
