package com.example.roomie.ui.report;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.roomie.R;
import com.example.roomie.ui.home.HomeActivity;
import com.example.roomie.ui.post.PostFormat;
import com.example.roomie.ui.room.ChiTietPhongActivity;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Màn "Đã gửi báo cáo". Mở bằng {@link #intent}. */
public class DaGuiBaoCaoActivity extends AppCompatActivity {

    private static final String EXTRA_REASON = "REASON_CODE";
    private static final String EXTRA_CREATED_AT = "CREATED_AT";

    static Intent intent(Context context, String postId, String reasonCode, @Nullable String createdAt) {
        return new Intent(context, DaGuiBaoCaoActivity.class)
                .putExtra(ChiTietPhongActivity.EXTRA_POST_ID, postId)
                .putExtra(EXTRA_REASON, reasonCode)
                .putExtra(EXTRA_CREATED_AT, createdAt);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_da_gui_bao_cao);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_root), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        String postId = getIntent().getStringExtra(ChiTietPhongActivity.EXTRA_POST_ID);

        // Chi tiết phòng nằm ngay dưới màn này; CLEAR_TOP + SINGLE_TOP dùng lại màn đó, không mở thêm
        View.OnClickListener openPost = v -> {
            startActivity(ChiTietPhongActivity.intent(this, postId)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
        };

        View headerBar = findViewById(R.id.header_bar);
        ((TextView) headerBar.findViewById(R.id.tv_header_title)).setText(R.string.title_report_submitted);
        headerBar.findViewById(R.id.btn_back).setOnClickListener(openPost);
        findViewById(R.id.btn_back_to_post).setOnClickListener(openPost);
        findViewById(R.id.btn_back_to_explore).setOnClickListener(v -> {
            startActivity(new Intent(this, HomeActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
        });

        ((TextView) findViewById(R.id.tv_report_reason)).setText(getString(R.string.status_reason,
                getString(ReportUi.reasonLabel(getIntent().getStringExtra(EXTRA_REASON)))));
        Date sentAt = PostFormat.parseIso(getIntent().getStringExtra(EXTRA_CREATED_AT));
        ((TextView) findViewById(R.id.tv_report_time)).setText(getString(R.string.status_timestamp,
                new SimpleDateFormat("HH:mm · dd/MM/yyyy", Locale.US).format(sentAt != null ? sentAt : new Date())));

        if (postId != null) ReportUi.loadRoom(this, postId, null);
    }
}
