package com.example.roomie.ui.review;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

public class ReviewFormatTest {

    @Test
    public void rating_dauPhayVaMotChuSo() {
        assertEquals("4,5", ReviewFormat.rating(4.5));
        assertEquals("4,0", ReviewFormat.rating(4));
        assertEquals("4,7", ReviewFormat.rating(4.66));
        assertEquals("5,0", ReviewFormat.rating(5));
    }

    @Test
    public void percent_lamTronVaChanBien() {
        assertEquals(0, ReviewFormat.percent(0, 10));
        assertEquals(0, ReviewFormat.percent(3, 0));
        assertEquals(33, ReviewFormat.percent(1, 3));
        assertEquals(67, ReviewFormat.percent(2, 3));
        assertEquals(100, ReviewFormat.percent(5, 5));
    }

    @Test
    public void countOf_thieuKhoaLa0() {
        Map<String, Integer> d = new HashMap<>();
        d.put("5", 7);
        assertEquals(7, ReviewFormat.countOf(d, 5));
        assertEquals(0, ReviewFormat.countOf(d, 1));
        assertEquals(0, ReviewFormat.countOf(null, 3));
    }

    @Test
    public void isEdited_soSanhHaiMoc() {
        assertFalse(ReviewFormat.isEdited("2026-12-05T06:30:35.240Z", "2026-12-05T06:30:35.240Z"));
        assertFalse(ReviewFormat.isEdited("2026-12-05T06:30:35.240Z", "2026-12-05T06:30:35.900Z"));
        assertTrue(ReviewFormat.isEdited("2026-12-05T06:30:35.240Z", "2026-12-06T01:00:00.000Z"));
        assertFalse(ReviewFormat.isEdited(null, "2026-12-06T01:00:00.000Z"));
        assertFalse(ReviewFormat.isEdited("2026-12-05T06:30:35Z", "khong-phai-ngay"));
    }

    @Test
    public void cleanComment_rongThanhNull() {
        assertNull(ReviewFormat.cleanComment(null));
        assertNull(ReviewFormat.cleanComment("   \n "));
        assertEquals("Phòng sạch", ReviewFormat.cleanComment("  Phòng sạch \n"));
    }
}
