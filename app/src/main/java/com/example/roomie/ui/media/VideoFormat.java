package com.example.roomie.ui.media;

import java.util.Locale;

/** B6: tính toán video thuần Java (unit test được): thời lượng, giới hạn, kích thước nén 720p. */
public final class VideoFormat {

    public static final int MAX_VIDEOS = 3;
    public static final int MAX_DURATION_SEC = 120;
    /** Server làm tròn tới giây: dưới 120,5 giây vẫn nhận. */
    public static final long MAX_DURATION_MS = MAX_DURATION_SEC * 1000L + 499;
    public static final long MAX_SIZE_BYTES = 200L * 1024 * 1024;
    public static final int TARGET_SHORT_SIDE = 720;
    public static final int VIDEO_BITRATE = 2_500_000;

    private VideoFormat() {}

    /** 65 => "1:05"; 0 => "0:00". */
    public static String duration(int seconds) {
        int s = Math.max(0, seconds);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /** Thời lượng (ms) đọc từ MediaMetadataRetriever => giây làm tròn, tối thiểu 1. */
    public static int durationSec(long durationMs) {
        return (int) Math.max(1, Math.round(durationMs / 1000.0));
    }

    public static boolean isTooLong(long durationMs) {
        return durationMs > MAX_DURATION_MS;
    }

    /**
     * Chiều cao đích khi nén (Presentation.createForHeight), theo khung hình đã xoay (rotation 90/270 thì đổi
     * rộng và cao). Cạnh ngắn về 720, giữ tỉ lệ, số chẵn. Trả 0 nếu không cần thu nhỏ (cạnh ngắn ≤ 720 hoặc
     * không đọc được kích thước): giữ nguyên, không phóng to.
     */
    public static int targetHeight(int width, int height, int rotationDegrees) {
        if (width <= 0 || height <= 0) return 0;
        boolean swap = rotationDegrees % 180 != 0;
        int shownWidth = swap ? height : width;
        int shownHeight = swap ? width : height;
        int shortSide = Math.min(shownWidth, shownHeight);
        if (shortSide <= TARGET_SHORT_SIDE) return 0;
        if (shownHeight <= shownWidth) return TARGET_SHORT_SIDE;               // ngang hoặc vuông: cao = 720
        long scaled = Math.round(shownHeight * (double) TARGET_SHORT_SIDE / shownWidth); // dọc: rộng = 720
        return (int) (scaled % 2 == 0 ? scaled : scaled + 1);
    }

    /** Phần trăm tiến độ 0..100 từ số byte đã gửi. */
    public static int percent(long done, long total) {
        if (total <= 0) return 0;
        return (int) Math.max(0, Math.min(100, done * 100 / total));
    }
}
