import { useEffect, useRef, useState } from 'react';

// Biểu đồ cột một dãy số theo thời gian (SVG thuần).
// Cột mảnh (<= 24px), đầu cột bo 4px, chân cột vuông trên đường gốc; lưới mảnh; rê chuột hiện số.
const HEIGHT = 180;
const PAD = { top: 12, right: 8, bottom: 26, left: 34 };

function niceStep(max) {
  if (max <= 4) return 1;
  const raw = max / 4;
  const mag = 10 ** Math.floor(Math.log10(raw));
  const n = raw / mag;
  return (n <= 1 ? 1 : n <= 2 ? 2 : n <= 5 ? 5 : 10) * mag;
}

export default function ColumnChart({ values, labels, tooltipLabels, unitLabel, color = 'var(--chart-1)', allLabels = false }) {
  const wrap = useRef(null);
  const [width, setWidth] = useState(0);
  const [hover, setHover] = useState(null);

  useEffect(() => {
    const el = wrap.current;
    const ro = new ResizeObserver(([entry]) => setWidth(Math.floor(entry.contentRect.width)));
    ro.observe(el);
    return () => ro.disconnect();
  }, []);

  const max = Math.max(0, ...values);
  const step = niceStep(max);
  const top = Math.max(step, Math.ceil(max / step) * step);
  const ticks = [];
  for (let t = 0; t <= top; t += step) ticks.push(t);

  const plotW = Math.max(0, width - PAD.left - PAD.right);
  const plotH = HEIGHT - PAD.top - PAD.bottom;
  const band = values.length ? plotW / values.length : 0;
  const barW = Math.max(2, Math.min(24, band - 2, band * 0.7));
  const y = (v) => PAD.top + plotH - (v / top) * plotH;

  // Nhãn trục ngang thưa: đầu, giữa, cuối (hoặc mọi cột khi ít cột, như biểu đồ khoảng giá)
  const labelIdx = new Set(allLabels ? values.keys() : [0, Math.floor((values.length - 1) / 2), values.length - 1]);

  function columnPath(i, v) {
    const x = PAD.left + i * band + (band - barW) / 2;
    const yTop = y(v);
    const base = PAD.top + plotH;
    const h = base - yTop;
    const r = Math.min(4, barW / 2, h);
    return `M${x},${base} V${yTop + r} Q${x},${yTop} ${x + r},${yTop} H${x + barW - r} Q${x + barW},${yTop} ${x + barW},${yTop + r} V${base} Z`;
  }

  return (
    <div className="chart" ref={wrap}>
      {width > 0 && (
        <svg width={width} height={HEIGHT} role="img" aria-label={`Biểu đồ ${unitLabel}`}>
          {ticks.map((t) => (
            <g key={t}>
              <line x1={PAD.left} x2={width - PAD.right} y1={y(t)} y2={y(t)} className={t === 0 ? 'chart-baseline' : 'chart-grid'} />
              <text x={PAD.left - 8} y={y(t)} className="chart-tick" textAnchor="end" dominantBaseline="middle">{t}</text>
            </g>
          ))}
          {values.map((v, i) => (
            <g key={i}>
              {v > 0 && <path d={columnPath(i, v)} fill={color} opacity={hover === null || hover === i ? 1 : 0.55} />}
              {labelIdx.has(i) && (
                <text x={PAD.left + i * band + band / 2} y={HEIGHT - 8} className="chart-tick"
                  textAnchor={allLabels ? 'middle' : i === 0 ? 'start' : i === values.length - 1 ? 'end' : 'middle'}
                  dx={allLabels ? 0 : i === 0 ? -(band / 2 - barW / 2) : i === values.length - 1 ? band / 2 - barW / 2 : 0}>
                  {labels[i]}
                </text>
              )}
              {/* Vùng rê chuột phủ cả cột dọc, rộng hơn cột cho dễ trỏ */}
              <rect x={PAD.left + i * band} y={PAD.top} width={band} height={plotH} fill="transparent"
                onMouseEnter={() => setHover(i)} onMouseLeave={() => setHover(null)} />
            </g>
          ))}
        </svg>
      )}
      {hover !== null && (
        <div className="chart-tip" style={{
          left: Math.min(Math.max(PAD.left + hover * band + band / 2, 70), width - 70),
          top: Math.max(0, y(values[hover]) - 8),
        }}>
          <div className="chart-tip-label">{tooltipLabels[hover]}</div>
          <div className="chart-tip-value">
            <span className="chart-tip-swatch" style={{ background: color }} />
            <strong>{values[hover]}</strong> {unitLabel}
          </div>
        </div>
      )}
    </div>
  );
}
