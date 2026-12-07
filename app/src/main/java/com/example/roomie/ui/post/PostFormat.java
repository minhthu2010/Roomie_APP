package com.example.roomie.ui.post;

import androidx.annotation.Nullable;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Đổi định dạng ngày, diện tích, SĐT giữa form và API. Thuần Java để unit test. */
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

    // ---------- Lịch sử giá (B4): ngày theo giờ Việt Nam ----------

    private static final TimeZone VN_TIME = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");

    /** Thời gian API => "dd/MM/yyyy" theo giờ Việt Nam (không theo múi giờ của máy); trống nếu không đọc được. */
    public static String vnDay(@Nullable String iso) {
        return formatVn(iso, "dd/MM/yyyy");
    }

    /** Thời gian API => "MM/yyyy" theo giờ Việt Nam. */
    public static String vnMonth(@Nullable String iso) {
        return formatVn(iso, "MM/yyyy");
    }

    private static String formatVn(@Nullable String iso, String pattern) {
        Date date = parseIso(iso);
        if (date == null) return "";
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.US);
        f.setTimeZone(VN_TIME);
        return f.format(date);
    }

    /** So hai mốc giá: 1 tăng, -1 giảm, 0 không đổi. */
    public static int priceTrend(long previous, long current) {
        return Long.compare(current, previous);
    }

    /** 5.3 => "5,3"; 12.0 => "12"; bỏ dấu (mũi tên đã thể hiện tăng/giảm). */
    public static String formatPercent(double percent) {
        double abs = Math.abs(Math.round(percent * 10) / 10.0);
        return abs == Math.rint(abs)
                ? String.valueOf((long) abs)
                : String.format(Locale.US, "%.1f", abs).replace('.', ',');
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

    // ---------- SĐT liên hệ ----------

    /** SĐT liên hệ: đúng 10 chữ số, bắt đầu bằng 0 (khớp kiểm tra của server). */
    private static final Pattern VN_PHONE = Pattern.compile("0\\d{9}");
    private static final Pattern PHONE_84 = Pattern.compile("84\\d{9}");

    /**
     * Bỏ khoảng trắng, dấu chấm, gạch ngang; "+84..." và "84" + 9 số => "0...".
     * "0912 345 678" / "+84912345678" / "84912345678" => "0912345678". null => "".
     */
    public static String normalizePhone(@Nullable String phone) {
        if (phone == null) return "";
        String v = phone.trim().replaceAll("[\\s.\\-]", "");
        if (v.startsWith("+84")) return "0" + v.substring(3);
        if (PHONE_84.matcher(v).matches()) return "0" + v.substring(2);
        return v;
    }

    /** Đã chuẩn hóa bằng {@link #normalizePhone}: đúng 10 chữ số, bắt đầu bằng 0. */
    public static boolean isValidPhone(@Nullable String normalized) {
        return normalized != null && VN_PHONE.matcher(normalized).matches();
    }

    // ---------- Loại bài, số người ----------

    public static final String KIND_ROOMMATE = "roommate";
    public static final String KIND_LANDLORD = "landlord";
    /** Ô "Khác" của số người cần tìm: các số 1–3 đã có nút riêng */
    static final int MIN_OTHER_SLOTS = 4;
    static final int MAX_ROOMMATE_SLOTS = 10;
    static final int MAX_LANDLORD_SLOTS = 100;
    static final int MAX_CURRENT_OCCUPANTS = 10;
    /** Kết quả của {@link #parseCount}: không phải số hoặc ngoài khoảng */
    static final int INVALID_COUNT = -1;

    /** Bài "Chủ nhà cho thuê"; null / giá trị khác = bài người ở ghép (mặc định của server). */
    public static boolean isLandlord(@Nullable String postKind) {
        return KIND_LANDLORD.equals(postKind);
    }

    /** Số người cần tìm tối đa theo loại bài (khớp CHECK của server). */
    static int maxSlots(@Nullable String postKind) {
        return isLandlord(postKind) ? MAX_LANDLORD_SLOTS : MAX_ROOMMATE_SLOTS;
    }

    /** Số bước của luồng đăng bài: bài chủ nhà không có bước 6 (bài test). */
    public static int totalSteps(@Nullable String postKind) {
        return isLandlord(postKind) ? 5 : 6;
    }

    /**
     * Ô nhập số người: "" => null (để trống); không phải số nguyên hoặc ngoài [min, max] => {@link #INVALID_COUNT}.
     */
    @Nullable
    static Integer parseCount(@Nullable String text, int min, int max) {
        String v = text == null ? "" : text.trim();
        if (v.isEmpty()) return null;
        if (!v.matches("\\d{1,4}")) return INVALID_COUNT;
        int n = Integer.parseInt(v);
        return n < min || n > max ? INVALID_COUNT : n;
    }

    // ---------- Nhắc còn thiếu ----------

    /** ["tiêu đề", "mô tả"] => "tiêu đề, mô tả"; rỗng => "". */
    public static String joinMissing(@Nullable List<String> items) {
        if (items == null || items.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (s == null || s.isEmpty()) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(s);
        }
        return sb.toString();
    }

    // ---------- Vị trí ----------

    /*
     * Ghim cách tâm phường/xã xa hơn ngưỡng thì hỏi lại người dùng (server không có ranh giới phường).
     * Ngưỡng theo loại đơn vị: phường (đô thị) nhỏ, bán kính vài km; xã / đặc khu sau sáp nhập 2025 có thể
     * rộng vài trăm km², nên dùng ngưỡng lớn hơn để không báo nhầm.
     */
    static final double FAR_FROM_WARD_KM = 5;
    static final double FAR_FROM_COMMUNE_KM = 15;
    private static final Pattern COMMUNE_PREFIX =
            Pattern.compile("^(xã|đặc khu)\\s", Pattern.UNICODE_CASE | Pattern.CASE_INSENSITIVE);

    /** "Xã Bình Chánh" / "Đặc khu Phú Quốc" => 15 km; "Phường Bến Thành" (hoặc không rõ) => 5 km. */
    static double farThresholdKm(@Nullable String wardName) {
        return wardName != null && COMMUNE_PREFIX.matcher(wardName.trim()).find()
                ? FAR_FROM_COMMUNE_KM : FAR_FROM_WARD_KM;
    }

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
