package com.example.roomie.ui.profile;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import com.example.roomie.data.remote.SessionManager;
import com.example.roomie.ui.auth.SplashActivity;
import com.example.roomie.ui.home.HomeActivity;

/**
 * Màn trung gian (không có giao diện) khi bấm thông báo đẩy.
 * Server gửi click_action = ACTION_OPEN nên Android mở màn này kể cả khi app đang chạy ngầm
 * (mở Splash thì Android chỉ đưa app lên lại, Splash không nhận được postId).
 * Dữ liệu của push (postId, type, notificationId) nằm trong extras.
 */
public class NotificationOpenActivity extends AppCompatActivity {

    /** Trùng clickAction trong Roomie_backend/src/modules/accounts/push.js */
    public static final String ACTION_OPEN = "com.example.roomie.OPEN_NOTIFICATION";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent post = new SessionManager(this).isLoggedIn()
                ? NotificationTargets.fromPush(this, getIntent()) : null;

        if (post == null) {
            // Chưa đăng nhập hoặc thông báo không gắn bài: mở app như bình thường
            startActivity(new Intent(this, SplashActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (isTaskRoot()) {
            // App chưa chạy: đặt Home bên dưới để bấm quay lại về Home
            Intent home = new Intent(this, HomeActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivities(new Intent[]{home, post});
        } else {
            // App đang chạy: mở bài lên trên màn người dùng đang xem
            startActivity(post);
        }
        finish();
    }
}
