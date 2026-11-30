import { useEffect, useRef, useState } from 'react';

// Các biểu đồ SVG / HTML thuần cho trang Tổng quan.
// Quy tắc chung: nét mảnh, lưới nhạt, chữ dùng màu chữ (không dùng màu dãy), rê chuột hiện số.

export function niceStep(max) {
  if (max <= 4) return 1;
  const raw = max / 4;
  const mag = 10 ** Math.floor(Math.log10(raw));
  const n = raw / mag;
  return (n <= 1 ? 1 : n <= 2 ? 2 : n <= 5 ? 5 : 10) * mag;
}

export const num = (v) => Number(v || 0).toLocaleString('vi-VN');
// 3200000 -> "3,2 tr"
export const money = (v) => (v == null ? '—'
  : `${(v / 1e6).toLocaleString('vi-VN', { maximumFractionDigits: v % 1e6 === 0 ? 0 : 1 })} tr`);
export const pct = (a, b) => (b ? `${Math.round((a / b) * 100)}%` : '—');

function useWidth() {
  const ref = useRef(null);
  const [width, setWidth] = useState(0);
  useEffect(() => {
    const el = ref.current;
    const ro = new ResizeObserver(([e]) => setWidth(Math.floor(e.contentRect.width)));
    ro.observe(el);
    return () => ro.disconnect();
  }, []);
  return [ref, width];
}

/* Đường nhỏ trong ô chỉ số, không trục */
export function Sparkline({ values, color = 'var(--chart-1)', height = 36 }) {
  const [ref, width] = useWidth();
  const max = Math.max(1, ...values);
  const n = values.length;
  const x = (i) => (n > 1 ? 2 + (i / (n - 1)) * (width - 4) : width / 2);
  const y = (v) => height - 3 - (v / max) * (height - 6);
  const pts = values.map((v, i) => `${x(i)},${y(v)}`).join(' ');
  return (
    <div ref={ref} className="spark" aria-hidden="true">
      {width > 0 && n > 0 && (
        <svg width={width} height={height}>
          <polygon points={`${x(0)},${height} ${pts} ${x(n - 1)},${height}`} fill={color} opacity="0.1" />
          <polyline points={pts} fill="none" stroke={color} strokeWidth="2" strokeLinejoin="round" strokeLinecap="round" />
          <circle cx={x(n - 1)} cy={y(values[n - 1])} r="3" fill={color} stroke="var(--surface)" strokeWidth="2" />
        </svg>
      )}
    </div>
  );
}

/* Biểu đồ đường nhiều dãy, một trục; rê chuột hiện đường dọc + số của mọi dãy */
const LC = { height: 240, top: 14, right: 84, bottom: 26, left: 34 };

