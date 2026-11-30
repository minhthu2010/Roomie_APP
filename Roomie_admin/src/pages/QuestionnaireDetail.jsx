import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { api, errorText } from '../api';
import { Badge, Empty, Field, formatDate, Modal, Notice, PageHeader, Toggle, useConfirm, useToast } from '../components/ui';
import { CreateDraftModal, STATUS } from './QuestionnaireList';

export default function QuestionnaireDetail() {
  const { versionId } = useParams();
  const navigate = useNavigate();
  const confirm = useConfirm();
  const toast = useToast();
  const [version, setVersion] = useState(null);
  const [versions, setVersions] = useState([]);
  const [criteria, setCriteria] = useState([]);
  const [error, setError] = useState('');
  const [editing, setEditing] = useState(null); // câu hỏi đang sửa, {} = thêm mới
  const [renaming, setRenaming] = useState(false);
  const [drafting, setDrafting] = useState(false);
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => {
    setError('');
    return api(`/admin/questionnaire/versions/${versionId}`)
      .then(({ data }) => setVersion(data))
      .catch((e) => setError(errorText(e)));
  }, [versionId]);

  useEffect(() => {
    setVersion(null);
    load();
    api('/admin/questionnaire/criteria').then(({ data }) => setCriteria(data)).catch(() => {});
    api('/admin/questionnaire/versions').then(({ data }) => setVersions(data)).catch(() => {});
  }, [load]);

  if (error && !version) {
    return (
      <>
        <BackLink />
        <Notice tone="error">{error}</Notice>
      </>
    );
  }
  if (!version) return <Empty>Đang tải…</Empty>;

  const isDraft = version.status === 'draft';
  const questions = version.questions;

  async function run(action, okText) {
    setBusy(true);
    try {
      await action();
      if (okText) toast(okText);
      await load();
    } catch (err) {
      toast(errorText(err), 'error');
    } finally {
      setBusy(false);
    }
  }

  async function move(index, delta) {
    const ids = questions.map((q) => q.questionId);
    const [id] = ids.splice(index, 1);
    ids.splice(index + delta, 0, id);
    await run(() => api(`/admin/questionnaire/versions/${version.versionId}/order`, { method: 'PUT', body: { questionIds: ids } }));
  }

  async function removeQuestion(q) {
    const yes = await confirm({
      title: 'Xóa câu hỏi',
      message: `Xóa câu "${q.questionText}" khỏi bản nháp?`,
      confirmText: 'Xóa',
      danger: true,
    });
    if (yes) await run(() => api(`/admin/questionnaire/questions/${q.questionId}`, { method: 'DELETE' }), 'Đã xóa câu hỏi');
  }

  async function publish() {
    const yes = await confirm({
      title: `Phát hành ${version.versionKey}?`,
      message: (
        <>
          <p>App sẽ chuyển sang dùng bộ câu hỏi này ngay. Phiên bản đang dùng sẽ chuyển sang <strong>Đã lưu trữ</strong>.</p>
          <p><strong>Người dùng và chủ phòng phải làm lại bài test</strong>. Trước khi làm lại, % phù hợp của họ sẽ không hiển thị.</p>
        </>
      ),
      confirmText: 'Phát hành',
    });
    if (yes) await run(() => api(`/admin/questionnaire/versions/${version.versionId}/publish`, { method: 'POST' }), 'Đã phát hành bộ câu hỏi');
  }

  async function removeDraft() {
    const yes = await confirm({
      title: 'Xóa bản nháp',
      message: `Xóa hẳn bản nháp ${version.versionKey} và toàn bộ câu hỏi trong đó? Không hoàn tác được.`,
      confirmText: 'Xóa bản nháp',
      danger: true,
    });
    if (!yes) return;
    try {
      await api(`/admin/questionnaire/versions/${version.versionId}`, { method: 'DELETE' });
      toast('Đã xóa bản nháp');
      navigate('/questionnaire');
    } catch (err) {
      toast(errorText(err), 'error');
    }
  }

  return (
    <>
      <BackLink />
      <PageHeader
        title={<>{version.versionName} <Badge tone={STATUS[version.status].tone}>{STATUS[version.status].label}</Badge></>}
        subtitle={`${version.versionKey} · ${questions.filter((q) => q.isActive).length} câu đang bật${version.publishedAt ? ` · phát hành ${formatDate(version.publishedAt)}` : ''}`}
        actions={isDraft ? (
          <>
            <button className="btn" onClick={() => setRenaming(true)} disabled={busy}>Sửa tên</button>
            <button className="btn btn-danger-outline" onClick={removeDraft} disabled={busy}>Xóa bản nháp</button>
            <button className="btn btn-primary" onClick={publish} disabled={busy}>Phát hành</button>
          </>
        ) : (
          <button className="btn btn-primary" onClick={() => setDrafting(true)}>Tạo bản nháp từ phiên bản này</button>
        )}
      />
      {version.description && <p className="muted">{version.description}</p>}
      {!isDraft && (
        <Notice>
          Phiên bản {version.status === 'published' ? 'đang dùng' : 'đã lưu trữ'} chỉ được xem vì đã có người trả lời theo nó.
          Bấm <strong>Tạo bản nháp từ phiên bản này</strong> để sửa.
        </Notice>
      )}

      {questions.length === 0 && <Empty>Bản nháp chưa có câu hỏi nào.</Empty>}
      <ol className="question-list">
        {questions.map((q, i) => (
          <li key={q.questionId} className={`question-card${q.isActive ? '' : ' is-off'}`}>
            <div className="question-head">
              <span className="question-no">{i + 1}</span>
              <div className="question-main">
                <div className="question-text">{q.questionText}</div>
                {q.roomQuestionText && <div className="muted small">Hỏi chủ phòng: {q.roomQuestionText}</div>}
                <div className="question-meta">
                  <Badge>{q.criterionName || 'Chưa có tiêu chí'}</Badge>
                  <span className="muted small">Trọng số {q.weight}</span>
                  {!q.isRequired && <Badge tone="neutral">Không bắt buộc</Badge>}
                  {!q.isActive && <Badge tone="warn">Đang tắt</Badge>}
                  <code className="small">{q.questionKey}</code>
                </div>
              </div>
              {isDraft && (
                <div className="question-actions">
                  <button className="icon-btn" onClick={() => move(i, -1)} disabled={busy || i === 0} aria-label="Lên trên">↑</button>
                  <button className="icon-btn" onClick={() => move(i, 1)} disabled={busy || i === questions.length - 1} aria-label="Xuống dưới">↓</button>
                  <button className="btn btn-sm" onClick={() => setEditing(q)}>Sửa</button>
                  <button className="btn btn-sm btn-danger-outline" onClick={() => removeQuestion(q)}>Xóa</button>
                </div>
              )}
            </div>
            <table className="options">
              <tbody>
                {q.options.map((o) => (
                  <tr key={o.optionKey}>
                    <td>{o.label}{o.roomLabel && <span className="muted"> · chủ phòng: {o.roomLabel}</span>}</td>
                    <td className="num muted small">điểm {o.score}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </li>
        ))}
      </ol>
      {isDraft && <button className="btn btn-primary" onClick={() => setEditing({})}>+ Thêm câu hỏi</button>}

      {editing && (
        <QuestionModal
          question={editing}
          criteria={criteria}
          versionId={version.versionId}
          onClose={() => setEditing(null)}
          onSaved={() => { setEditing(null); toast('Đã lưu câu hỏi'); load(); }}
        />
      )}
      {renaming && (
        <RenameModal version={version} onClose={() => setRenaming(false)} onSaved={() => { setRenaming(false); load(); }} />
      )}
      {drafting && (
        <CreateDraftModal versions={versions} defaultFrom={version.versionId} onClose={() => setDrafting(false)} />
      )}
    </>
  );
}

function BackLink() {
  return <Link to="/questionnaire" className="back-link">← Tất cả phiên bản</Link>;
}

function slug(text) {
  return text.normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/đ/g, 'd').replace(/Đ/g, 'D')
    .toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '').slice(0, 40);
}

