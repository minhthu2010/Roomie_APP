package com.example.roomie.common;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.example.roomie.R;

/**
 * Đường giá đơn giản (B4) vẽ bằng Canvas: các mốc cách đều theo thứ tự, trục dọc theo giá thấp nhất–cao nhất.
 * Dùng ở thẻ "Giá 12 tháng qua" (bài của tôi); C có thể dùng lại cho biểu đồ ở chi tiết phòng.
 */
public class PriceLineView extends View {

    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float dotRadius;
    private long[] prices = new long[0];

    public PriceLineView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        float density = getResources().getDisplayMetrics().density;
        dotRadius = 3.5f * density;
        int color = ContextCompat.getColor(context, R.color.maroon_primary);
        linePaint.setColor(color);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(2f * density);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        dotPaint.setColor(color);
    }

    /** Giá theo thứ tự thời gian (cũ -> mới). */
    public void setPrices(long[] prices) {
        this.prices = prices == null ? new long[0] : prices.clone();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int n = prices.length;
        if (n < 2) return;
        long min = prices[0];
        long max = prices[0];
        for (long p : prices) {
            min = Math.min(min, p);
            max = Math.max(max, p);
        }
        float left = getPaddingLeft() + dotRadius;
        float right = getWidth() - getPaddingRight() - dotRadius;
        float top = getPaddingTop() + dotRadius;
        float bottom = getHeight() - getPaddingBottom() - dotRadius;
        float stepX = (right - left) / (n - 1);

        path.reset();
        for (int i = 0; i < n; i++) {
            float x = left + stepX * i;
            // Giá không đổi (max == min): vẽ đường nằm giữa
            float ratio = max == min ? 0.5f : (float) (prices[i] - min) / (max - min);
            float y = bottom - ratio * (bottom - top);
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
            canvas.drawCircle(x, y, dotRadius, dotPaint);
        }
        canvas.drawPath(path, linePaint);
    }
}
