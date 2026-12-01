package com.example.roomie.ui.post;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PhotoSizingTest {

    @Test
    public void sampleSizeKeepsLongEdgeAtLeastMax() {
        assertEquals(2, PhotoSizing.sampleSize(4000, 3000, 1600));   // giải mã 2000x1500
        assertEquals(4, PhotoSizing.sampleSize(3000, 8000, 1600));   // ảnh dọc: 750x2000
        assertEquals(1, PhotoSizing.sampleSize(1600, 1200, 1600));
        assertEquals(1, PhotoSizing.sampleSize(800, 600, 1600));     // ảnh nhỏ giữ nguyên
        assertEquals(2, PhotoSizing.sampleSize(3200, 100, 1600));    // vừa đúng 1600 sau khi chia
    }

    @Test
    public void targetSizeScalesLongEdgeToMax() {
        assertArrayEquals(new int[]{1600, 1200}, PhotoSizing.targetSize(2000, 1500, 1600));
        assertArrayEquals(new int[]{600, 1600}, PhotoSizing.targetSize(750, 2000, 1600));
        assertArrayEquals(new int[]{800, 600}, PhotoSizing.targetSize(800, 600, 1600));
        assertArrayEquals(new int[]{1600, 1}, PhotoSizing.targetSize(4000, 1, 1600)); // không về 0
    }
}
