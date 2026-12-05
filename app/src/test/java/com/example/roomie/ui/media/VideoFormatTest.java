package com.example.roomie.ui.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VideoFormatTest {

    @Test
    public void duration_phutGiay() {
        assertEquals("0:00", VideoFormat.duration(0));
        assertEquals("0:09", VideoFormat.duration(9));
        assertEquals("1:05", VideoFormat.duration(65));
        assertEquals("2:00", VideoFormat.duration(120));
    }

    @Test
    public void durationSec_lamTronToiThieu1() {
        assertEquals(1, VideoFormat.durationSec(200));
        assertEquals(60, VideoFormat.durationSec(60_400));
        assertEquals(61, VideoFormat.durationSec(60_500));
    }

    @Test
    public void isTooLong_khopServer() {
        assertFalse(VideoFormat.isTooLong(120_000));
        assertFalse(VideoFormat.isTooLong(120_499));
        assertTrue(VideoFormat.isTooLong(120_500));
        assertTrue(VideoFormat.isTooLong(180_000));
    }

    @Test
    public void targetHeight_ngangDocVaXoay() {
        assertEquals(720, VideoFormat.targetHeight(1920, 1080, 0));    // ngang 1080p
        assertEquals(1280, VideoFormat.targetHeight(1080, 1920, 0));   // dọc 1080p
        assertEquals(1280, VideoFormat.targetHeight(1920, 1080, 90));  // quay dọc, lưu ngang + rotation
        assertEquals(720, VideoFormat.targetHeight(3840, 2160, 180));  // 4K ngang
        assertEquals(0, VideoFormat.targetHeight(1280, 720, 0));       // đã 720p: giữ nguyên
        assertEquals(0, VideoFormat.targetHeight(640, 480, 90));       // nhỏ hơn: không phóng to
        assertEquals(0, VideoFormat.targetHeight(0, 0, 0));
    }

    @Test
    public void targetHeight_soChan() {
        int h = VideoFormat.targetHeight(1000, 2001, 0);
        assertEquals(0, h % 2);
    }

    @Test
    public void percent_chanBien() {
        assertEquals(0, VideoFormat.percent(5, 0));
        assertEquals(50, VideoFormat.percent(50, 100));
        assertEquals(100, VideoFormat.percent(150, 100));
    }
}
