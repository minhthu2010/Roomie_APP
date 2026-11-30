package com.example.roomie.data.accounts;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.example.roomie.R;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiClient;
import com.example.roomie.data.remote.SessionManager;
import com.google.firebase.messaging.FirebaseMessaging;

/**
 * Thông báo đẩy (FCM) của người A.
 * - Sau khi đăng nhập: lấy FCM token của máy rồi gửi lên PUT /me/device-tokens.
 * - Khi đăng xuất: xóa token trên máy, server gửi vào token cũ sẽ bị từ chối và tự dọn khỏi DB.
 * Server gửi push qua common/notify.js (cùng lúc lưu vào màn Thông báo).
 */
public final class PushManager {

    /** Trùng channelId backend gửi trong push.js */
    public static final String CHANNEL_ID = "roomie_default";
    private static final String TAG = "RoomiePush";
    private static final int REQUEST_POST_NOTIFICATIONS = 4201;
    private static final String PREFS = "roomie_push";
    private static final String KEY_ASKED_PERMISSION = "asked_post_notifications";

    private PushManager() {}

    /** Kênh thông báo (Android 8+). Gọi nhiều lần không sao. */
    public static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || manager.getNotificationChannel(CHANNEL_ID) != null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                context.getString(R.string.push_channel_name), NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription(context.getString(R.string.push_channel_desc));
        manager.createNotificationChannel(channel);
    }

    /** Đã đăng nhập thì lấy token hiện tại của máy và gửi lên server. */
    public static void registerCurrentToken(Context context) {
        Context app = context.getApplicationContext();
        if (!new SessionManager(app).isLoggedIn()) return;
        ensureChannel(app);
        FirebaseMessaging.getInstance().getToken().addOnCompleteListener(task -> {
            if (task.isSuccessful() && task.getResult() != null) {
                sendToServer(app, task.getResult());
            } else {
                Log.w(TAG, "Không lấy được FCM token", task.getException());
            }
        });
    }

    /** Gửi token lên server (bỏ qua nếu chưa đăng nhập). */
    public static void sendToServer(Context context, String token) {
        Context app = context.getApplicationContext();
        if (!new SessionManager(app).isLoggedIn()) return;
        ApiClient.create(app, AccountsApi.class)
                .registerDeviceToken(new AccountModels.DeviceTokenRequest(token))
                .enqueue(new ApiCallback<Object>(null) {
                    @Override
                    public void onSuccess(Object data) {}

                    @Override
                    public void onError(String message) {
                        Log.w(TAG, "Gửi FCM token thất bại: " + message);
                    }
                });
    }

    /** Đăng xuất: hủy token của máy để tài khoản cũ không còn nhận push ở máy này. */
    public static void clearToken() {
        FirebaseMessaging.getInstance().deleteToken();
    }

    /** Android 13+ phải xin quyền hiện thông báo. Hỏi một lần, người dùng từ chối thì thôi. */
    public static void askPermissionIfNeeded(Activity activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) return;
        // Lưu riêng (không nằm trong phiên đăng nhập) để đăng xuất rồi vào lại không bị hỏi lại
        SharedPreferences prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (prefs.getBoolean(KEY_ASKED_PERMISSION, false)) return;
        prefs.edit().putBoolean(KEY_ASKED_PERMISSION, true).apply();
        ActivityCompat.requestPermissions(activity,
                new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_POST_NOTIFICATIONS);
    }
}
