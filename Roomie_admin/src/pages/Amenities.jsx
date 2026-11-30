import { useCallback, useEffect, useState } from 'react';
import { api, errorText } from '../api';
import { Empty, Field, Modal, Notice, PageHeader, Toggle, useConfirm, useToast } from '../components/ui';

export default function Amenities() {
  const toast = useToast();
  const confirm = useConfirm();
  const [items, setItems] = useState(null);
  const [error, setError] = useState('');
  const [editing, setEditing] = useState(null);

  const load = useCallback(() => {
    api('/admin/amenities').then(({ data }) => setItems(data)).catch((e) => setError(errorText(e)));
  }, []);
  useEffect(load, [load]);

  async function save(a, patch) {
    try {
      await api(`/admin/amenities/${a.amenityId}`, {
        method: 'PUT',
        body: { name: a.name, iconKey: a.iconKey, displayOrder: a.displayOrder, isActive: a.isActive, ...patch },
      });
      load();
    } catch (err) {
      toast(errorText(err), 'error');
    }
  }

  async function remove(a) {
    const yes = await confirm({
      title: 'Xóa tiện ích', message: `Xóa hẳn tiện ích "${a.name}"?`, confirmText: 'Xóa', danger: true,
    });
    if (!yes) return;
    try {
      await api(`/admin/amenities/${a.amenityId}`, { method: 'DELETE' });
      toast('Đã xóa tiện ích');
      load();
    } catch (err) {
      toast(errorText(err), 'error');
    }
  }

  return (
    <>
      <PageHeader
        title="Tiện ích phòng"
        subtitle="Danh sách tiện ích chủ phòng chọn khi đăng bài và người tìm phòng dùng để lọc."
        actions={<button className="btn btn-primary" onClick={() => setEditing({})}>+ Thêm tiện ích</button>}
      />
      <Notice>
        <strong>Mã</strong> được app dùng để lọc và chọn icon nên không đổi được sau khi tạo.
        Tiện ích đã có phòng dùng thì chỉ ẩn được, không xóa được.
      </Notice>
      {error && <Notice tone="error">{error}</Notice>}
      {!items && !error && <Empty>Đang tải…</Empty>}
      {items && items.length === 0 && <Empty>Chưa có tiện ích nào.</Empty>}
      {items && items.length > 0 && (
        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th className="num">Thứ tự</th>
                <th>Tên</th>
                <th>Mã</th>
                <th>Icon</th>
                <th className="num">Phòng đang dùng</th>
                <th>Hiện trong app</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {items.map((a) => (
                <tr key={a.amenityId} className={a.isActive ? '' : 'is-off'}>
                  <td className="num">{a.displayOrder}</td>
                  <td className="strong">{a.name}</td>
                  <td><code>{a.code}</code></td>
                  <td>{a.iconKey ? <code>{a.iconKey}</code> : <span className="muted">—</span>}</td>
                  <td className="num">{a.roomCount}</td>
                  <td><Toggle checked={a.isActive} onChange={(v) => save(a, { isActive: v })} label={a.isActive ? 'Hiện' : 'Ẩn'} /></td>
                  <td className="actions">
                    <button className="btn btn-sm" onClick={() => setEditing(a)}>Sửa</button>
                    <button className="btn btn-sm btn-danger-outline" onClick={() => remove(a)} disabled={a.roomCount > 0}
                      title={a.roomCount > 0 ? 'Đang có phòng dùng, hãy ẩn thay vì xóa' : undefined}>Xóa</button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {editing && (
        <AmenityModal
          amenity={editing}
          nextOrder={items ? Math.max(0, ...items.map((a) => a.displayOrder)) + 1 : 1}
          onClose={() => setEditing(null)}
          onSaved={() => { setEditing(null); toast('Đã lưu tiện ích'); load(); }}
        />
      )}
    </>
  );
}

function AmenityModal({ amenity, nextOrder, onClose, onSaved }) {
  const isNew = !amenity.amenityId;
  const [form, setForm] = useState({
    code: amenity.code || '',
    name: amenity.name || '',
    iconKey: amenity.iconKey || '',
    displayOrder: amenity.displayOrder ?? nextOrder,
    isActive: amenity.isActive ?? true,
  });
  const [error, setError] = useState('');
  const set = (k, v) => setForm((f) => ({ ...f, [k]: v }));

  async function submit(e) {
    e.preventDefault();
    setError('');
    const body = { name: form.name, iconKey: form.iconKey || null, displayOrder: Number(form.displayOrder), isActive: form.isActive };
    try {
      if (isNew) await api('/admin/amenities', { method: 'POST', body: { ...body, code: form.code } });
      else await api(`/admin/amenities/${amenity.amenityId}`, { method: 'PUT', body });
      onSaved();
    } catch (err) {
      setError(errorText(err));
    }
  }

  return (
    <Modal
      title={isNew ? 'Thêm tiện ích' : 'Sửa tiện ích'}
      onClose={onClose}
      footer={(
        <>
          <button className="btn" type="button" onClick={onClose}>Hủy</button>
          <button className="btn btn-primary" form="amenity-form">Lưu</button>
        </>
      )}
    >
      <form id="amenity-form" className="form" onSubmit={submit}>
        <Field label="Tên hiển thị">
          <input value={form.name} onChange={(e) => set('name', e.target.value)} required maxLength={100} autoFocus placeholder="VD: Máy nước nóng" />
        </Field>
        <Field label="Mã" hint={isNew ? 'Chữ thường không dấu, số, dấu _. Không đổi được sau khi tạo.' : 'Không đổi được sau khi tạo.'}>
          <input value={form.code} onChange={(e) => set('code', e.target.value)} required={isNew} disabled={!isNew}
            pattern="[a-z0-9_]+" maxLength={50} placeholder="water_heater" />
        </Field>
        <div className="form-row">
          <Field label="Icon (không bắt buộc)" hint="Tên icon trong app, VD: ic_ac">
            <input value={form.iconKey} onChange={(e) => set('iconKey', e.target.value)} maxLength={50} />
          </Field>
          <Field label="Thứ tự">
            <input type="number" min="1" max="1000" value={form.displayOrder} onChange={(e) => set('displayOrder', e.target.value)} required />
          </Field>
        </div>
        <Toggle checked={form.isActive} onChange={(v) => set('isActive', v)} label="Hiện trong app" />
        {error && <Notice tone="error">{error}</Notice>}
      </form>
    </Modal>
  );
}
