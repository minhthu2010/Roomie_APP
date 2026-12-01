package com.example.roomie.ui.post;

/** Tính kích thước khi nén ảnh trước khi tải lên. Thuần Java để unit test. */
final class PhotoSizing {

    private PhotoSizing() {}

    /**
     * inSampleSize (lũy thừa của 2) lớn nhất mà ảnh giải mã ra vẫn có cạnh dài ≥ maxEdge,
     * để giải mã nhẹ bộ nhớ rồi mới thu nhỏ chính xác. VD 4000x3000, 1600 => 2 (giải mã 2000x1500).
     */
    static int sampleSize(int width, int height, int maxEdge) {
        int longEdge = Math.max(width, height);
        int sample = 1;
        while (longEdge / (sample * 2) >= maxEdge) sample *= 2;
        return sample;
    }

    /** Kích thước sau khi thu cạnh dài về tối đa maxEdge, giữ tỉ lệ. Ảnh nhỏ hơn thì giữ nguyên. */
    static int[] targetSize(int width, int height, int maxEdge) {
        int longEdge = Math.max(width, height);
        if (longEdge <= maxEdge) return new int[]{width, height};
        double scale = (double) maxEdge / longEdge;
        return new int[]{
                Math.max(1, (int) Math.round(width * scale)),
                Math.max(1, (int) Math.round(height * scale))};
    }
}
