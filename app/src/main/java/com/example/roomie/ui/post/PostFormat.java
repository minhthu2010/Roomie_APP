package com.example.roomie.ui.post;

import androidx.annotation.Nullable;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Đổi định dạng ngày và diện tích giữa form và API. Thuần Java để unit test. */
public final class PostFormat {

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

    /** Thời gian API trả về (ISO 8601 UTC) => Date; sai dạng => null. */
    @Nullable
    public static Date parseIso(@Nullable String value) {
        if (value == null) return null;
        for (String pattern : new String[]{"yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'"}) {
            SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            try {
                return f.parse(value);
            } catch (ParseException ignored) {
                // thử mẫu tiếp theo
            }
        }
        return null;
    }

    /** Thời gian API trả về => "dd/MM/yyyy" theo giờ của máy; trống nếu không đọc được. */
    public static String dayOf(@Nullable String iso) {
        Date date = parseIso(iso);
        return date == null ? "" : new SimpleDateFormat("dd/MM/yyyy", Locale.US).format(date);
    }

    // ---------- Diện tích ----------

    /** Bộ lọc khi gõ. Chuỗi hiển thị có đuôi " m²" (đặt bằng code) luôn cho qua. */
    public static boolean isAreaTyping(String text) {
        return text.endsWith(" m²") || AREA_TYPING.matcher(text).matches();
    }

    /** Bỏ đuôi " m²" và khoảng trắng: "28,5 m²" => "28,5". */
    public static String stripArea(String text) {
        return text.replace("m²", "").replace(" ", "").trim();
    }

    /** "28,5" / "28.5" / "28,5 m²" => 28.5; trống => null; sai dạng hoặc ngoài (0, 1000] => NaN. */
    @Nullable
    public static Double parseArea(String text) {
        String s = stripArea(text);
        if (s.isEmpty()) return null;
        if (!AREA_VALUE.matcher(s).matches()) return Double.NaN;
        double value = Double.parseDouble(s.replace(',', '.'));
        return value <= 0 || value > MAX_AREA ? Double.NaN : value;
    }

    /** 28.5 => "28,5"; 28.0 => "28". */
    public static String formatArea(double value) {
        double rounded = Math.round(value * 10) / 10.0;
        if (rounded == Math.rint(rounded)) return String.valueOf((long) rounded);
        return String.format(Locale.US, "%.1f", rounded).replace('.', ',');
    }

    // ---------- Tiền ----------

    /** 3800000 => "3.800.000" (dấu chấm ngăn cách hàng nghìn kiểu Việt Nam). */
    public static String groupThousands(long value) {
        return String.format(Locale.US, "%,d", value).replace(',', '.');
    }

    // ---------- Vị trí ----------

    /** Ghim cách tâm phường xa hơn mức này thì hỏi lại người dùng (server không có ranh giới phường). */
    static final double FAR_FROM_WARD_KM = 20;

    /** Làm tròn tọa độ 6 chữ số (~10 cm), để kéo bản đồ một chút không tạo PATCH thừa. */
    static double roundCoordinate(double value) {
        return Math.round(value * 1e6) / 1e6;
    }

    /** Khoảng cách đường chim bay (km) giữa hai tọa độ, công thức haversine. */
    static double distanceKm(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 6371.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /** 23.46 => "23"; 2.35 => "2,4". */
    static String formatKm(double km) {
        if (km >= 10) return String.valueOf(Math.round(km));
        return String.format(Locale.US, "%.1f", km).replace('.', ',');
    }
}
