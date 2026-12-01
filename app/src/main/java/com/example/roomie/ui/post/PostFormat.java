package com.example.roomie.ui.post;

import androidx.annotation.Nullable;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Đổi định dạng ngày và diện tích giữa form và API. Thuần Java để unit test. */
final class PostFormat {

    static final double MAX_AREA = 1000;

    /** Đang gõ: tối đa 4 chữ số phần nguyên, một dấu "," hoặc ".", tối đa 1 chữ số sau dấu (NUMERIC(6,1)). */
    private static final Pattern AREA_TYPING = Pattern.compile("\\d{0,4}([.,]\\d?)?");
    private static final Pattern AREA_VALUE = Pattern.compile("\\d{1,4}([.,]\\d)?");
    private static final Pattern ISO_DATE = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})");

    private PostFormat() {}

    // ---------- Ngày chuyển vào ----------

    /** DatePicker trả tháng đếm từ 0: (2026, 11, 15) => "2026-12-15". */
    static String isoDate(int year, int month0, int day) {
        return String.format(Locale.US, "%04d-%02d-%02d", year, month0 + 1, day);
    }

    /** "2026-12-15" => {2026, 11, 15} (tháng đếm từ 0, đưa thẳng vào DatePicker); sai dạng => null. */
    @Nullable
    static int[] pickerDate(@Nullable String iso) {
        if (iso == null) return null;
        Matcher m = ISO_DATE.matcher(iso);
        if (!m.matches()) return null;
        return new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)) - 1,
                Integer.parseInt(m.group(3))};
    }

    /** "2026-12-15" => "15/12/2026"; sai dạng thì trả nguyên chuỗi. */
    static String displayDate(String iso) {
        Matcher m = ISO_DATE.matcher(iso);
        return m.matches() ? m.group(3) + "/" + m.group(2) + "/" + m.group(1) : iso;
    }

    // ---------- Diện tích ----------

    /** Bộ lọc khi gõ. Chuỗi hiển thị có đuôi " m²" (đặt bằng code) luôn cho qua. */
    static boolean isAreaTyping(String text) {
        return text.endsWith(" m²") || AREA_TYPING.matcher(text).matches();
    }

    /** Bỏ đuôi " m²" và khoảng trắng: "28,5 m²" => "28,5". */
    static String stripArea(String text) {
        return text.replace("m²", "").replace(" ", "").trim();
    }

    /** "28,5" / "28.5" / "28,5 m²" => 28.5; trống => null; sai dạng hoặc ngoài (0, 1000] => NaN. */
    @Nullable
    static Double parseArea(String text) {
        String s = stripArea(text);
        if (s.isEmpty()) return null;
        if (!AREA_VALUE.matcher(s).matches()) return Double.NaN;
        double value = Double.parseDouble(s.replace(',', '.'));
        return value <= 0 || value > MAX_AREA ? Double.NaN : value;
    }

    /** 28.5 => "28,5"; 28.0 => "28". */
    static String formatArea(double value) {
        double rounded = Math.round(value * 10) / 10.0;
        if (rounded == Math.rint(rounded)) return String.valueOf((long) rounded);
        return String.format(Locale.US, "%.1f", rounded).replace('.', ',');
    }
}
