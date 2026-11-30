import { useEffect, useState } from 'react';
import { api, errorText } from '../api';
import ColumnChart from '../components/ColumnChart';
import {
  DAY_NAMES, Heatmap, HBars, Legend, LineChart, money, num, pct, RangePlot, SegmentedBar, Sparkline,
} from '../components/Charts';
import { Badge, Empty, formatDate, Notice, PageHeader } from '../components/ui';

const RANGES = [
  { days: 7, label: '7 ngày' },
  { days: 30, label: '30 ngày' },
  { days: 90, label: '90 ngày' },
];
const RANGE_KEY = 'roomie_admin_dashboard_days';

const KPIS = [
  { key: 'newUsers', label: 'Người dùng mới', color: 'var(--chart-5)' },
  { key: 'newPosts', label: 'Bài đăng mới', color: 'var(--chart-1)' },
  { key: 'contacts', label: 'Lượt liên hệ chủ phòng', color: 'var(--chart-2)' },
  { key: 'saves', label: 'Lượt lưu phòng', color: 'var(--chart-3)' },
];

// Màu gắn với từng dãy, không đổi theo thứ hạng
const ACTIVITY = [
  { key: 'newPosts', label: 'Bài đăng mới', short: 'Bài đăng', color: 'var(--chart-1)' },
  { key: 'contacts', label: 'Lượt liên hệ', short: 'Liên hệ', color: 'var(--chart-2)' },
  { key: 'saves', label: 'Lượt lưu phòng', short: 'Lưu phòng', color: 'var(--chart-3)' },
];

const FUNNEL = {
  registered: 'Đăng ký tài khoản',
  profile: 'Hoàn thành hồ sơ',
  quiz: 'Làm trắc nghiệm',
  saved: 'Lưu phòng',
  contacted: 'Liên hệ chủ phòng',
};

const ROOM_TYPES = {
  shared_room: 'Phòng ở ghép', private_room: 'Phòng riêng', studio: 'Studio',
  apartment: 'Căn hộ', whole_house: 'Nhà nguyên căn',
};

const STATUSES = [
  { key: 'searching', label: 'Đang tìm người', color: 'var(--chart-1)' },
  { key: 'filled', label: 'Đã đủ người', color: 'var(--chart-2)' },
  { key: 'pending', label: 'Chờ duyệt', color: 'var(--chart-4)' },
  { key: 'hidden', label: 'Đã ẩn', color: 'var(--chart-5)' },
  { key: 'expired', label: 'Hết hạn', color: 'var(--chart-3)' },
  { key: 'rejected', label: 'Bị từ chối', color: 'var(--chart-6)' },
];

const CHANNELS = [
  { key: 'zalo', label: 'Zalo', color: 'var(--chart-2)' },
  { key: 'call', label: 'Gọi điện', color: 'var(--chart-1)' },
];

function readRange() {
  try {
    const d = Number(localStorage.getItem(RANGE_KEY));
    return RANGES.some((r) => r.days === d) ? d : 30;
  } catch {
    return 30;
  }
}

// Nhãn khoảng giá ngắn cho trục ngang: "Dưới 1 tr" -> "< 1", "1–2 tr" -> "1–2", "Từ 7 tr" -> "≥ 7"
const shortRent = (l) => l.replace(' tr', '').replace('Dưới ', '< ').replace('Từ ', '≥ ');
const shortProvince = (p) => p.replace(/^(Thành phố|Tỉnh) /, '');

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

  const weekly = data && data.unit === 'week';

  return (
    <>
      <PageHeader
        title="Tổng quan"
        subtitle={data ? `Từ ${dm(data.from)} đến ${dm(data.to)}/${data.to.slice(0, 4)} · so với ${days} ngày liền trước` : 'Tình hình hoạt động của app'}
        actions={(
          <>
            <div className="segmented" role="group" aria-label="Khoảng thời gian">
              {RANGES.map((r) => (
                <button key={r.days} type="button" className={r.days === days ? 'active' : ''} aria-pressed={r.days === days}
                  onClick={() => setDays(r.days)}>{r.label}</button>
              ))}
            </div>
            <button type="button" className="btn btn-sm" onClick={() => setAsTable((v) => !v)}>
              {asTable ? 'Xem biểu đồ' : 'Xem dạng bảng'}
            </button>
          </>
        )}
      />
      {error && <Notice tone="error">{error}</Notice>}
      {!data && !error && <Empty>Đang tải…</Empty>}
      {data && data.kpis && <Body data={data} days={days} weekly={weekly} asTable={asTable} />}
    </>
  );
}

