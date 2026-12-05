import { useCallback, useEffect, useState } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { api, errorText } from '../api';
import { Badge, Empty, Field, formatDate, Modal, Notice, PageHeader, useToast } from '../components/ui';
import { InfoTable, LISTING, Section } from './PostDetail';
import { formatMoney, ModerationBadges } from './Posts';
import { REPORT_REASONS, ReportBadge, Stars } from './Reports';

// B: xử lý báo cáo (API trong Roomie_backend/src/modules/posts/admin.routes.js)
const HIDE_REASONS = [
  'Thông tin sai sự thật', 'Có dấu hiệu lừa đảo', 'Nội dung không phù hợp', 'Bài đăng trùng lặp',
];
const NOTE_MIN = 5;
const NOTE_MAX = 500;
const INTERNAL_NOTE = 'Ghi chú nội bộ (người báo cáo không thấy)';

// Các cách đóng báo cáo, dùng chung một hộp thoại (hideReview: B5, chỉ với báo cáo đánh giá)
const CLOSE_MODES = {
  reject: {
    title: 'Bác bỏ báo cáo', confirmText: 'Bác bỏ', button: 'btn-primary', status: 'rejected', label: INTERNAL_NOTE,
    message: 'Báo cáo không có cơ sở? Bài đăng giữ nguyên, người báo cáo được báo là báo cáo đã được xem xét.',
    reviewMessage: 'Báo cáo không có cơ sở? Đánh giá giữ nguyên, người báo cáo được báo là báo cáo đã được xem xét.',
    done: 'Đã bác bỏ báo cáo',
  },
  resolve: {
    title: 'Đánh dấu đã xử lý', confirmText: 'Đã xử lý', button: 'btn-primary', status: 'resolved', label: INTERNAL_NOTE,
    message: 'Đóng báo cáo mà không ẩn bài đăng? Người báo cáo được báo là báo cáo đã được xử lý.',
    reviewMessage: 'Đóng báo cáo mà không ẩn đánh giá? Người báo cáo được báo là báo cáo đã được xử lý.',
    done: 'Đã xử lý báo cáo',
  },
  hide: {
    title: 'Ẩn bài đăng', confirmText: 'Ẩn bài đăng', button: 'btn-danger', status: 'resolved', hidePost: true,
    label: 'Lý do ẩn bài',
    hint: 'Chủ bài sẽ thấy lý do này. Không ghi tên hay thông tin của người báo cáo.',
    message: 'Bài sẽ không hiển thị cho người tìm phòng. Mọi báo cáo đang mở của bài này cũng được đóng.',
    done: 'Đã ẩn bài đăng',
  },
  hideReview: {
    title: 'Ẩn đánh giá', confirmText: 'Ẩn đánh giá', button: 'btn-danger', status: 'resolved', hideReview: true,
    label: INTERNAL_NOTE,
    message: 'Đánh giá sẽ không còn hiển thị và không được tính vào điểm trung bình. Người viết không thể sửa, '
      + 'xóa hay viết lại đánh giá trên bài này. Mọi báo cáo đang mở của đánh giá này cũng được đóng.',
    done: 'Đã ẩn đánh giá',
  },
};

