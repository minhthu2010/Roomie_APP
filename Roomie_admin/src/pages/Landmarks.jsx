import { useCallback, useEffect, useState } from 'react';
import { api, errorText } from '../api';
import { Badge, Empty, Field, Modal, Notice, PageHeader, Toggle, useToast } from '../components/ui';

export const LANDMARK_TYPES = {
  university: 'Trường ĐH / CĐ',
  workplace: 'Nơi làm việc',
  supermarket: 'Siêu thị / chợ',
  bus_stop: 'Trạm xe buýt',
  hospital: 'Bệnh viện',
  other: 'Khác',
};
const PAGE_SIZE = 30;

export default function Landmarks() {
  const toast = useToast();
  const [provinces, setProvinces] = useState([]);
  const [filters, setFilters] = useState({ q: '', type: 'university', provinceCode: '', active: '' });
  const [query, setQuery] = useState(filters);
  const [page, setPage] = useState(1);
  const [result, setResult] = useState(null);
  const [error, setError] = useState('');
  const [editing, setEditing] = useState(null);

  useEffect(() => {
    api('/admin-units/provinces').then(({ data }) => setProvinces(data)).catch(() => {});
  }, []);

  // Gõ ô tìm kiếm: chờ 350ms sau phím cuối mới tải
  useEffect(() => {
    const t = setTimeout(() => { setQuery(filters); setPage(1); }, filters.q !== query.q ? 350 : 0);
    return () => clearTimeout(t);
  }, [filters]); // eslint-disable-line react-hooks/exhaustive-deps

  const load = useCallback(() => {
    setError('');
    api('/admin/landmarks', { query: { ...query, page, limit: PAGE_SIZE } })
      .then(setResult)
      .catch((e) => setError(errorText(e)));
  }, [query, page]);
  useEffect(load, [load]);

  async function toggleActive(l, isActive) {
    try {
      await api(`/admin/landmarks/${l.landmarkId}/active`, { method: 'PATCH', body: { isActive } });
      setResult((r) => ({ ...r, data: r.data.map((x) => (x.landmarkId === l.landmarkId ? { ...x, isActive } : x)) }));
      toast(isActive ? `Đã hiện "${l.name}"` : `Đã ẩn "${l.name}"`);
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
        title="Trường học & địa điểm"
        subtitle="Trường để người dùng tìm phòng gần trường; siêu thị, trạm xe buýt, bệnh viện hiện ở phần xung quanh phòng."
        actions={<button className="btn btn-primary" onClick={() => setEditing({})}>+ Thêm địa điểm</button>}
      />
      <Notice>
        Phần lớn dữ liệu lấy từ OpenStreetMap. Địa điểm sai hoặc trùng thì <strong>ẩn</strong> đi
        (không xóa, vì hồ sơ người dùng và bài đăng có thể đang gắn với nó).
      </Notice>
      <div className="filters">
        <input type="search" placeholder="Tìm theo tên hoặc tên viết tắt…" value={filters.q}
          onChange={(e) => set('q', e.target.value)} aria-label="Tìm theo tên" />
        <select value={filters.type} onChange={(e) => set('type', e.target.value)} aria-label="Loại địa điểm">
          <option value="">Tất cả loại</option>
          {Object.entries(LANDMARK_TYPES).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
        </select>
        <select value={filters.provinceCode} onChange={(e) => set('provinceCode', e.target.value)} aria-label="Tỉnh/thành">
          <option value="">Cả nước</option>
          {provinces.map((p) => <option key={p.code} value={p.code}>{p.name}</option>)}
        </select>
        <select value={filters.active} onChange={(e) => set('active', e.target.value)} aria-label="Trạng thái">
          <option value="">Đang hiện và đã ẩn</option>
          <option value="true">Đang hiện</option>
          <option value="false">Đã ẩn</option>
        </select>
      </div>
      {error && <Notice tone="error">{error}</Notice>}
      {!result && !error && <Empty>Đang tải…</Empty>}
      {result && result.data.length === 0 && <Empty>Không có địa điểm nào khớp bộ lọc.</Empty>}
      {result && result.data.length > 0 && (
        <>
          <div className="muted small list-count">{total.toLocaleString('vi-VN')} địa điểm</div>
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>Tên</th>
                  <th>Loại</th>
                  <th>Khu vực</th>
                  <th className="num">Phòng gắn</th>
                  <th>Hiện trong app</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {result.data.map((l) => (
                  <tr key={l.landmarkId} className={l.isActive ? '' : 'is-off'}>
                    <td>
                      <div className="strong">{l.name}</div>
                      <div className="muted small">
                        {l.shortName && <>{l.shortName} · </>}
                        <a href={`https://www.openstreetmap.org/?mlat=${l.latitude}&mlon=${l.longitude}#map=17/${l.latitude}/${l.longitude}`}
                          target="_blank" rel="noreferrer">Xem bản đồ</a>
                        {l.source === 'manual' && <> · <Badge tone="info">Thêm tay</Badge></>}
                      </div>
                    </td>
                    <td>{LANDMARK_TYPES[l.landmarkType]}</td>
                    <td>
                      {l.wardName && <div>{l.wardName}</div>}
                      <div className="muted small">{l.provinceName}</div>
                    </td>
                    <td className="num">{l.roomCount}</td>
                    <td><Toggle checked={l.isActive} onChange={(v) => toggleActive(l, v)} label={l.isActive ? 'Hiện' : 'Ẩn'} /></td>
                    <td className="actions"><button className="btn btn-sm" onClick={() => setEditing(l)}>Sửa</button></td>
                  </tr>
                ))}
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
      {editing && (
        <LandmarkModal
          landmark={editing}
          provinces={provinces}
          onClose={() => setEditing(null)}
          onSaved={() => { setEditing(null); toast('Đã lưu địa điểm'); load(); }}
        />
      )}
    </>
  );
}

function LandmarkModal({ landmark, provinces, onClose, onSaved }) {
  const isNew = !landmark.landmarkId;
  const [form, setForm] = useState(() => ({
    landmarkType: landmark.landmarkType || 'university',
    name: landmark.name || '',
    shortName: landmark.shortName || '',
    subtitle: landmark.subtitle || '',
    addressText: landmark.addressText || '',
    provinceCode: landmark.provinceCode || '79',
    wardCode: landmark.wardCode || '',
    latitude: landmark.latitude ?? '',
    longitude: landmark.longitude ?? '',
    isActive: landmark.isActive ?? true,
  }));
  const [wards, setWards] = useState([]);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const set = (k, v) => setForm((f) => ({ ...f, [k]: v }));

  useEffect(() => {
    if (!form.provinceCode) return;
    api('/admin-units/wards', { query: { provinceCode: form.provinceCode, limit: 400 } })
      .then(({ data }) => setWards([...data].sort((a, b) => a.name.localeCompare(b.name, 'vi'))))
      .catch(() => setWards([]));
  }, [form.provinceCode]);

  // Dán "10.77, 106.70" (chép từ Google Maps) vào ô vĩ độ thì tự tách ra
  function onLatChange(v) {
    const m = v.match(/^\s*(-?\d+(?:\.\d+)?)\s*[,;\s]\s*(-?\d+(?:\.\d+)?)\s*$/);
    if (m) setForm((f) => ({ ...f, latitude: m[1], longitude: m[2] }));
    else set('latitude', v);
  }

  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setError('');
    const body = { ...form, latitude: Number(form.latitude), longitude: Number(form.longitude), wardCode: form.wardCode || null };
    try {
      if (isNew) await api('/admin/landmarks', { method: 'POST', body });
      else await api(`/admin/landmarks/${landmark.landmarkId}`, { method: 'PUT', body });
      onSaved();
    } catch (err) {
      setError(errorText(err));
      setBusy(false);
    }
  }

  const hasCoords = form.latitude !== '' && form.longitude !== '';
  return (
    <Modal
      wide
      title={isNew ? 'Thêm địa điểm' : 'Sửa địa điểm'}
      onClose={onClose}
      footer={(
        <>
          <button className="btn" type="button" onClick={onClose}>Hủy</button>
          <button className="btn btn-primary" form="landmark-form" disabled={busy}>Lưu</button>
        </>
      )}
    >
      <form id="landmark-form" className="form" onSubmit={submit}>
        <div className="form-row">
          <Field label="Loại">
            <select value={form.landmarkType} onChange={(e) => set('landmarkType', e.target.value)}>
              {Object.entries(LANDMARK_TYPES).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
            </select>
          </Field>
          <Field label="Tên viết tắt (không bắt buộc)">
            <input value={form.shortName} onChange={(e) => set('shortName', e.target.value)} maxLength={50} placeholder="VD: UEH, HCMUT" />
          </Field>
        </div>
        <Field label="Tên đầy đủ">
          <input value={form.name} onChange={(e) => set('name', e.target.value)} required maxLength={200} autoFocus
            placeholder="VD: Trường Đại học Kinh tế TP.HCM - Cơ sở A" />
        </Field>
        <Field label="Dòng phụ (không bắt buộc)" hint="VD: tuyến xe buýt đi qua, giờ mở cửa">
          <input value={form.subtitle} onChange={(e) => set('subtitle', e.target.value)} maxLength={150} />
        </Field>
        <Field label="Địa chỉ (không bắt buộc)">
          <input value={form.addressText} onChange={(e) => set('addressText', e.target.value)} maxLength={300} />
        </Field>
        <div className="form-row">
          <Field label="Tỉnh / thành">
            <select value={form.provinceCode} onChange={(e) => { set('provinceCode', e.target.value); set('wardCode', ''); }} required>
              {provinces.map((p) => <option key={p.code} value={p.code}>{p.name}</option>)}
            </select>
          </Field>
          <Field label="Phường / xã (không bắt buộc)">
            <select value={form.wardCode} onChange={(e) => set('wardCode', e.target.value)}>
              <option value="">Không chọn</option>
              {wards.map((w) => <option key={w.code} value={w.code}>{w.name}</option>)}
            </select>
          </Field>
        </div>
        <div className="form-row">
          <Field label="Vĩ độ" hint="Có thể dán cả cặp “10.77, 106.70” chép từ Google Maps">
            <input value={form.latitude} onChange={(e) => onLatChange(e.target.value)} required inputMode="decimal" placeholder="10.7626" />
          </Field>
          <Field label="Kinh độ">
            <input value={form.longitude} onChange={(e) => set('longitude', e.target.value)} required inputMode="decimal" placeholder="106.6820" />
          </Field>
        </div>
        <div className="form-row form-row-center">
          <Toggle checked={form.isActive} onChange={(v) => set('isActive', v)} label="Hiện trong app" />
          {hasCoords && (
            <a href={`https://www.openstreetmap.org/?mlat=${form.latitude}&mlon=${form.longitude}#map=17/${form.latitude}/${form.longitude}`}
              target="_blank" rel="noreferrer">Kiểm tra vị trí trên bản đồ ↗</a>
          )}
        </div>
        {error && <Notice tone="error">{error}</Notice>}
      </form>
    </Modal>
  );
}
