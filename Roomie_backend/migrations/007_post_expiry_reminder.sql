-- Người B: lúc đã nhắc chủ bài "sắp hết hạn" (job bước 13). Gia hạn thì đặt lại NULL để lần sau nhắc tiếp.
ALTER TABLE room_posts ADD COLUMN IF NOT EXISTS expiry_reminded_at TIMESTAMPTZ;
