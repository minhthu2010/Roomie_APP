import { useCallback, useEffect, useState } from 'react';
import { api, errorText } from '../api';
import { Badge, Empty, Field, formatDate, Modal, Notice, PageHeader, Toggle, useConfirm, useToast } from '../components/ui';

export default function Faqs() {
  const toast = useToast();
  const confirm = useConfirm();
  const [items, setItems] = useState(null);
  const [error, setError] = useState('');
  const [editing, setEditing] = useState(null);

  const load = useCallback(() => {
    api('/admin/faqs').then(({ data }) => setItems(data)).catch((e) => setError(errorText(e)));
  }, []);
  useEffect(load, [load]);

  async function save(f, patch) {
    try {
      await api(`/admin/faqs/${f.faqId}`, {
        method: 'PUT',
        body: { question: f.question, answer: f.answer, displayOrder: f.displayOrder, isPublished: f.isPublished, ...patch },
      });
      load();
    } catch (err) {
      toast(errorText(err), 'error');
    }
  }

  async function remove(f) {
    const yes = await confirm({ title: 'Xóa câu hỏi', message: `Xóa "${f.question}"?`, confirmText: 'Xóa', danger: true });
    if (!yes) return;
    try {
      await api(`/admin/faqs/${f.faqId}`, { method: 'DELETE' });
      toast('Đã xóa');
      load();
    } catch (err) {
      toast(errorText(err), 'error');
    }
  }

  return (
    <>
      <PageHeader
        title="Câu hỏi thường gặp"
        subtitle="Hiện ở màn Trợ giúp trong app. Chỉ câu đang đăng mới hiện."
        actions={<button className="btn btn-primary" onClick={() => setEditing({})}>+ Thêm câu hỏi</button>}
      />
      {error && <Notice tone="error">{error}</Notice>}
      {!items && !error && <Empty>Đang tải…</Empty>}
      {items && items.length === 0 && <Empty>Chưa có câu hỏi nào. Bấm “Thêm câu hỏi” để tạo câu đầu tiên.</Empty>}
      <div className="faq-list">
        {items && items.map((f) => (
          <article key={f.faqId} className={`faq-card${f.isPublished ? '' : ' is-off'}`}>
            <div className="faq-head">
              <span className="question-no">{f.displayOrder}</span>
              <h3>{f.question}</h3>
              {!f.isPublished && <Badge tone="warn">Bản nháp</Badge>}
            </div>
            <p className="faq-answer">{f.answer}</p>
            <div className="faq-foot">
              <span className="muted small">Cập nhật {formatDate(f.updatedAt)}</span>
              <div className="actions">
                <Toggle checked={f.isPublished} onChange={(v) => save(f, { isPublished: v })} label={f.isPublished ? 'Đang đăng' : 'Chưa đăng'} />
                <button className="btn btn-sm" onClick={() => setEditing(f)}>Sửa</button>
                <button className="btn btn-sm btn-danger-outline" onClick={() => remove(f)}>Xóa</button>
              </div>
            </div>
          </article>
        ))}
      </div>
      {editing && (
        <FaqModal
          faq={editing}
          nextOrder={items && items.length ? Math.max(...items.map((f) => f.displayOrder)) + 1 : 1}
          onClose={() => setEditing(null)}
          onSaved={() => { setEditing(null); toast('Đã lưu câu hỏi'); load(); }}
        />
      )}
    </>
  );
}

function FaqModal({ faq, nextOrder, onClose, onSaved }) {
  const isNew = !faq.faqId;
  const [form, setForm] = useState({
    question: faq.question || '',
    answer: faq.answer || '',
    displayOrder: faq.displayOrder ?? nextOrder,
    isPublished: faq.isPublished ?? true,
  });
  const [error, setError] = useState('');
  const set = (k, v) => setForm((f) => ({ ...f, [k]: v }));

  async function submit(e) {
    e.preventDefault();
    setError('');
    const body = { ...form, displayOrder: Number(form.displayOrder) };
    try {
      if (isNew) await api('/admin/faqs', { method: 'POST', body });
      else await api(`/admin/faqs/${faq.faqId}`, { method: 'PUT', body });
      onSaved();
    } catch (err) {
      setError(errorText(err));
    }
  }

  return (
    <Modal
      wide
      title={isNew ? 'Thêm câu hỏi thường gặp' : 'Sửa câu hỏi thường gặp'}
      onClose={onClose}
      footer={(
        <>
          <button className="btn" type="button" onClick={onClose}>Hủy</button>
          <button className="btn btn-primary" form="faq-form">Lưu</button>
        </>
      )}
    >
      <form id="faq-form" className="form" onSubmit={submit}>
        <Field label="Câu hỏi">
          <input value={form.question} onChange={(e) => set('question', e.target.value)} required maxLength={500} autoFocus
            placeholder="VD: Làm sao để liên hệ chủ phòng?" />
        </Field>
        <Field label="Câu trả lời">
          <textarea rows={6} value={form.answer} onChange={(e) => set('answer', e.target.value)} required maxLength={5000} />
        </Field>
        <div className="form-row form-row-center">
          <Field label="Thứ tự">
            <input type="number" min="1" max="1000" value={form.displayOrder} onChange={(e) => set('displayOrder', e.target.value)} required />
          </Field>
          <Toggle checked={form.isPublished} onChange={(v) => set('isPublished', v)} label="Đăng trong app" />
        </div>
        {error && <Notice tone="error">{error}</Notice>}
      </form>
    </Modal>
  );
}
