package com.example.roomie.ui.myposts;

import android.app.Activity;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.roomie.R;
import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.data.posts.PostsApi;
import com.example.roomie.ui.post.PostFormat;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/** Phần dùng chung của danh sách Bài của tôi và màn quản lý một bài. */
final class MyPostUi {

    static final String APPROVED = "approved";
    static final String PENDING = "pending";
    static final String REJECTED = "rejected";

    static final String SEARCHING = "searching";
    static final String FILLED = "filled";
    static final String HIDDEN = "hidden";

    private MyPostUi() {}

    /** Nhãn: Chờ duyệt / Bị từ chối / Hết hạn / Đang tìm / Đã đủ người / Đang ẩn. */
    static int statusLabel(@Nullable String moderationStatus, @Nullable String listingStatus, boolean expired) {
        if (PENDING.equals(moderationStatus)) return R.string.my_post_status_pending;
        if (REJECTED.equals(moderationStatus)) return R.string.my_post_status_rejected;
        if (expired) return R.string.my_post_status_expired;
        if (FILLED.equals(listingStatus)) return R.string.my_post_status_found;
        if (HIDDEN.equals(listingStatus)) return R.string.my_post_status_hidden;
        return R.string.my_post_status_searching;
    }

    static String price(Context context, @Nullable Long monthlyRent) {
        return monthlyRent != null && monthlyRent > 0
                ? context.getString(R.string.post_preview_price, PostFormat.groupThousands(monthlyRent))
                : context.getString(R.string.post_preview_no_price);
    }

    static String orElse(Context context, @Nullable String value, int fallbackRes) {
        return value == null || value.trim().isEmpty() ? context.getString(fallbackRes) : value;
    }

    /** Xóa bài: API trả 204 không có body nên không dùng được ApiCallback. 404 = đã xóa ở nơi khác, coi như xong. */
    static void delete(Activity activity, PostsApi api, String postId, Runnable onDeleted, Runnable onFailed) {
        api.deletePost(postId).enqueue(new Callback<Void>() {
            @Override
            public void onResponse(@NonNull Call<Void> call, @NonNull Response<Void> response) {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (response.isSuccessful() || response.code() == 404) {
                    onDeleted.run();
                } else {
                    fail("Có lỗi xảy ra (mã " + response.code() + ")");
                }
            }

            @Override
            public void onFailure(@NonNull Call<Void> call, @NonNull Throwable t) {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                fail("Không kết nối được máy chủ. Kiểm tra mạng hoặc server rồi thử lại.");
            }

            private void fail(String message) {
                AppNotificationHelper.showError(activity, message);
                onFailed.run();
            }
        });
    }
}
