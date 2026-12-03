package com.example.roomie.ui.profile;

import android.content.Context;
import android.content.Intent;

import com.example.roomie.data.accounts.AccountModels;
import com.example.roomie.data.accounts.AccountsApi;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiClient;

import com.example.roomie.ui.myposts.MyPostDetailActivity;
import com.example.roomie.ui.room.ChiTietPhongActivity;

/**
 * Bấm thông báo (trong màn Thông báo hoặc thông báo đẩy) thì mở bài theo postId trong payload.
 * Thông báo gửi cho chủ bài (kiểm duyệt, sắp hết hạn, hoạt động trên bài) mở MyPostDetailActivity,
 * vì bài có thể đang chờ duyệt / bị từ chối / hết hạn nên không xem được ở màn chi tiết công khai.
 * Các loại còn lại (ví dụ kết quả báo cáo gửi người báo cáo) mở ChiTietPhongActivity.
 */
public final class NotificationTargets {

    /** Extra gắn vào Intent mở app từ thông báo đẩy (cùng tên khóa server gửi trong data). */
    public static final String EXTRA_POST_ID = "postId";
    public static final String EXTRA_TYPE = "type";
    public static final String EXTRA_NOTIFICATION_ID = "notificationId";

    private NotificationTargets() {}

    /** Loại thông báo mà người nhận là chủ bài. */
    static boolean isForPostOwner(String type) {
        return "post_moderation".equals(type)
                || "post_expiring".equals(type)
                || "post_activity".equals(type);
    }

    /** Intent mở bài; null nếu thông báo không gắn với bài nào. */
    public static Intent postIntent(Context context, String type, String postId) {
        if (postId == null || postId.isEmpty()) return null;
        if (isForPostOwner(type)) {
            return new Intent(context, MyPostDetailActivity.class)
                    .putExtra(MyPostDetailActivity.EXTRA_POST_ID, postId);
        }
        return new Intent(context, ChiTietPhongActivity.class)
                .putExtra(ChiTietPhongActivity.EXTRA_POST_ID, postId);
    }

    /**
     * Bấm thông báo đẩy: Firebase (app ở nền, qua click_action) hoặc RoomieMessagingService (app đang mở)
     * gắn data của push vào Intent mở NotificationOpenActivity. Đánh dấu thông báo đã đọc rồi trả Intent mở bài,
     * null nếu thông báo không có postId.
     */
    public static Intent fromPush(Context context, Intent launch) {
        if (launch == null) return null;
        Intent open = postIntent(context, launch.getStringExtra(EXTRA_TYPE), launch.getStringExtra(EXTRA_POST_ID));
        String notificationId = launch.getStringExtra(EXTRA_NOTIFICATION_ID);
        if (open != null && notificationId != null) {
            ApiClient.create(context, AccountsApi.class).markNotificationRead(notificationId)
                    .enqueue(new ApiCallback<AccountModels.Notification>(null) {
                        @Override
                        public void onSuccess(AccountModels.Notification data) {}

                        @Override
                        public void onError(String message) {}
                    });
        }
        return open;
    }
}
