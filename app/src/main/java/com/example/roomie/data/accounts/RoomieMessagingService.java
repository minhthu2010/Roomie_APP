package com.example.roomie.data.accounts;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.example.roomie.R;
import com.example.roomie.ui.profile.NotificationOpenActivity;
import com.example.roomie.ui.profile.NotificationTargets;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

/**
 * Nhận thông báo đẩy từ Firebase.
 * App ở nền / đã tắt: Android tự hiện thông báo (phần "notification" của push).
 * App đang mở: Firebase gọi onMessageReceived, ta tự hiện thông báo.
 */
public class RoomieMessagingService extends FirebaseMessagingService {

    @Override
    public void onNewToken(@NonNull String token) {
        // Token đổi (cài lại app, xóa dữ liệu...): báo lại server nếu đang đăng nhập
        PushManager.sendToServer(this, token);
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage message) {
        RemoteMessage.Notification n = message.getNotification();
        if (n == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;

        PushManager.ensureChannel(this);
        // Gắn data của push (postId, type, notificationId) để NotificationOpenActivity mở đúng bài.
        // Khi app ở nền, Firebase tự hiện thông báo và mở màn đó qua click_action (server gửi kèm).
        Map<String, String> data = message.getData();
        Intent open = new Intent(this, NotificationOpenActivity.class)
                .setAction(NotificationOpenActivity.ACTION_OPEN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        for (String key : new String[]{NotificationTargets.EXTRA_POST_ID, NotificationTargets.EXTRA_TYPE,
                NotificationTargets.EXTRA_NOTIFICATION_ID}) {
            if (data.get(key) != null) open.putExtra(key, data.get(key));
        }
        String id = data.get(NotificationTargets.EXTRA_NOTIFICATION_ID);
        int notifId = id != null ? id.hashCode() : (int) System.currentTimeMillis();
        // requestCode khác nhau cho mỗi thông báo, nếu không các PendingIntent sẽ dùng chung extras
        PendingIntent pending = PendingIntent.getActivity(this, notifId, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, PushManager.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_bell)
                .setColor(ContextCompat.getColor(this, R.color.color_primary))
                .setContentTitle(n.getTitle())
                .setContentText(n.getBody())
                .setStyle(new NotificationCompat.BigTextStyle().bigText(n.getBody()))
                .setAutoCancel(true)
                .setContentIntent(pending);

        NotificationManagerCompat.from(this).notify(notifId, builder.build());
    }
}