export function LineChart({ series, labels, tooltipLabels }) {
  const [ref, width] = useWidth();
  const [hover, setHover] = useState(null);
  const n = labels.length;
  const max = Math.max(0, ...series.flatMap((s) => s.values));
  const step = niceStep(max);
  const top = Math.max(step, Math.ceil(max / step) * step);
  const ticks = [];
  for (let t = 0; t <= top; t += step) ticks.push(t);

  const plotW = Math.max(0, width - LC.left - LC.right);
  const plotH = LC.height - LC.top - LC.bottom;
  const x = (i) => LC.left + (n > 1 ? (i / (n - 1)) * plotW : plotW / 2);
  const y = (v) => LC.top + plotH - (v / top) * plotH;
  const labelIdx = new Set([0, Math.floor((n - 1) / 2), n - 1]);

  // Nhãn tên ở cuối mỗi đường, đẩy ra cho khỏi chồng nhau
  const ends = series.map((s) => ({ s, y: y(s.values[n - 1] || 0) })).sort((a, b) => a.y - b.y);
  for (let i = 1; i < ends.length; i++) ends[i].y = Math.max(ends[i].y, ends[i - 1].y + 14);

  function onMove(e) {
    const rect = e.currentTarget.getBoundingClientRect();
    const px = e.clientX - rect.left;
    const i = n > 1 ? Math.round(((px - LC.left) / plotW) * (n - 1)) : 0;
    setHover(Math.min(n - 1, Math.max(0, i)));
  }

  return (
    <div className="chart" ref={ref}>
      {width > 0 && (
        <svg width={width} height={LC.height} role="img" aria-label="Biểu đồ hoạt động theo thời gian"
          onMouseMove={onMove} onMouseLeave={() => setHover(null)}>
          {ticks.map((t) => (
            <g key={t}>
              <line x1={LC.left} x2={LC.left + plotW} y1={y(t)} y2={y(t)} className={t === 0 ? 'chart-baseline' : 'chart-grid'} />
              <text x={LC.left - 8} y={y(t)} className="chart-tick" textAnchor="end" dominantBaseline="middle">{t}</text>
            </g>
          ))}
          {labels.map((l, i) => labelIdx.has(i) && (
            <text key={i} x={x(i)} y={LC.height - 8} className="chart-tick"
              textAnchor={i === 0 && n > 1 ? 'start' : i === n - 1 && n > 1 ? 'end' : 'middle'}>{l}</text>
          ))}
          {hover !== null && <line x1={x(hover)} x2={x(hover)} y1={LC.top} y2={LC.top + plotH} className="chart-cross" />}
          {series.map((s) => (
            <polyline key={s.key} fill="none" stroke={s.color} strokeWidth="2" strokeLinejoin="round" strokeLinecap="round"
              points={s.values.map((v, i) => `${x(i)},${y(v)}`).join(' ')} />
          ))}
          {hover !== null && series.map((s) => (
            <circle key={s.key} cx={x(hover)} cy={y(s.values[hover])} r="4" fill={s.color} stroke="var(--surface)" strokeWidth="2" />
          ))}
          {ends.map(({ s, y: ly }) => (
            <g key={s.key}>
              <circle cx={LC.left + plotW + 8} cy={ly} r="3" fill={s.color} />
              <text x={LC.left + plotW + 15} y={ly} className="chart-endlabel" dominantBaseline="middle">{s.short || s.label}</text>
            </g>
          ))}
        </svg>
      )}
      {hover !== null && (
        <div className="chart-tip below" style={{ left: Math.min(Math.max(x(hover), 90), width - 90), top: LC.top }}>
          <div className="chart-tip-label">{tooltipLabels[hover]}</div>
          {series.map((s) => (
            <div key={s.key} className="chart-tip-value">
              <span className="chart-tip-swatch" style={{ background: s.color }} />
              {s.label}: <strong>{num(s.values[hover])}</strong>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

export function Legend({ items }) {
  return (
    <div className="legend">
      {items.map((it) => (
        <span key={it.key} className="legend-item">
          <span className="legend-swatch" style={{ background: it.color }} />
          {it.label}{it.value != null && <strong>{it.value}</strong>}
        </span>
      ))}
    </div>
  );
}

/* Thanh ngang xếp hạng / phễu: mỗi hàng một nhãn, một thanh, số bên phải */
export function HBars({ rows, color = 'var(--chart-1)', max }) {
  const top = max ?? Math.max(1, ...rows.map((r) => r.value));
  return (
    <div className="hbars">
      {rows.map((r) => (
        <div key={r.key} className="hbar-row" title={r.tip}>
          <div className="hbar-label">
            <span className="hbar-name">{r.label}</span>
            {r.sub && <span className="muted small">{r.sub}</span>}
          </div>
          <div className="hbar-track">
            <div className="hbar-fill" style={{ width: `${(r.value / top) * 100}%`, background: color }} />
          </div>
          <div className="hbar-value">
            <strong>{num(r.value)}</strong>
            {r.note && <span className="muted small">{r.note}</span>}
          </div>
        </div>
      ))}
    </div>
  );
}

/* Khoảng giá: đoạn thấp nhất – cao nhất, chấm tròn là trung vị */
export function RangePlot({ rows }) {
  const [hover, setHover] = useState(null);
  const top = Math.max(1, ...rows.map((r) => r.max));
  const step = niceStep(top / 1e6) * 1e6;
  const scaleMax = Math.ceil(top / step) * step;
  const ticks = [];
  for (let t = 0; t <= scaleMax; t += step) ticks.push(t);
  const p = (v) => `${(v / scaleMax) * 100}%`;
  return (
    <div className="range">
      {rows.map((r) => (
        <div key={r.key} className="range-row" onMouseEnter={() => setHover(r.key)} onMouseLeave={() => setHover(null)}>
          <div className="hbar-label">
            <span className="hbar-name">{r.label}</span>
            <span className="muted small">{num(r.count)} phòng</span>
          </div>
          <div className="range-track">
            {ticks.map((t) => <span key={t} className="range-grid" style={{ left: p(t) }} />)}
            <span className="range-line" style={{ left: p(r.min), width: `calc(${p(r.max - r.min)} + 0px)` }} />
            <span className="range-cap" style={{ left: p(r.min) }} />
            <span className="range-cap" style={{ left: p(r.max) }} />
            <span className="range-dot" style={{ left: p(r.median) }} />
            {hover === r.key && (
              <div className="chart-tip" style={{ left: p(r.median), top: -4 }}>
                <div className="chart-tip-label">{r.label} · {num(r.count)} phòng</div>
                <div>Thấp nhất {money(r.min)} · Trung vị <strong>{money(r.median)}</strong> · Cao nhất {money(r.max)}</div>
              </div>
            )}
          </div>
          <div className="hbar-value"><strong>{money(r.median)}</strong></div>
        </div>
      ))}
      <div className="range-row range-axis">
        <div />
        <div className="range-track">
          {ticks.map((t, i) => (
            <span key={t} className="range-tick chart-tick" style={{ left: p(t), transform: i === 0 ? 'none' : i === ticks.length - 1 ? 'translateX(-100%)' : 'translateX(-50%)' }}>
              {money(t)}
            </span>
          ))}
        </div>
        <div />
      </div>
    </div>
  );
}

/* Thanh chia phần: từng phần theo tỷ lệ, cách nhau khe 2px, chú thích bên dưới */
export function SegmentedBar({ parts, tall = false, unit = '' }) {
  const [hover, setHover] = useState(null);
  const total = parts.reduce((a, b) => a + b.value, 0);
  const shown = parts.filter((x) => x.value > 0);
  return (
    <div className="segbar-wrap">
      <div className={`segbar${tall ? ' tall' : ''}`}>
        {shown.map((x) => (
          <div key={x.key} className="segbar-part" style={{ flexGrow: x.value, background: x.color, opacity: hover && hover !== x.key ? 0.55 : 1 }}
            onMouseEnter={() => setHover(x.key)} onMouseLeave={() => setHover(null)} />
        ))}
        {hover && (() => {
          const x = parts.find((q) => q.key === hover);
          return (
            <div className="chart-tip" style={{ left: '50%', top: -6 }}>
              <div className="chart-tip-value">
                <span className="chart-tip-swatch" style={{ background: x.color }} />
                {x.label}: <strong>{num(x.value)}</strong> {unit} ({pct(x.value, total)})
              </div>
            </div>
          );
        })()}
      </div>
      <div className="legend legend-grid">
        {parts.map((x) => (
          <span key={x.key} className={`legend-item${x.value ? '' : ' muted'}`}>
            <span className="legend-swatch" style={{ background: x.color }} />
            <span>{x.label}</span>
            <strong>{num(x.value)}</strong>
            <span className="muted small">{pct(x.value, total)}</span>
          </span>
        ))}
      </div>
    </div>
  );
}

/* Bản đồ nhiệt: hàng = thứ, cột = khung 2 giờ; một màu hồng nhạt -> đậm */
const HEAT = ['#f4f0f1', '#f1d3dd', '#dc9db1', '#c16584', '#a63a5c', '#6e1f3a'];
const DAYS = ['T2', 'T3', 'T4', 'T5', 'T6', 'T7', 'CN'];
const DAY_NAMES = ['Thứ Hai', 'Thứ Ba', 'Thứ Tư', 'Thứ Năm', 'Thứ Sáu', 'Thứ Bảy', 'Chủ nhật'];

export function Heatmap({ grid }) {
  const [hover, setHover] = useState(null);
  const max = Math.max(0, ...grid.flat());
  const level = (v) => (v === 0 || max === 0 ? 0 : Math.min(5, 1 + Math.floor(((v - 1) / Math.max(1, max)) * 5)));
  return (
    <div className="heat">
      <div className="heat-grid">
        <span />
        {Array.from({ length: 12 }, (_, s) => (
          <span key={s} className="heat-col chart-tick">{s % 2 === 0 ? `${s * 2}h` : ''}</span>
        ))}
        {grid.map((row, d) => (
          <div key={d} className="heat-rowwrap">
            <span className="heat-day chart-tick">{DAYS[d]}</span>
            {row.map((v, s) => (
              <span key={s} className="heat-cell" style={{ background: HEAT[level(v)] }}
                onMouseEnter={() => setHover({ d, s, v })} onMouseLeave={() => setHover(null)}>
                {hover && hover.d === d && hover.s === s && (
                  <span className="chart-tip">
                    <span className="chart-tip-label">{DAY_NAMES[d]}, {s * 2}h – {s * 2 + 2}h</span>
                    <br /><strong>{num(v)}</strong> hoạt động
                  </span>
                )}
              </span>
            ))}
          </div>
        ))}
      </div>
      <div className="heat-scale muted small">
        Ít
        {HEAT.map((c) => <span key={c} className="heat-swatch" style={{ background: c }} />)}
        Nhiều {max > 0 && <>· cao nhất {num(max)} / ô</>}
      </div>
    </div>
  );
}

export { DAY_NAMES };
