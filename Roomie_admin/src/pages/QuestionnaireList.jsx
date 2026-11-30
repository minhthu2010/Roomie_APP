import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { api, errorText } from '../api';
import { Badge, Empty, Field, formatDate, Modal, Notice, PageHeader, useToast } from '../components/ui';

export const STATUS = {
  draft: { label: 'Bản nháp', tone: 'warn' },
  published: { label: 'Đang dùng', tone: 'ok' },
  archived: { label: 'Đã lưu trữ', tone: 'neutral' },
};

export default function QuestionnaireList() {
  const [versions, setVersions] = useState(null);
  const [error, setError] = useState('');
  const [creating, setCreating] = useState(false);

  const load = useCallback(() => {
    api('/admin/questionnaire/versions')
      .then(({ data }) => setVersions(data))
      .catch((e) => setError(errorText(e)));
  }, []);
  useEffect(load, [load]);

  return (
    <>
      <PageHeader
        title="Bộ câu hỏi lối sống"
        subtitle="Câu hỏi người dùng trả lời trong bài test, dùng để tính % phù hợp với phòng."
        actions={<button className="btn btn-primary" onClick={() => setCreating(true)}>+ Tạo bản nháp</button>}
      />
      <Notice>
        App luôn dùng phiên bản <strong>Đang dùng</strong>. Phiên bản này đã có người trả lời nên chỉ được xem.
        Muốn thay đổi: tạo bản nháp (sao chép từ phiên bản đang dùng), sửa trong bản nháp rồi bấm <strong>Phát hành</strong>.
      </Notice>
      {error && <Notice tone="error">{error}</Notice>}
      {versions === null && !error && <Empty>Đang tải…</Empty>}
      {versions && versions.length === 0 && <Empty>Chưa có phiên bản nào.</Empty>}
      {versions && versions.length > 0 && (
        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Mã</th>
                <th>Tên phiên bản</th>
                <th>Trạng thái</th>
                <th className="num">Câu hỏi</th>
                <th className="num">Người đã làm xong</th>
                <th>Phát hành lúc</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {versions.map((v) => (
                <tr key={v.versionId}>
                  <td><code>{v.versionKey}</code></td>
                  <td>
                    <Link to={`/questionnaire/${v.versionId}`} className="strong-link">{v.versionName}</Link>
                    {v.description && <div className="muted small">{v.description}</div>}
                  </td>
                  <td><Badge tone={STATUS[v.status].tone}>{STATUS[v.status].label}</Badge></td>
                  <td className="num">{v.questionCount}</td>
                  <td className="num">{v.respondentCount}</td>
                  <td>{formatDate(v.publishedAt)}</td>
                  <td className="actions">
                    <Link className="btn btn-sm" to={`/questionnaire/${v.versionId}`}>{v.status === 'draft' ? 'Sửa' : 'Xem'}</Link>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {creating && versions && (
        <CreateDraftModal versions={versions} onClose={() => setCreating(false)} />
      )}
    </>
  );
}

export function CreateDraftModal({ versions, defaultFrom, onClose }) {
  const navigate = useNavigate();
  const toast = useToast();
  const published = versions.find((v) => v.status === 'published');
  const [from, setFrom] = useState(String(defaultFrom || (published ? published.versionId : '')));
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      const { data } = await api('/admin/questionnaire/versions', {
        method: 'POST',
        body: { versionName: name, description: description || null, fromVersionId: from ? Number(from) : undefined },
      });
      toast(`Đã tạo bản nháp ${data.versionKey}`);
      navigate(`/questionnaire/${data.versionId}`);
    } catch (err) {
      setError(errorText(err));
      setBusy(false);
    }
  }

  return (
    <Modal
      title="Tạo bản nháp bộ câu hỏi"
      onClose={onClose}
      footer={(
        <>
          <button className="btn" type="button" onClick={onClose}>Hủy</button>
          <button className="btn btn-primary" form="create-draft" disabled={busy}>Tạo bản nháp</button>
        </>
      )}
    >
      <form id="create-draft" className="form" onSubmit={submit}>
        <Field label="Tên phiên bản">
          <input value={name} onChange={(e) => setName(e.target.value)} placeholder="VD: Bộ câu hỏi Roomie v3" required maxLength={100} autoFocus />
        </Field>
        <Field label="Mô tả (không bắt buộc)">
          <textarea rows={2} value={description} onChange={(e) => setDescription(e.target.value)} maxLength={1000} placeholder="Thay đổi gì so với phiên bản trước" />
        </Field>
        <Field label="Sao chép câu hỏi từ" hint="Nên sao chép từ phiên bản đang dùng rồi sửa, thay vì làm lại từ đầu.">
          <select value={from} onChange={(e) => setFrom(e.target.value)}>
            {versions.map((v) => (
              <option key={v.versionId} value={v.versionId}>
                {v.versionKey} · {v.versionName} ({STATUS[v.status].label.toLowerCase()})
              </option>
            ))}
            <option value="">Không sao chép (bộ câu hỏi trống)</option>
          </select>
        </Field>
        {error && <Notice tone="error">{error}</Notice>}
      </form>
    </Modal>
  );
}
