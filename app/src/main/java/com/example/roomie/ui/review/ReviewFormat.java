package com.example.roomie.ui.review;

import androidx.annotation.Nullable;

import com.example.roomie.ui.post.PostFormat;

import java.util.Date;
import java.util.Locale;
import java.util.Map;

/** B5: định dạng điểm đánh giá. Thuần Java để unit test. */
public final class ReviewFormat {

    public static final int MAX_COMMENT = 1000;

    private ReviewFormat() {}

    /** 4.5 => "4,5"; 4.0 => "4,0" (luôn 1 chữ số thập phân, dấu phẩy kiểu Việt Nam). */
    public static String rating(double average) {
        return String.format(Locale.US, "%.1f", Math.round(average * 10) / 10.0).replace('.', ',');
    }

    /** Phần trăm (0..100, làm tròn) cho thanh phân bố; total = 0 thì 0. */
    public static int percent(int count, int total) {
        if (total <= 0 || count <= 0) return 0;
        return (int) Math.min(100, Math.round(count * 100.0 / total));
    }

    /** Số đánh giá ở mức sao star (1..5); thiếu khóa thì 0. */
    public static int countOf(@Nullable Map<String, Integer> distribution, int star) {
        if (distribution == null) return 0;
        Integer n = distribution.get(String.valueOf(star));
        return n == null ? 0 : n;
    }

    /** Đã sửa: updatedAt sau createdAt từ 1 giây trở lên (lúc tạo hai mốc bằng nhau). */
    public static boolean isEdited(@Nullable String createdAt, @Nullable String updatedAt) {
        Date created = PostFormat.parseIso(createdAt);
        Date updated = PostFormat.parseIso(updatedAt);
        return created != null && updated != null && updated.getTime() - created.getTime() >= 1000;
    }

    /** Nhận xét gửi lên: bỏ khoảng trắng hai đầu; rỗng => null (không có nhận xét). */
    @Nullable
    public static String cleanComment(@Nullable String text) {
        if (text == null) return null;
        String trimmed = text.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
