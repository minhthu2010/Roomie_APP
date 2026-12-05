package com.example.roomie.ui.search;

import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.example.roomie.R;
import com.example.roomie.ui.review.ReviewFormat;

/** Phần dùng chung của các thẻ phòng: nhãn "Chủ nhà cho thuê" (C2) và điểm "★ 4,5 (12)" (C5). */
public final class RoomCardExtras {

    public static final String KIND_LANDLORD = "landlord";

    private RoomCardExtras() {}

    /** Bài chủ nhà cho thuê: không có bài test phòng nên không hiện % tương thích. */
    public static boolean isLandlord(@Nullable String postKind) {
        return KIND_LANDLORD.equals(postKind);
    }

    public static void bindKind(TextView badge, @Nullable String postKind) {
        badge.setVisibility(isLandlord(postKind) ? View.VISIBLE : View.GONE);
    }

    /** Chưa có đánh giá thì ẩn. */
    public static void bindRating(TextView tv, @Nullable Double average, int count) {
        if (average == null || count <= 0) {
            tv.setVisibility(View.GONE);
            return;
        }
        tv.setVisibility(View.VISIBLE);
        tv.setText(tv.getContext().getString(R.string.room_rating_short, ReviewFormat.rating(average), count));
    }
}
