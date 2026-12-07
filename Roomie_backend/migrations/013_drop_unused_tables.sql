-- Bỏ các bảng không có tính năng nào dùng (đều trống):
--   faqs, feedback_tickets, feedback_attachments: màn "Câu hỏi thường gặp" / "Gửi phản hồi" không được làm.
--   Báo cáo bài đăng (nút cờ ở Chi tiết phòng) dùng reports + report_attachments, không liên quan.
--   user_preferred_areas: khu vực muốn tìm phòng lưu ở user_profiles.living_province_code / living_ward_code.

DROP TABLE IF EXISTS feedback_attachments;
DROP TABLE IF EXISTS feedback_tickets;
DROP TABLE IF EXISTS faqs;
DROP TABLE IF EXISTS user_preferred_areas;

-- Thông báo "trả lời phản hồi" đi theo tính năng góp ý đã bỏ
DELETE FROM notifications WHERE notification_type = 'feedback_reply';
ALTER TABLE notifications DROP CONSTRAINT IF EXISTS notifications_notification_type_check;
ALTER TABLE notifications ADD CONSTRAINT notifications_notification_type_check
  CHECK (notification_type IN ('room_match', 'post_activity', 'post_expiring',
                               'post_moderation', 'report_update', 'tip', 'system'));
