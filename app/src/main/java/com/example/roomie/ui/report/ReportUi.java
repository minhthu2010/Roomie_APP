package com.example.roomie.ui.report;

import android.app.Activity;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.example.roomie.R;
import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.common.ImageLoader;
import com.example.roomie.data.discovery.DiscoveryApi;
import com.example.roomie.data.discovery.RoomModels;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiClient;
import com.example.roomie.ui.search.RoomFormat;

/** Phần dùng chung của hai màn báo cáo: thẻ phòng (room_card) và tên lý do. */
final class ReportUi {

    static final String REASON_OTHER = "other";

    private ReportUi() {}

    /** Mã lý do của API => chuỗi hiển thị. */
    static int reasonLabel(@Nullable String code) {
        if ("false_information".equals(code)) return R.string.reason_incorrect_info;
        if ("scam".equals(code)) return R.string.reason_scam_warning;
        if ("inappropriate_content".equals(code)) return R.string.reason_inappropriate_content;
        if ("duplicate".equals(code)) return R.string.reason_duplicate;
        return R.string.reason_other;
    }

    /** Đổ dữ liệu phòng thật vào room_card. Ẩn thẻ tới khi tải xong để không lộ chữ mẫu. tvPoster có thể null. */
    static void loadRoom(Activity activity, String postId, @Nullable TextView tvPoster) {
        View card = activity.findViewById(R.id.room_card);
        card.setVisibility(View.INVISIBLE);
        ApiClient.create(activity, DiscoveryApi.class).getRoomDetail(postId)
                .enqueue(new ApiCallback<RoomModels.RoomDetail>(activity) {
                    @Override
                    public void onSuccess(RoomModels.RoomDetail room) {
                        if (room == null) return;
                        ImageLoader.load(card.findViewById(R.id.img_room),
                                room.images == null || room.images.isEmpty() ? null : room.images.get(0).url,
                                R.drawable.img_room_placeholder);
                        ((TextView) card.findViewById(R.id.tv_room_title)).setText(room.title);
                        ((TextView) card.findViewById(R.id.tv_room_address)).setText(room.addressText);
                        ((TextView) card.findViewById(R.id.tv_room_price)).setText(
                                activity.getString(R.string.feed_price, RoomFormat.money(room.monthlyRent)));
                        card.setVisibility(View.VISIBLE);
                        if (tvPoster != null && room.owner != null && room.owner.displayName != null) {
                            tvPoster.setText(activity.getString(R.string.poster_info, room.owner.displayName));
                        }
                    }

                    @Override
                    public void onError(String message) {
                        AppNotificationHelper.showError(activity, message);
                    }
                });
    }
}
