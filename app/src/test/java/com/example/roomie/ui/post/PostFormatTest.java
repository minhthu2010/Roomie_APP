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
}
