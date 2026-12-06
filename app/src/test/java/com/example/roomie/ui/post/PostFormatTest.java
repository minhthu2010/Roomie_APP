package com.example.roomie.ui.post;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PostFormatTest {

    @Test
    public void pickerMonthIsZeroBased() {
        // Chọn 15/12/2026 trên DatePicker (tháng 11)
        assertEquals("2026-12-15", PostFormat.isoDate(2026, 11, 15));
        assertEquals("15/12/2026", PostFormat.displayDate("2026-12-15"));
        assertArrayEquals(new int[]{2026, 11, 15}, PostFormat.pickerDate("2026-12-15"));
        assertEquals("2027-01-05", PostFormat.isoDate(2027, 0, 5));
        assertNull(PostFormat.pickerDate("15/12/2026"));
    }

    @Test
    public void areaAcceptsVietnameseComma() {
        assertEquals(28.5, PostFormat.parseArea("28,5"), 0);
        assertEquals(28.5, PostFormat.parseArea("28.5"), 0);
        assertEquals(28.5, PostFormat.parseArea("28,5 m²"), 0);
        assertEquals(1000, PostFormat.parseArea("1000"), 0);
        assertNull(PostFormat.parseArea(""));
        assertNull(PostFormat.parseArea(" m²"));
    }

    @Test
    public void areaOutOfRangeOrMalformedIsNaN() {
        assertTrue(PostFormat.parseArea("0").isNaN());
        assertTrue(PostFormat.parseArea("0,0").isNaN());
        assertTrue(PostFormat.parseArea("1000,1").isNaN());
        assertTrue(PostFormat.parseArea("28,55").isNaN());
        assertTrue(PostFormat.parseArea("2,8,5").isNaN());
        assertTrue(PostFormat.parseArea(",5").isNaN());
    }

    @Test
    public void areaTypingFilter() {
        assertTrue(PostFormat.isAreaTyping(""));
        assertTrue(PostFormat.isAreaTyping("28,"));
        assertTrue(PostFormat.isAreaTyping("28,5"));
        assertTrue(PostFormat.isAreaTyping("28,5 m²"));
        assertFalse(PostFormat.isAreaTyping("28,55"));
        assertFalse(PostFormat.isAreaTyping("28,5,"));
        assertFalse(PostFormat.isAreaTyping("2.8,5"));
        assertFalse(PostFormat.isAreaTyping("12345"));
    }

    @Test
    public void areaDisplay() {
        assertEquals("28,5", PostFormat.formatArea(28.5));
        assertEquals("28", PostFormat.formatArea(28.0));
        assertEquals("1000", PostFormat.formatArea(1000));
    }

    @Test
    public void coordinatesRoundToSixDigits() {
        assertEquals(10.772123, PostFormat.roundCoordinate(10.7721234567), 0);
        assertEquals(106.658, PostFormat.roundCoordinate(106.65800000001), 0);
        // Hai tâm bản đồ lệch dưới 0,5 micro-độ cho cùng một giá trị: không tạo PATCH thừa
        assertEquals(PostFormat.roundCoordinate(10.7720001), PostFormat.roundCoordinate(10.7719999), 0);
    }

    @Test
    public void distanceBetweenCities() {
        // TP.HCM (Bến Thành) - Hà Nội (Hoàn Kiếm): khoảng 1.140 km đường chim bay
        double km = PostFormat.distanceKm(10.7725, 106.6980, 21.0285, 105.8542);
        assertTrue("km = " + km, km > 1130 && km < 1150);
        assertEquals(0, PostFormat.distanceKm(10.77, 106.69, 10.77, 106.69), 1e-9);
        // 0,06 độ vĩ ≈ 6,7 km: vượt ngưỡng cảnh báo 5 km; 0,04 độ ≈ 4,4 km thì không
        assertTrue(PostFormat.distanceKm(10.7, 106.7, 10.76, 106.7) > PostFormat.FAR_FROM_WARD_KM);
        assertFalse(PostFormat.distanceKm(10.7, 106.7, 10.74, 106.7) > PostFormat.FAR_FROM_WARD_KM);
    }

    @Test
    public void farThresholdByUnitType() {
        assertEquals(PostFormat.FAR_FROM_WARD_KM, PostFormat.farThresholdKm("Phường Bến Thành"), 0);
        assertEquals(PostFormat.FAR_FROM_COMMUNE_KM, PostFormat.farThresholdKm("Xã Bình Chánh"), 0);
        assertEquals(PostFormat.FAR_FROM_COMMUNE_KM, PostFormat.farThresholdKm(" xã Tân Nhựt"), 0);
        assertEquals(PostFormat.FAR_FROM_COMMUNE_KM, PostFormat.farThresholdKm("Đặc khu Phú Quốc"), 0);
        // Tên có chữ "Xã" ở giữa không phải xã; không rõ tên thì dùng ngưỡng phường
        assertEquals(PostFormat.FAR_FROM_WARD_KM, PostFormat.farThresholdKm("Phường Xã Đàn"), 0);
        assertEquals(PostFormat.FAR_FROM_WARD_KM, PostFormat.farThresholdKm(null), 0);
        // 0,1 độ vĩ ≈ 11,1 km: xa với phường, chưa xa với xã
        double km = PostFormat.distanceKm(10.7, 106.7, 10.8, 106.7);
        assertTrue(km > PostFormat.farThresholdKm("Phường Bến Thành"));
        assertFalse(km > PostFormat.farThresholdKm("Xã Bình Chánh"));
    }

    @Test
    public void moneyGroupsThousandsWithDots() {
        assertEquals("3.800.000", PostFormat.groupThousands(3_800_000));
        assertEquals("950.000", PostFormat.groupThousands(950_000));
        assertEquals("0", PostFormat.groupThousands(0));
        assertEquals("1.000.000.000", PostFormat.groupThousands(1_000_000_000L));
    }

    @Test
    public void kmText() {
        assertEquals("23", PostFormat.formatKm(23.46));
        assertEquals("2,4", PostFormat.formatKm(2.35001));
        assertEquals("1140", PostFormat.formatKm(1140.2));
    }

    @Test
    public void parseIso_readsApiTimesAsUtc() {
        assertEquals(1000L, PostFormat.parseIso("1970-01-01T00:00:01.000Z").getTime());
        assertEquals(1000L, PostFormat.parseIso("1970-01-01T00:00:01Z").getTime());
        assertNull(PostFormat.parseIso(null));
        assertNull(PostFormat.parseIso("hom qua"));
        assertEquals("", PostFormat.dayOf(null));
    }

    @Test
    public void normalizePhone_turnsCountryCodeIntoZero() {
        assertEquals("0912345678", PostFormat.normalizePhone("+84912345678"));
        assertEquals("0912345678", PostFormat.normalizePhone("84912345678"));
        assertEquals("0912345678", PostFormat.normalizePhone("+84 912 345 678"));
        assertEquals("0912345678", PostFormat.normalizePhone(" 0912.345-678 "));
        assertEquals("0912345678", PostFormat.normalizePhone("0912345678"));
        // "84" chỉ là mã quốc gia khi theo sau đúng 9 số
        assertEquals("841234567", PostFormat.normalizePhone("841234567"));
        assertEquals("", PostFormat.normalizePhone(null));
        assertEquals("", PostFormat.normalizePhone("   "));
    }

    @Test
    public void isValidPhone_requiresExactlyTenDigitsStartingWithZero() {
        assertTrue(PostFormat.isValidPhone("0912345678"));
        assertTrue(PostFormat.isValidPhone(PostFormat.normalizePhone("+84912345678")));
        assertFalse(PostFormat.isValidPhone("091234567"));     // 9 số
        assertFalse(PostFormat.isValidPhone("09123456789"));   // 11 số
        assertFalse(PostFormat.isValidPhone("1912345678"));    // không bắt đầu bằng 0
        assertFalse(PostFormat.isValidPhone("+84912345678"));  // chưa chuẩn hóa
        assertFalse(PostFormat.isValidPhone("09123a5678"));
        assertFalse(PostFormat.isValidPhone(""));
        assertFalse(PostFormat.isValidPhone(null));
    }

    @Test
    public void joinMissing_listsItemsWithCommas() {
        assertEquals("tiêu đề, mô tả, loại phòng",
                PostFormat.joinMissing(java.util.Arrays.asList("tiêu đề", "mô tả", "loại phòng")));
        assertEquals("ảnh phòng", PostFormat.joinMissing(java.util.Collections.singletonList("ảnh phòng")));
        assertEquals("a, b", PostFormat.joinMissing(java.util.Arrays.asList("a", "", null, "b")));
        assertEquals("", PostFormat.joinMissing(java.util.Collections.emptyList()));
        assertEquals("", PostFormat.joinMissing(null));
    }

    @Test
    public void slotLimitsDependOnPostKind() {
        assertEquals(10, PostFormat.maxSlots("roommate"));
        assertEquals(100, PostFormat.maxSlots("landlord"));
        assertEquals(10, PostFormat.maxSlots(null)); // bài cũ chưa có loại = ở ghép
        assertEquals(6, PostFormat.totalSteps("roommate"));
        assertEquals(5, PostFormat.totalSteps("landlord"));
        assertTrue(PostFormat.isLandlord("landlord"));
        assertFalse(PostFormat.isLandlord(null));
    }

    @Test
    public void otherSlotsMustBeWithinRange() {
        // Ô "Khác": 4–10 với ở ghép, 4–100 với chủ nhà
        assertEquals(Integer.valueOf(4), PostFormat.parseCount("4", 4, 10));
        assertEquals(Integer.valueOf(10), PostFormat.parseCount(" 10 ", 4, 10));
        assertEquals(Integer.valueOf(50), PostFormat.parseCount("50", 4, 100));
        assertEquals(Integer.valueOf(PostFormat.INVALID_COUNT), PostFormat.parseCount("11", 4, 10));
        assertEquals(Integer.valueOf(PostFormat.INVALID_COUNT), PostFormat.parseCount("3", 4, 10));
        assertEquals(Integer.valueOf(PostFormat.INVALID_COUNT), PostFormat.parseCount("101", 4, 100));
        assertEquals(Integer.valueOf(PostFormat.INVALID_COUNT), PostFormat.parseCount("abc", 4, 10));
        assertEquals(Integer.valueOf(PostFormat.INVALID_COUNT), PostFormat.parseCount("99999", 4, 100));
        assertNull(PostFormat.parseCount("", 4, 10));
        assertNull(PostFormat.parseCount(null, 4, 10));
    }

    @Test
    public void currentOccupantsAllowZeroToTen() {
        assertEquals(Integer.valueOf(0), PostFormat.parseCount("0", 0, PostFormat.MAX_CURRENT_OCCUPANTS));
        assertEquals(Integer.valueOf(10), PostFormat.parseCount("10", 0, PostFormat.MAX_CURRENT_OCCUPANTS));
        assertEquals(Integer.valueOf(PostFormat.INVALID_COUNT),
                PostFormat.parseCount("11", 0, PostFormat.MAX_CURRENT_OCCUPANTS));
        assertNull(PostFormat.parseCount("  ", 0, PostFormat.MAX_CURRENT_OCCUPANTS));
    }

    @Test
    public void priceHistoryDatesUseVietnamTime() {
        // 17:30 UTC ngày 31/12 = 00:30 ngày 01/01 giờ Việt Nam
        assertEquals("01/01/2027", PostFormat.vnDay("2026-12-31T17:30:00.000Z"));
        assertEquals("01/2027", PostFormat.vnMonth("2026-12-31T17:30:00Z"));
        assertEquals("31/12/2026", PostFormat.vnDay("2026-12-31T16:59:59.000Z"));
        assertEquals("", PostFormat.vnDay(null));
    }

    @Test
    public void priceTrendAndPercent() {
        assertEquals(1, PostFormat.priceTrend(3_600_000, 3_800_000));
        assertEquals(-1, PostFormat.priceTrend(3_800_000, 3_600_000));
        assertEquals(0, PostFormat.priceTrend(3_800_000, 3_800_000));
        assertEquals("5,3", PostFormat.formatPercent(-5.3));
        assertEquals("12", PostFormat.formatPercent(12.0));
        assertEquals("0,5", PostFormat.formatPercent(0.46));
    }
}