function Body({ data, days, weekly, asTable }) {
  const labels = data.buckets.map(dm);
  const tooltipLabels = data.buckets.map((b, i) => {
    if (!weekly) return new Date(`${b}T00:00:00`).toLocaleDateString('vi-VN', { weekday: 'long', day: '2-digit', month: '2-digit' });
    const end = data.buckets[i + 1];
    // Tính theo UTC để không bị lệch ngày do múi giờ máy
    const last = end ? new Date(Date.parse(`${end}T00:00:00Z`) - 864e5).toISOString().slice(0, 10) : data.to;
    return `Tuần ${dm(b)} – ${dm(last)}`;
  });
  const { todo } = data;
  const series = ACTIVITY.map((a) => ({ ...a, values: data.kpis[a.key].series }));
  const activityTotal = series.reduce((sum, s) => sum + s.values.reduce((a, b) => a + b, 0), 0);
  const funnelTop = data.funnel[0]?.count || 0;
  const statusParts = STATUSES.map((s) => ({ ...s, value: data.postStatus.find((x) => x.status === s.key)?.count || 0 }));
  const channelParts = CHANNELS.map((c) => ({ ...c, value: data.channels.find((x) => x.channel === c.key)?.count || 0 }));
  const channelTotal = channelParts.reduce((a, b) => a + b.value, 0);
  const heatTotal = data.heatmap.flat().reduce((a, b) => a + b, 0);
  const periodText = `${days} ngày qua`;

  return (
    <>
      <div className="kpis">
        {KPIS.map((k) => <KpiTile key={k.key} {...k} kpi={data.kpis[k.key]} days={days} />)}
      </div>

      <div className="todo-strip">
        <TodoItem label="Bài đăng chờ duyệt" value={todo.pendingPosts} attention={todo.pendingPosts > 0}
          sub={todo.oldestPendingAt ? `Bài cũ nhất gửi ${formatDate(todo.oldestPendingAt)}` : 'Không có bài nào đang chờ'} />
        <TodoItem label="Báo cáo chưa xử lý" value={todo.openReports} attention={todo.openReports > 0} sub="Đã gửi hoặc đang xem xét" />
        <TodoItem label="Phòng đang hiển thị" value={todo.livePosts} sub="Đã duyệt, còn tìm người, chưa hết hạn" />
      </div>

      <div className="dash-grid">
        <Card wide title="Hoạt động theo thời gian" note={`${weekly ? 'Theo tuần' : 'Theo ngày'} · ${periodText}`}
          empty={activityTotal === 0 && `Chưa có hoạt động nào trong ${periodText}`}
          asTable={asTable} table={(
            <Table head={[weekly ? 'Tuần bắt đầu' : 'Ngày', ...ACTIVITY.map((a) => a.label)]}
              rows={data.buckets.map((b, i) => [`${dm(b)}/${b.slice(0, 4)}`, ...series.map((s) => num(s.values[i]))])} />
          )}>
          <Legend items={series.map((s) => ({ key: s.key, label: s.label, color: s.color, value: num(s.values.reduce((a, b) => a + b, 0)) }))} />
          <LineChart series={series} labels={labels} tooltipLabels={tooltipLabels} />
        </Card>

        <Card title="Hành trình người dùng" note="Số người đã làm tới bước này (và mọi bước trước) · toàn bộ thời gian"
          empty={funnelTop === 0 && 'Chưa có người dùng nào'}
          asTable={asTable} table={(
            <Table head={['Bước', 'Số người', 'So với bước đầu', 'So với bước trước']}
              rows={data.funnel.map((f, i) => [FUNNEL[f.key], num(f.count), pct(f.count, funnelTop), i ? pct(f.count, data.funnel[i - 1].count) : '—'])} />
          )}>
          <HBars max={funnelTop || 1} rows={data.funnel.map((f, i) => ({
            key: f.key, label: FUNNEL[f.key], value: f.count,
            note: i ? `${pct(f.count, data.funnel[i - 1].count)} bước trước` : '100%',
            tip: `${pct(f.count, funnelTop)} so với số người đăng ký`,
          }))} />
        </Card>

        <Card title="Phân bố giá thuê" note={`${num(data.rent.count)} phòng đã duyệt · trung vị ${money(data.rent.median)} / tháng · trục ngang: triệu đồng`}
          empty={data.rent.count === 0 && 'Chưa có phòng nào được duyệt'}
          asTable={asTable} table={(
            <Table head={['Giá thuê / tháng', 'Số phòng']} rows={data.rent.buckets.map((b) => [b.label, num(b.count)])} />
          )}>
          <ColumnChart values={data.rent.buckets.map((b) => b.count)} labels={data.rent.buckets.map((b) => shortRent(b.label))}
            tooltipLabels={data.rent.buckets.map((b) => `Giá ${b.label}`)} unitLabel="phòng" allLabels />
        </Card>

        <Card title="Giá theo loại phòng" note="Thấp nhất – cao nhất, chấm tròn là giá trung vị"
          empty={data.roomTypes.length === 0 && 'Chưa có phòng nào được duyệt'}
          asTable={asTable} table={(
            <Table head={['Loại phòng', 'Số phòng', 'Thấp nhất', 'Trung vị', 'Cao nhất']}
              rows={data.roomTypes.map((r) => [ROOM_TYPES[r.roomType] || r.roomType, num(r.count), money(r.min), money(r.median), money(r.max)])} />
          )}>
          <RangePlot rows={data.roomTypes.map((r) => ({ ...r, key: r.roomType, label: ROOM_TYPES[r.roomType] || r.roomType }))} />
        </Card>

        <Card title="Khu vực nhiều phòng nhất" note="Phường có nhiều phòng đã duyệt nhất · kèm giá trung bình"
          empty={data.topAreas.length === 0 && 'Chưa có phòng nào được duyệt'}
          asTable={asTable} table={(
            <Table head={['Phường', 'Tỉnh / thành', 'Số phòng', 'Giá trung bình']}
              rows={data.topAreas.map((a) => [a.ward, a.province, num(a.count), money(a.avgRent)])} />
          )}>
          <HBars rows={data.topAreas.map((a) => ({
            key: `${a.ward}|${a.province}`, label: a.ward, sub: shortProvince(a.province), value: a.count, note: `TB ${money(a.avgRent)}`,
          }))} />
        </Card>

        <Card title="Trạng thái bài đăng" note="Toàn bộ bài đã gửi (không tính bài nháp, bài đã xóa)"
          empty={statusParts.every((p) => p.value === 0) && 'Chưa có bài đăng nào'}
          asTable={asTable} table={(
            <Table head={['Trạng thái', 'Số bài', 'Tỷ lệ']}
              rows={statusParts.map((p) => [p.label, num(p.value), pct(p.value, statusParts.reduce((a, b) => a + b.value, 0))])} />
          )}>
          <SegmentedBar tall parts={statusParts} unit="bài" />
        </Card>

        <Card title="Kênh liên hệ" note={`Người tìm phòng bấm liên hệ qua kênh nào · ${periodText}`}
          empty={channelTotal === 0 && `Chưa có lượt liên hệ nào trong ${periodText}`}
          asTable={asTable} table={(
            <Table head={['Kênh', 'Lượt', 'Tỷ lệ']} rows={channelParts.map((p) => [p.label, num(p.value), pct(p.value, channelTotal)])} />
          )}>
          <SegmentedBar parts={channelParts} unit="lượt" />
        </Card>

        <Card wide title="Giờ cao điểm" note={`Đăng ký, đăng bài, lưu phòng và liên hệ gộp lại · theo giờ Việt Nam · ${periodText}`}
          empty={heatTotal === 0 && `Chưa có hoạt động nào trong ${periodText}`}
          asTable={asTable} table={(
            <Table head={['Thứ', ...Array.from({ length: 12 }, (_, s) => `${s * 2}–${s * 2 + 2}h`)]}
              rows={data.heatmap.map((row, d) => [DAY_NAMES[d], ...row.map(num)])} />
          )}>
          <Heatmap grid={data.heatmap} />
        </Card>
      </div>
    </>
  );
}

