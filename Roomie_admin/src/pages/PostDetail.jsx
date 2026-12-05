import { useCallback, useEffect, useState } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { api, errorText } from '../api';
import { Empty, Field, formatDate, Modal, Notice, PageHeader, useConfirm, useToast } from '../components/ui';
import { formatMoney, ModerationBadges, POST_KINDS, PostKindBadge, ROOM_TYPES } from './Posts';

// B: duyệt bài đăng (API trong Roomie_backend/src/modules/posts/admin.routes.js)
export const LISTING = { searching: 'Đang tìm người', filled: 'Đã đủ người', hidden: 'Đã ẩn', expired: 'Hết hạn' };
const GENDERS = { any: 'Không quan trọng', female: 'Nữ', male: 'Nam' };
// Thứ tự trùng với backend (src/modules/posts/occupations.js)
const OCCUPATIONS = {
  student: 'Sinh viên', worker: 'Người đi làm', freelancer: 'Làm tự do / làm việc tại nhà',
  couple: 'Cặp đôi', family: 'Gia đình nhỏ', elderly: 'Người cao tuổi',
};
// Mảng rỗng = không yêu cầu; backend cũ chưa có mảng thì dựa vào preferredOccupation
const occupationText = (post) => {
  const codes = post.preferredOccupations
    ?? (post.preferredOccupation && post.preferredOccupation !== 'any' ? [post.preferredOccupation] : []);
  return codes.length ? codes.map((c) => OCCUPATIONS[c] || c).join(', ') : 'Không yêu cầu';
};
const ACTIONS = {
  submitted: 'Gửi duyệt', material_edit_submitted: 'Sửa bài, chờ duyệt lại', approved: 'Duyệt bài',
  rejected: 'Từ chối', hidden_by_admin: 'Ẩn bài', restored_by_admin: 'Khôi phục bài',
};
const REASONS = [
  'Ảnh không đúng thực tế', 'Thông tin giá chưa rõ ràng', 'Địa chỉ không chính xác', 'Nội dung không phù hợp',
];
const REASON_MIN = 5;
const REASON_MAX = 500;

const formatDay = (v) => new Date(v).toLocaleDateString('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric' });
const allowed =(v) => (v === null ? 'Không nêu' : v ? 'Cho phép' : 'Không cho phép');

// B6: 65 => "1:05"
function formatDuration(seconds) {
  const s = Math.max(0, seconds || 0);
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
}

