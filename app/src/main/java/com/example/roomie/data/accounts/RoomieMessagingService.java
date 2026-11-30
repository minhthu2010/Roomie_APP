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
import com.example.roomie.ui.auth.SplashActivity;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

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
        Intent open = new Intent(this, SplashActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, PushManager.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_bell)
                .setColor(ContextCompat.getColor(this, R.color.color_primary))
                .setContentTitle(n.getTitle())
                .setContentText(n.getBody())
                .setStyle(new NotificationCompat.BigTextStyle().bigText(n.getBody()))
                .setAutoCancel(true)
                .setContentIntent(pending);

        String id = message.getData().get("notificationId");
        int notifId = id != null ? id.hashCode() : (int) System.currentTimeMillis();
        NotificationManagerCompat.from(this).notify(notifId, builder.build());
    }
}