function KpiTile({ label, color, kpi, days }) {
  const { value, previous, series } = kpi;
  let delta;
  if (previous === 0) delta = value > 0 ? { text: '▲ Mới', tone: 'up' } : { text: 'Chưa có', tone: 'flat' };
  else {
    const p = Math.round(((value - previous) / previous) * 100);
    delta = p === 0 ? { text: '= Không đổi', tone: 'flat' }
      : { text: `${p > 0 ? '▲' : '▼'} ${Math.abs(p)}%`, tone: p > 0 ? 'up' : 'down' };
  }
  return (
    <div className="tile kpi">
      <div className="tile-label">{label}</div>
      <div className="kpi-row">
        <div className="tile-value">{num(value)}</div>
        <span className={`delta delta-${delta.tone}`}>{delta.text}</span>
      </div>
      <Sparkline values={series} color={color} />
      <div className="muted small">{days} ngày trước đó: {num(previous)}</div>
    </div>
  );
}

function TodoItem({ label, value, sub, attention }) {
  return (
    <div className={`todo-item${attention ? ' attention' : ''}`}>
      <div className="todo-value">{num(value)}</div>
      <div>
        <div className="todo-label">{label} {attention && <Badge tone="warn">Cần xử lý</Badge>}</div>
        <div className="muted small">{sub}</div>
      </div>
    </div>
  );
}

function Card({ title, note, wide, empty, asTable, table, children }) {
  return (
    <section className={`chart-card${wide ? ' wide' : ''}`}>
      <div className="chart-head">
        <h3>{title}</h3>
        {note && <div className="muted small">{note}</div>}
      </div>
      {empty ? <div className="card-empty muted small">{empty}</div> : asTable ? table : children}
    </section>
  );
}

function Table({ head, rows }) {
  return (
    <div className="table-wrap">
      <table className="table table-compact">
        <thead><tr>{head.map((h, i) => <th key={h} className={i ? 'num' : ''}>{h}</th>)}</tr></thead>
        <tbody>
          {rows.map((r, i) => <tr key={i}>{r.map((c, j) => <td key={j} className={j ? 'num' : ''}>{c}</td>)}</tr>)}
        </tbody>
      </table>
    </div>
  );
}