export default function PostDetail() {
  const { postId } = useParams();
  const navigate = useNavigate();
  const location = useLocation();
  const confirm = useConfirm();
  const toast = useToast();
  const [post, setPost] = useState(null);
  const [error, setError] = useState('');
  const [changed, setChanged] = useState(''); // thông báo khi chủ bài vừa sửa bài (409 POST_CHANGED)
  const [photo, setPhoto] = useState(null);
  const [rejecting, setRejecting] = useState(false);
  const [reason, setReason] = useState(''); // giữ ở đây để tải lại bài không mất lý do đang gõ
  const [busy, setBusy] = useState(false);

  const search = location.state && location.state.search;
  const listUrl = search ? `/posts?${search}` : '/posts';

  const load = useCallback(() => {
    setError('');
    return api(`/admin/room-posts/${postId}`)
      .then(({ data }) => { setPost(data); setChanged(''); })
      .catch((e) => setError(errorText(e)));
  }, [postId]);

  useEffect(() => {
    setPost(null);
    load();
  }, [load]);

  if (error && !post) {
    return (
      <>
        <BackLink to={listUrl} />
        <Notice tone="error">{error}</Notice>
      </>
    );
  }
  if (!post) return <Empty>Đang tải…</Empty>;

  // Lỗi 409 xử lý chung cho duyệt và từ chối; trả về true nếu đã xử lý
  async function handleConflict(err) {
    if (err.status !== 409) return false;
    setRejecting(false);
    if (err.code === 'POST_CHANGED') {
      setChanged(err.message);
      window.scrollTo(0, 0);
    } else {
      toast(errorText(err), 'error');
      await load();
    }
    return true;
  }

  async function approve() {
    const yes = await confirm({
      title: 'Duyệt bài đăng',
      message: 'Duyệt bài này? Bài sẽ hiển thị cho người tìm phòng.',
      confirmText: 'Duyệt bài',
    });
    if (!yes) return;
    setBusy(true);
    try {
      await api(`/admin/room-posts/${postId}/approve`, { method: 'POST', body: { expectedUpdatedAt: post.updatedAt } });
      toast('Đã duyệt bài');
      navigate(listUrl);
    } catch (err) {
      if (!(await handleConflict(err))) toast(errorText(err), 'error');
      setBusy(false);
    }
  }

  // Hiển thị lại bài bị ẩn do vi phạm: nội dung hiện tại có thể chưa được ai duyệt nên nhắc xem lại
  async function restore() {
    const yes = await confirm({
      title: 'Hiển thị lại bài đăng',
      message: (
        <>
          <p>Bài sẽ hiển thị với nội dung hiện tại. Hãy xem lại nội dung trước khi xác nhận.</p>
          {post.editedAfterHidden && <Notice tone="warn">Chủ bài đã sửa bài sau khi bị ẩn.</Notice>}
          {post.hiddenBeforeApproval && (
            <Notice tone="warn">Bài bị ẩn khi chưa được duyệt, nội dung này chưa từng được kiểm duyệt.</Notice>
          )}
        </>
      ),
      confirmText: 'Hiển thị lại',
    });
    if (!yes) return;
    setBusy(true);
    try {
      const { data } = await api(`/admin/room-posts/${postId}/restore`, {
        method: 'POST', body: { expectedUpdatedAt: post.updatedAt },
      });
      setPost(data);
      toast('Đã hiển thị lại bài');
    } catch (err) {
      if (!(await handleConflict(err))) toast(errorText(err), 'error');
    }
    setBusy(false);
  }

  const contact = [post.allowZalo && 'Zalo', post.allowCall && 'Gọi điện'].filter(Boolean).join(', ');
  const isLandlord = post.postKind === 'landlord';

  return (
    <>
      <BackLink to={listUrl} />
      <PageHeader
        title={post.title}
        subtitle={<><ModerationBadges post={post} /> <PostKindBadge post={post} /> gửi lúc {formatDate(post.submittedAt)}</>}
        actions={post.moderationStatus === 'pending' && (
          <>
            <button className="btn btn-danger-outline" onClick={() => setRejecting(true)} disabled={busy}>Từ chối</button>
            <button className="btn btn-primary" onClick={approve} disabled={busy}>Duyệt bài</button>
          </>
        )}
      />
      {error && <Notice tone="error">{error}</Notice>}
      {changed && (
        <Notice tone="error">
          {changed}. <button className="btn btn-sm" onClick={load}>Tải lại bài</button>
        </Notice>
      )}
      {post.isResubmission && post.moderationStatus === 'pending' && (
        <Notice>
          Bài này đã được đăng từ {formatDay(post.firstPublishedAt)}. Chủ bài vừa sửa nội dung nên bài cần được duyệt lại.
        </Notice>
      )}
      {post.hiddenByAdmin && (
        <Notice tone="warn">
          <strong>Bài đang bị ẩn do vi phạm:</strong> {post.rejectionReason}{' '}
          <button className="btn btn-sm" onClick={restore} disabled={busy}>Hiển thị lại</button>
        </Notice>
      )}
      {post.moderationStatus === 'rejected' && !post.hiddenByAdmin && (
        <Notice tone="warn"><strong>Lý do từ chối:</strong> {post.rejectionReason}</Notice>
      )}
      {post.openReportCount > 0 && (
        <Notice tone="warn">
          Có {post.openReportCount} báo cáo đang chờ xử lý.{' '}
          <Link to={`/reports?postId=${post.postId}`}>Xem báo cáo</Link>
        </Notice>
      )}

      <Section title={`Ảnh (${post.images.length})`}>
        {post.images.length === 0 ? <Empty>Bài chưa có ảnh.</Empty> : (
          <div className="photo-grid">
            {post.images.map((img, i) => (
              <button key={img.imageId} type="button" onClick={() => setPhoto(img)}
                aria-label={`Xem ảnh ${i + 1}${img.isCover ? ' (ảnh bìa)' : ''}`}>
                <img src={img.imageUrl} alt={img.caption || ''} loading="lazy" />
              </button>
            ))}
          </div>
        )}
      </Section>

      {/* B6: video để duyệt; videos có thể thiếu khi backend cũ chưa trả */}
      <Section title={`Video (${(post.videos || []).length})`}>
        {(post.videos || []).length === 0 ? <Empty>Bài chưa có video.</Empty> : (
          <div className="video-grid">
            {post.videos.map((v, i) => (
              <figure key={v.videoId}>
                <video controls preload="metadata" poster={v.thumbnailUrl} src={v.videoUrl}
                  aria-label={`Video ${i + 1}`} />
                <figcaption className="muted small">Video {i + 1} · {formatDuration(v.durationSec)}</figcaption>
              </figure>
            ))}
          </div>
        )}
      </Section>

      <Section title="Thông tin phòng">
        <InfoTable rows={[
          ['Loại bài', POST_KINDS[post.postKind]],
          ['Giá thuê', `${formatMoney(post.monthlyRent)}/tháng`],
          ['Tiền cọc', post.depositAmount === null ? '—' : formatMoney(post.depositAmount)],
          ['Điện, nước, chi phí chung', post.utilityCostNote],
          ['Diện tích', post.areaM2 === null ? '—' : `${post.areaM2.toLocaleString('vi-VN')} m²`],
          ['Loại phòng', ROOM_TYPES[post.roomType]],
          // Bài chủ nhà không dùng "Số người đang ở"
          ...(isLandlord ? [] : [['Đang ở', post.currentOccupants === null ? '—' : `${post.currentOccupants} người`]]),
          isLandlord
            ? ['Số chỗ / phòng còn trống', String(post.seekingRoommates)]
            : ['Cần tìm', `${post.seekingRoommates} người`],
          ['Ngày vào ở', post.availableFrom && post.availableFrom.split('-').reverse().join('/')],
          ['Địa chỉ', (
            <>
              {post.addressText || post.streetAddress}
              {post.latitude !== null && (
                <>
                  {' · '}
                  <a target="_blank" rel="noreferrer"
                    href={`https://www.openstreetmap.org/?mlat=${post.latitude}&mlon=${post.longitude}#map=17/${post.latitude}/${post.longitude}`}>
                    Xem trên bản đồ
                  </a>
                </>
              )}
            </>
          )],
          ['Tiện ích', post.amenities.map((a) => a.name).join(', ')],
          ['Mô tả', post.description],
          ...(post.moderationStatus === 'approved' ? [
            ['Tình trạng', LISTING[post.listingStatus]],
            ['Hết hạn', formatDate(post.expiresAt)],
          ] : []),
        ]} />
      </Section>

      <Section title="Bạn cùng phòng và liên hệ">
        <InfoTable rows={[
          ['Giới tính', GENDERS[post.preferredGender]],
          ['Đối tượng', occupationText(post)],
          ['Hút thuốc', allowed(post.smokingAllowed)],
          ['Thú cưng', allowed(post.petsAllowed)],
          ['Mong muốn khác', post.roommateExpectations],
          ['SĐT liên hệ', post.contactPhone],
          ['Cách liên hệ', contact],
        ]} />
      </Section>

      <Section title="Chủ bài">
        <InfoTable rows={[
          ['Tên', post.owner.displayName || '(chưa đặt tên)'],
          ['Email', post.owner.email],
          ['Ngày tham gia', formatDate(post.owner.createdAt)],
        ]} />
      </Section>

      <Section title="Lịch sử giá">
        {/* Chỉ ghi khi admin duyệt và giá khác lần trước; mới nhất lên đầu */}
        {!post.priceHistory || post.priceHistory.length === 0 ? <Empty>Chưa có (bài chưa từng được duyệt).</Empty> : (
          <div className="table-wrap">
            <table className="table table-compact">
              <thead>
                <tr><th>Áp dụng từ</th><th>Giá thuê</th><th>Thay đổi</th></tr>
              </thead>
              <tbody>
                {post.priceHistory.map((h, i, all) => {
                  const diff = i === 0 ? null : h.monthlyRent - all[i - 1].monthlyRent;
                  return { ...h, diff };
                }).reverse().map((h) => (
                  <tr key={`${h.effectiveFrom}-${h.monthlyRent}`}>
                    <td>{formatDate(h.effectiveFrom)}</td>
                    <td>{formatMoney(h.monthlyRent)}/tháng</td>
                    <td>{h.diff === null ? 'Giá đầu tiên'
                      : `${h.diff > 0 ? '↑' : '↓'} ${formatMoney(Math.abs(h.diff))}`}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Section>

      <Section title="Lịch sử kiểm duyệt">
        {post.moderationLogs.length === 0 ? <Empty>Chưa có lịch sử.</Empty> : (
          <div className="table-wrap">
            <table className="table table-compact">
              <thead>
                <tr><th>Thời gian</th><th>Hành động</th><th>Người làm</th><th>Ghi chú</th></tr>
              </thead>
              <tbody>
                {post.moderationLogs.map((l) => (
                  <tr key={l.logId}>
                    <td>{formatDate(l.createdAt)}</td>
                    <td>{ACTIONS[l.action] || l.action}</td>
                    <td>{l.actor ? l.actor.displayName : '—'}</td>
                    <td className="post-text">{l.note || '—'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Section>

      {photo && (
        <Modal wide title={photo.isCover ? 'Ảnh bìa' : 'Ảnh phòng'} onClose={() => setPhoto(null)}>
          <img className="photo-large" src={photo.imageUrl} alt={photo.caption || ''} />
          {photo.caption && <p className="muted">{photo.caption}</p>}
        </Modal>
      )}
      {rejecting && (
        <RejectModal
          post={post}
          reason={reason}
          setReason={setReason}
          onClose={() => setRejecting(false)}
          onConflict={handleConflict}
          onRejected={() => { toast('Đã từ chối bài'); navigate(listUrl); }}
        />
      )}
    </>
  );
}

function BackLink({ to }) {
  return <Link to={to} className="back-link">← Danh sách bài đăng</Link>;
}

export function Section({ title, children }) {
  return (
    <section className="post-section">
      <h2>{title}</h2>
      {children}
    </section>
  );
}

// Bảng hai cột nhãn / nội dung; nội dung trống hiện "—"
export function InfoTable({ rows }) {
  return (
    <div className="table-wrap">
      <table className="table table-compact post-info">
        <tbody>
          {rows.map(([label, value]) => (
            <tr key={label}>
              <td className="muted">{label}</td>
              <td className="post-text">{value || '—'}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

// Từ chối kèm lý do (chủ bài thấy trong app và trong thông báo)
function RejectModal({ post, reason, setReason, onClose, onConflict, onRejected }) {
  const [fieldError, setFieldError] = useState('');
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);
  const length = reason.trim().length;

  const change = (text) => { setReason(text); setFieldError(''); };

  async function submit(e) {
    e.preventDefault();
    setError('');
    if (length < REASON_MIN) {
      setFieldError(`Lý do từ chối cần ít nhất ${REASON_MIN} ký tự`);
      return;
    }
    setSaving(true);
    try {
      await api(`/admin/room-posts/${post.postId}/reject`, {
        method: 'POST',
        body: { reason: reason.trim(), expectedUpdatedAt: post.updatedAt },
      });
      onRejected();
    } catch (err) {
      if (await onConflict(err)) return; // hộp thoại đã đóng
      setError(errorText(err));
      setSaving(false);
    }
  }

  return (
    <Modal
      title="Từ chối bài đăng"
      onClose={onClose}
      footer={(
        <>
          <button className="btn" type="button" onClick={onClose}>Hủy</button>
          <button className="btn btn-danger" form="reject-form" disabled={saving}>Từ chối bài</button>
        </>
      )}
    >
      <form id="reject-form" className="form" onSubmit={submit}>
        <p className="confirm-text">Từ chối <strong>{post.title}</strong>? Bài sẽ không hiển thị cho người tìm phòng.</p>
        <div className="page-actions">
          {REASONS.map((r) => (
            <button key={r} type="button" className="btn btn-sm" onClick={() => change(r)}>{r}</button>
          ))}
        </div>
        <Field label="Lý do từ chối" error={fieldError}
          hint={`Chủ bài sẽ thấy lý do này để sửa lại bài · ${length}/${REASON_MAX} ký tự`}>
          <textarea rows={4} maxLength={REASON_MAX} value={reason} onChange={(e) => change(e.target.value)} autoFocus
            placeholder="VD: Ảnh phòng bị mờ, vui lòng chụp lại" />
        </Field>
        {error && <Notice tone="error">{error}</Notice>}
      </form>
    </Modal>
  );
}