function QuestionModal({ question, criteria, versionId, onClose, onSaved }) {
  const isNew = !question.questionId;
  const [form, setForm] = useState(() => ({
    questionKey: question.questionKey || '',
    criterionId: question.criterionId ? String(question.criterionId) : (criteria[0] ? String(criteria[0].criterionId) : ''),
    questionText: question.questionText || '',
    roomQuestionText: question.roomQuestionText || '',
    description: question.description || '',
    weight: question.weight ?? 1,
    isRequired: question.isRequired ?? true,
    isActive: question.isActive ?? true,
    options: question.options ? question.options.map((o) => ({ ...o, roomLabel: o.roomLabel || '' }))
      : [{ optionKey: '', label: '', roomLabel: '', score: 1 }, { optionKey: '', label: '', roomLabel: '', score: 2 }],
  }));
  const [keyTouched, setKeyTouched] = useState(!isNew);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const set = (k, v) => setForm((f) => ({ ...f, [k]: v }));
  const setOption = (i, k, v) => setForm((f) => ({ ...f, options: f.options.map((o, j) => (j === i ? { ...o, [k]: v } : o)) }));

  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setError('');
    const body = {
      ...form,
      criterionId: Number(form.criterionId),
      weight: Number(form.weight),
      roomQuestionText: form.roomQuestionText || null,
      description: form.description || null,
      options: form.options.map((o, i) => ({
        optionKey: o.optionKey || slug(o.label) || `opt_${i + 1}`,
        label: o.label,
        roomLabel: o.roomLabel || null,
        score: Number(o.score),
      })),
    };
    try {
      if (isNew) await api(`/admin/questionnaire/versions/${versionId}/questions`, { method: 'POST', body });
      else await api(`/admin/questionnaire/questions/${question.questionId}`, { method: 'PUT', body });
      onSaved();
    } catch (err) {
      setError(errorText(err));
      setBusy(false);
    }
  }

  return (
    <Modal
      wide
      title={isNew ? 'Thêm câu hỏi' : 'Sửa câu hỏi'}
      onClose={onClose}
      footer={(
        <>
          <button className="btn" type="button" onClick={onClose}>Hủy</button>
          <button className="btn btn-primary" form="question-form" disabled={busy}>Lưu</button>
        </>
      )}
    >
      <form id="question-form" className="form" onSubmit={submit}>
        <Field label="Câu hỏi cho người tìm phòng">
          <input
            value={form.questionText}
            onChange={(e) => {
              set('questionText', e.target.value);
              if (!keyTouched) set('questionKey', slug(e.target.value));
            }}
            required maxLength={500} autoFocus placeholder="VD: Bạn thường đi ngủ lúc mấy giờ?"
          />
        </Field>
        <Field label="Câu hỏi cho chủ phòng (không bắt buộc)" hint="Dùng khi chủ phòng mô tả lối sống của phòng lúc đăng bài.">
          <input value={form.roomQuestionText} onChange={(e) => set('roomQuestionText', e.target.value)} maxLength={500}
            placeholder="VD: Các thành viên trong phòng thường đi ngủ lúc mấy giờ?" />
        </Field>
        <div className="form-row">
          <Field label="Tiêu chí">
            <select value={form.criterionId} onChange={(e) => set('criterionId', e.target.value)} required>
              {criteria.map((c) => <option key={c.criterionId} value={c.criterionId}>{c.name}</option>)}
            </select>
          </Field>
          <Field label="Trọng số" hint="Càng lớn càng ảnh hưởng nhiều tới % phù hợp (0–10).">
            <input type="number" min="0" max="10" step="0.5" value={form.weight} onChange={(e) => set('weight', e.target.value)} required />
          </Field>
          <Field label="Mã câu hỏi" hint="Chữ thường không dấu, số, dấu _">
            <input value={form.questionKey} onChange={(e) => { setKeyTouched(true); set('questionKey', e.target.value); }}
              required pattern="[a-z0-9_]+" maxLength={50} />
          </Field>
        </div>
        <Field label="Giải thích thêm (không bắt buộc)">
          <input value={form.description} onChange={(e) => set('description', e.target.value)} maxLength={1000} />
        </Field>
        <div className="form-row">
          <Toggle checked={form.isRequired} onChange={(v) => set('isRequired', v)} label="Bắt buộc trả lời" />
          <Toggle checked={form.isActive} onChange={(v) => set('isActive', v)} label="Đang bật" />
        </div>

        <div className="options-editor">
          <div className="options-editor-head">
            <strong>Đáp án</strong>
            <span className="muted small">Đáp án có điểm gần nhau được coi là hợp nhau. Cần ít nhất 2 đáp án.</span>
          </div>
          <div className="option-row option-row-head" aria-hidden="true">
            <span>Đáp án</span><span>Cách hiển thị cho chủ phòng</span><span>Điểm</span><span />
          </div>
          {form.options.map((o, i) => (
            <div className="option-row" key={i}>
              <input value={o.label} onChange={(e) => setOption(i, 'label', e.target.value)} required maxLength={150}
                placeholder={`Đáp án ${i + 1}`} aria-label={`Đáp án ${i + 1}`} />
              <input value={o.roomLabel} onChange={(e) => setOption(i, 'roomLabel', e.target.value)} maxLength={150}
                placeholder="Giống đáp án" aria-label={`Cách hiển thị cho chủ phòng, đáp án ${i + 1}`} />
              <input type="number" value={o.score} onChange={(e) => setOption(i, 'score', e.target.value)} required
                min="-100" max="100" aria-label={`Điểm đáp án ${i + 1}`} />
              <button type="button" className="icon-btn" disabled={form.options.length <= 2}
                onClick={() => set('options', form.options.filter((_, j) => j !== i))} aria-label={`Xóa đáp án ${i + 1}`}>×</button>
            </div>
          ))}
          {form.options.length < 10 && (
            <button type="button" className="btn btn-sm" onClick={() => set('options', [...form.options,
              { optionKey: '', label: '', roomLabel: '', score: form.options.length + 1 }])}>+ Thêm đáp án</button>
          )}
        </div>
        {error && <Notice tone="error">{error}</Notice>}
      </form>
    </Modal>
  );
}

function RenameModal({ version, onClose, onSaved }) {
  const [name, setName] = useState(version.versionName);
  const [description, setDescription] = useState(version.description || '');
  const [error, setError] = useState('');

  async function submit(e) {
    e.preventDefault();
    try {
      await api(`/admin/questionnaire/versions/${version.versionId}`, {
        method: 'PATCH', body: { versionName: name, description: description || null },
      });
      onSaved();
    } catch (err) {
      setError(errorText(err));
    }
  }

  return (
    <Modal
      title="Sửa tên bản nháp"
      onClose={onClose}
      footer={(
        <>
          <button className="btn" type="button" onClick={onClose}>Hủy</button>
          <button className="btn btn-primary" form="rename-form">Lưu</button>
        </>
      )}
    >
      <form id="rename-form" className="form" onSubmit={submit}>
        <Field label="Tên phiên bản">
          <input value={name} onChange={(e) => setName(e.target.value)} required maxLength={100} autoFocus />
        </Field>
        <Field label="Mô tả">
          <textarea rows={2} value={description} onChange={(e) => setDescription(e.target.value)} maxLength={1000} />
        </Field>
        {error && <Notice tone="error">{error}</Notice>}
      </form>
    </Modal>
  );
}