export default function ReportDetail() {
  const { reportId } = useParams();
  const navigate = useNavigate();
  const location = useLocation();
  const toast = useToast();
  const [report, setReport] = useState(null);
  const [error, setError] = useState('');
  const [changed, setChanged] = useState(''); // thông báo khi báo cáo vừa được cập nhật (409 REPORT_CHANGED)
  const [photo, setPhoto] = useState(null);
  const [mode, setMode] = useState(null); // khóa của CLOSE_MODES
  const [notes, setNotes] = useState({}); // giữ ở đây, riêng từng hộp thoại: lý do ẩn bài không lẫn với ghi chú nội bộ
  const [busy, setBusy] = useState(false);

  const search = location.state && location.state.search;
  const listUrl = search ? `/reports?${search}` : '/reports';

  const load = useCallback(() => {
    setError('');
    return api(`/admin/reports/${reportId}`)
      .then(({ data }) => { setReport(data); setChanged(''); })
      .catch((e) => setError(errorText(e)));
  }, [reportId]);

  useEffect(() => {
    setReport(null);
    setMode(null);
    setNotes({});
    load();
  }, [load]);

  if (error && !report) {
    return (
      <>
        <BackLink to={listUrl} />
        <Notice tone="error">{error}</Notice>
      </>
    );
  }
  if (!report) return <Empty>Đang tải…</Empty>;

  const { post, owner, reporter, review } = report;
  const isReview = report.targetType === 'review';
  const isOpen = report.status === 'submitted' || report.status === 'under_review';
  const canHide = !isReview && post && !post.isDeleted && ['approved', 'pending'].includes(post.moderationStatus);
  const canHideReview = isReview && review && !review.isHidden;

  const update = (body) => api(`/admin/reports/${reportId}`, {
    method: 'PATCH', body: { ...body, expectedUpdatedAt: report.updatedAt },
  });

  // Lỗi 409 xử lý chung; trả về true nếu đã xử lý
  async function handleConflict(err) {
    if (err.status !== 409) return false;
    setMode(null);
    if (err.code === 'REPORT_CHANGED') {
      setChanged(err.message);
      window.scrollTo(0, 0);
    } else {
      toast(errorText(err), 'error');
      await load();
    }
    return true;
  }

  async function startReview() {
    setBusy(true);
    try {
      const { data } = await update({ status: 'under_review' });
      setReport(data);
      toast('Đã chuyển sang đang xem xét');
    } catch (err) {
      if (!(await handleConflict(err))) toast(errorText(err), 'error');
    }
    setBusy(false);
  }

  function onClosed(data) {
    toast(CLOSE_MODES[mode].done
      + (data.alsoClosedCount > 0
        ? `, đóng kèm ${data.alsoClosedCount} báo cáo khác về ${isReview ? 'đánh giá' : 'bài'} này` : ''));
    navigate(listUrl);
  }

  return (
    <>
      <BackLink to={listUrl} />
      <PageHeader
        title={`${isReview ? 'Báo cáo đánh giá: ' : ''}${REPORT_REASONS[report.reasonCode]}`}
        subtitle={<><ReportBadge status={report.status} /> gửi lúc {formatDate(report.createdAt)}</>}
        actions={isOpen && (
          <>
            {report.status === 'submitted' && (
              <button className="btn" onClick={startReview} disabled={busy}>Đang xem xét</button>
            )}
            <button className="btn" onClick={() => setMode('reject')} disabled={busy}>Bác bỏ</button>
            <button className="btn" onClick={() => setMode('resolve')} disabled={busy}>Đã xử lý</button>
            {canHide && (
              <button className="btn btn-danger" onClick={() => setMode('hide')} disabled={busy}>Ẩn bài đăng</button>
            )}
            {canHideReview && (
              <button className="btn btn-danger" onClick={() => setMode('hideReview')} disabled={busy}>Ẩn đánh giá</button>
            )}
          </>
        )}
      />
      {error && <Notice tone="error">{error}</Notice>}
      {changed && (
        <Notice tone="error">
          {changed}. <button className="btn btn-sm" onClick={load}>Tải lại</button>
        </Notice>
      )}

      <Section title="Nội dung báo cáo">
        <InfoTable rows={[
          ['Mô tả', report.description],
          ['Người báo cáo', `${reporter.displayName || '(chưa đặt tên)'} · ${reporter.email}`],
          ...(isOpen ? [] : [
            ['Ghi chú xử lý', report.resolutionNote],
            ['Người xử lý', report.reviewedBy && report.reviewedBy.displayName],
            ['Xử lý lúc', formatDate(report.reviewedAt)],
          ]),
        ]} />
      </Section>

      <Section title={`Ảnh bằng chứng (${report.attachments.length})`}>
        {report.attachments.length === 0 ? <Empty>Không có ảnh bằng chứng.</Empty> : (
          <div className="photo-grid">
            {report.attachments.map((a) => (
              <button key={a.displayOrder} type="button" onClick={() => setPhoto(a)}
                aria-label={`Xem ảnh bằng chứng ${a.displayOrder}`}>
                <img src={a.fileUrl} alt="" loading="lazy" />
              </button>
            ))}
          </div>
        )}
      </Section>

      {isReview && (
        <Section title="Đánh giá bị báo cáo">
          {!review ? <Empty>Đánh giá không còn tồn tại.</Empty> : (
            <InfoTable rows={[
              ['Số sao', <Stars rating={review.rating} />],
              ['Nhận xét', review.comment || '(không có nhận xét)'],
              ['Người viết', review.reviewer
                && `${review.reviewer.displayName || '(chưa đặt tên)'} · ${review.reviewer.email}`],
              ['Viết lúc', formatDate(review.createdAt)],
              ['Trạng thái', (
                <>
                  {review.isHidden ? <Badge tone="warn">Đã ẩn</Badge> : <Badge tone="ok">Đang hiển thị</Badge>}
                  {review.isDeleted && <>{' '}<Badge>Người viết đã xóa</Badge></>}
                </>
              )],
            ]} />
          )}
        </Section>
      )}

      <Section title={isReview ? 'Bài chứa đánh giá' : 'Bài bị báo cáo'}>
        {!post ? <Empty>Bài đăng không còn tồn tại.</Empty> : (
          <>
            <div className="post-cell list-count">
              {post.coverImageUrl
                ? <img className="post-thumb" src={post.coverImageUrl} alt="" />
                : <span className="post-thumb" />}
              <div>
                <div className="strong">{post.title}</div>
                {post.isDeleted
                  ? <span className="muted small">Chủ bài đã xóa bài này</span>
                  : <Link to={`/posts/${post.postId}`}>Xem chi tiết bài</Link>}
              </div>
            </div>
            <InfoTable rows={[
              ['Giá thuê', `${formatMoney(post.monthlyRent)}/tháng`],
              ['Địa chỉ', post.addressText],
              ['Trạng thái', (
                <>
                  {post.isDeleted ? <Badge>Đã xóa</Badge> : <ModerationBadges post={post} />}
                  {!post.isDeleted && post.moderationStatus === 'approved' && ` ${LISTING[post.listingStatus]}`}
                </>
              )],
              ...(post.moderationStatus === 'rejected' ? [['Lý do từ chối / ẩn', post.rejectionReason]] : []),
              ['Chủ bài', owner && `${owner.displayName || '(chưa đặt tên)'} · ${owner.email}`],
            ]} />
          </>
        )}
      </Section>

      {report.otherReports.length > 0 && (
        <Section title={`Các báo cáo khác về ${isReview ? 'đánh giá' : 'bài'} này (${report.otherReports.length})`}>
          <div className="table-wrap">
            <table className="table table-compact">
              <thead>
                <tr><th>Gửi lúc</th><th>Lý do</th><th>Người báo cáo</th><th>Trạng thái</th><th /></tr>
              </thead>
              <tbody>
                {report.otherReports.map((o) => (
                  <tr key={o.reportId}>
                    <td>{formatDate(o.createdAt)}</td>
                    <td>{REPORT_REASONS[o.reasonCode]}</td>
                    <td>{o.reporter.displayName || '(chưa đặt tên)'}</td>
                    <td><ReportBadge status={o.status} /></td>
                    <td className="actions">
                      <Link className="btn btn-sm" to={`/reports/${o.reportId}`} state={{ search }}>Xem</Link>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Section>
      )}

      {photo && (
        <Modal wide title="Ảnh bằng chứng" onClose={() => setPhoto(null)}>
          <img className="photo-large" src={photo.fileUrl} alt="" />
        </Modal>
      )}
      {mode && (
        <CloseModal
          config={CLOSE_MODES[mode]}
          isReview={isReview}
          note={notes[mode] || ''}
          setNote={(text) => setNotes((n) => ({ ...n, [mode]: text }))}
          update={update}
          onClose={() => setMode(null)}
          onConflict={handleConflict}
          onClosed={onClosed}
        />
      )}
    </>
  );
}

function BackLink({ to }) {
  return <Link to={to} className="back-link">← Danh sách báo cáo</Link>;
}

// Bác bỏ / Đã xử lý: ghi chú nội bộ tùy chọn. Ẩn bài đăng: lý do bắt buộc, chủ bài thấy trong app và thông báo.
function CloseModal({ config, isReview, note, setNote, update, onClose, onConflict, onClosed }) {
  const [fieldError, setFieldError] = useState('');
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);
  const length = note.trim().length;

  const change = (text) => { setNote(text); setFieldError(''); };

  async function submit(e) {
    e.preventDefault();
    setError('');
    if (config.hidePost && length < NOTE_MIN) {
      setFieldError(`Lý do ẩn bài cần ít nhất ${NOTE_MIN} ký tự`);
      return;
    }
    setSaving(true);
    try {
      const { data } = await update({
        status: config.status,
        hidePost: Boolean(config.hidePost),
        hideReview: Boolean(config.hideReview),
        ...(length ? { resolutionNote: note.trim() } : {}),
      });
      onClosed(data);
    } catch (err) {
      if (await onConflict(err)) return; // hộp thoại đã đóng
      setError(errorText(err));
      setSaving(false);
    }
  }

  return (
    <Modal
      title={config.title}
      onClose={onClose}
      footer={(
        <>
          <button className="btn" type="button" onClick={onClose}>Hủy</button>
          <button className={`btn ${config.button}`} form="close-report-form" disabled={saving}>{config.confirmText}</button>
        </>
      )}
    >
      <form id="close-report-form" className="form" onSubmit={submit}>
        <p className="confirm-text">{(isReview && config.reviewMessage) || config.message}</p>
        {config.hidePost && (
          <div className="page-actions">
            {HIDE_REASONS.map((r) => (
              <button key={r} type="button" className="btn btn-sm" onClick={() => change(r)}>{r}</button>
            ))}
          </div>
        )}
        <Field label={config.label} error={fieldError}
          hint={[config.hint, `${length}/${NOTE_MAX} ký tự`].filter(Boolean).join(' · ')}>
          <textarea rows={4} maxLength={NOTE_MAX} value={note} onChange={(e) => change(e.target.value)} autoFocus
            placeholder={config.hidePost ? 'VD: Giá thuê và ảnh không đúng thực tế' : 'Không bắt buộc'} />
        </Field>
        {error && <Notice tone="error">{error}</Notice>}
      </form>
    </Modal>
  );
}
