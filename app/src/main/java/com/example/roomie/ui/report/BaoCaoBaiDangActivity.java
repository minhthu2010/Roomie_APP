package com.example.roomie.ui.report;

import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.example.roomie.R;
import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.data.posts.PostModels;
import com.example.roomie.data.posts.PostsApi;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiClient;
import com.example.roomie.data.remote.ApiResponse;
import com.example.roomie.ui.post.PhotoCompressor;
import com.example.roomie.ui.room.ChiTietPhongActivity;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;

/**
 * Form báo cáo bài đăng. Extra bắt buộc: ChiTietPhongActivity.EXTRA_POST_ID.
 * B5: thêm {@link #EXTRA_REVIEW_ID} để báo cáo một đánh giá trong bài đó (thẻ phòng vẫn là bài chứa đánh giá).
 */
public class BaoCaoBaiDangActivity extends AppCompatActivity {

    public static final String EXTRA_REVIEW_ID = "REVIEW_ID";

    private static final int MAX_PHOTOS = 3;
    private static final String STATE_REASON = "reason";
    private static final String STATE_PHOTOS = "photos";
    private static final MediaType TEXT = MediaType.get("text/plain; charset=utf-8");

    /** Ô lý do, icon của ô và mã gửi lên API (cùng thứ tự). */
    private static final int[] OPTION_IDS = {R.id.opt_incorrect_info, R.id.opt_scam, R.id.opt_inappropriate,
            R.id.opt_duplicate, R.id.opt_other};
    private static final int[] ICON_IDS = {R.id.icon_opt1, R.id.icon_opt2, R.id.icon_opt3, R.id.icon_opt4,
            R.id.icon_opt5};
    private static final String[] REASON_CODES = {"false_information", "scam", "inappropriate_content",
            "duplicate", ReportUi.REASON_OTHER};

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayList<Uri> photos = new ArrayList<>();

    private PhotoCompressor compressor;
    private ActivityResultLauncher<PickVisualMediaRequest> pickLauncher;
    private EditText edtDescription;
    private View btnSubmit;
    private String postId;
    @Nullable private String reviewId;
    @Nullable private String reason;
    @Nullable private Call<?> submitCall;
    private boolean submitting;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_bao_cao_bai_dang);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_root), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        reviewId = getIntent().getStringExtra(EXTRA_REVIEW_ID);
        View headerBar = findViewById(R.id.header_bar);
        ((TextView) headerBar.findViewById(R.id.tv_header_title)).setText(
                reviewId != null ? R.string.title_report_review : R.string.title_report_post);
        headerBar.findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_cancel).setOnClickListener(v -> finish());

        compressor = new PhotoCompressor(this, "report_upload");
        compressor.clear(); // file còn sót từ lần trước
        pickLauncher = registerForActivityResult(
                new ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS), this::onPicked);

        edtDescription = findViewById(R.id.edt_description);
        btnSubmit = findViewById(R.id.btn_submit);
        btnSubmit.setOnClickListener(v -> submit());
        findViewById(R.id.layout_add_photo).setOnClickListener(v -> openPicker());
        for (int i = 0; i < OPTION_IDS.length; i++) {
            String code = REASON_CODES[i];
            findViewById(OPTION_IDS[i]).setOnClickListener(v -> selectReason(code));
        }

        // Xoay màn hình: giữ lý do và ảnh đã chọn (ô mô tả tự giữ)
        if (savedInstanceState != null) {
            ArrayList<String> saved = savedInstanceState.getStringArrayList(STATE_PHOTOS);
            if (saved != null) for (String uri : saved) photos.add(Uri.parse(uri));
            selectReason(savedInstanceState.getString(STATE_REASON));
        }
        renderPhotos();

        postId = getIntent().getStringExtra(ChiTietPhongActivity.EXTRA_POST_ID);
        if (postId == null) {
            findViewById(R.id.room_card).setVisibility(View.GONE);
            setSubmitEnabled(false);
            AppNotificationHelper.showError(this, getString(R.string.report_missing_post));
            return;
        }
        ReportUi.loadRoom(this, postId, findViewById(R.id.tv_poster));
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        ArrayList<String> uris = new ArrayList<>();
        for (Uri uri : photos) uris.add(uri.toString());
        outState.putStringArrayList(STATE_PHOTOS, uris);
        outState.putString(STATE_REASON, reason);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        if (submitCall != null) submitCall.cancel();
        compressor.clear();
    }

    // ---------- Lý do ----------

    private void selectReason(@Nullable String code) {
        reason = code;
        for (int i = 0; i < OPTION_IDS.length; i++) {
            boolean selected = REASON_CODES[i].equals(code);
            findViewById(OPTION_IDS[i]).setBackgroundResource(
                    selected ? R.drawable.bg_option_selected : R.drawable.bg_option_unselected);
            ImageView icon = findViewById(ICON_IDS[i]);
            icon.setImageResource(selected ? R.drawable.ic_check : R.drawable.ic_radio_unselected);
            icon.setContentDescription(getString(selected ? R.string.cd_selected : R.string.cd_unselected));
        }
        ((TextView) findViewById(R.id.tv_description_title)).setText(ReportUi.REASON_OTHER.equals(code)
                ? R.string.additional_description_required_title : R.string.additional_description_title);
        edtDescription.setError(null);
    }

    // ---------- Ảnh bằng chứng ----------

    private void openPicker() {
        if (submitting) return;
        if (photos.size() >= MAX_PHOTOS) {
            AppNotificationHelper.showInfo(this, getString(R.string.report_photo_full, MAX_PHOTOS));
            return;
        }
        pickLauncher.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build());
    }

    private void onPicked(List<Uri> uris) {
        boolean trimmed = false;
        for (Uri uri : uris) {
            if (photos.contains(uri)) continue;
            if (photos.size() >= MAX_PHOTOS) {
                trimmed = true;
                break;
            }
            photos.add(uri);
        }
        if (trimmed) AppNotificationHelper.showInfo(this, getString(R.string.report_photo_full, MAX_PHOTOS));
        renderPhotos();
    }

    private void renderPhotos() {
        LinearLayout row = findViewById(R.id.layout_report_photos);
        row.removeAllViews();
        row.setVisibility(photos.isEmpty() ? View.GONE : View.VISIBLE);
        for (Uri uri : photos) {
            View item = getLayoutInflater().inflate(R.layout.item_post_photo, row, false);
            Glide.with(this).load(uri).centerCrop().into((ImageView) item.findViewById(R.id.iv_photo));
            item.findViewById(R.id.btn_remove_photo).setOnClickListener(v -> {
                if (submitting) return;
                photos.remove(uri);
                renderPhotos();
            });
            row.addView(item, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        }
    }

    // ---------- Gửi ----------

    private void submit() {
        if (submitting || postId == null) return;
        if (reason == null) {
            AppNotificationHelper.showError(this, getString(R.string.report_reason_required));
            return;
        }
        String description = edtDescription.getText().toString().trim();
        if (ReportUi.REASON_OTHER.equals(reason) && description.isEmpty()) {
            edtDescription.setError(getString(R.string.report_description_required));
            edtDescription.requestFocus();
            return;
        }
        edtDescription.setError(null);

        // Khóa nút ngay từ lúc nén ảnh: bấm nhanh hai lần chỉ gửi một báo cáo
        submitting = true;
        setSubmitEnabled(false);
        String reasonCode = reason;
        List<Uri> picked = new ArrayList<>(photos);
        worker.execute(() -> {
            List<File> files = new ArrayList<>();
            List<Uri> unreadable = new ArrayList<>();
            for (Uri uri : picked) {
                File file = compressor.compress(uri);
                if (file != null) files.add(file);
                else unreadable.add(uri);
            }
            main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (!unreadable.isEmpty()) {
                    // Bỏ ảnh hỏng và để người dùng tự quyết định gửi lại, không âm thầm gửi thiếu ảnh
                    photos.removeAll(unreadable);
                    renderPhotos();
                    submitFailed(getString(R.string.report_photo_unreadable));
                    return;
                }
                send(reasonCode, description, files);
            });
        });
    }

    private void send(String reasonCode, String description, List<File> files) {
        List<MultipartBody.Part> parts = new ArrayList<>();
        for (File file : files) {
            parts.add(MultipartBody.Part.createFormData(
                    "images", file.getName(), RequestBody.create(file, PhotoCompressor.JPEG)));
        }
        Call<ApiResponse<PostModels.Report>> call = ApiClient.create(this, PostsApi.class).createReport(
                RequestBody.create(postId, TEXT), reviewId == null ? null : RequestBody.create(reviewId, TEXT),
                RequestBody.create(reasonCode, TEXT),
                description.isEmpty() ? null : RequestBody.create(description, TEXT), parts);
        submitCall = call;
        call.enqueue(new ApiCallback<PostModels.Report>(this) {
            @Override
            public void onSuccess(PostModels.Report data) {
                submitCall = null;
                startActivity(DaGuiBaoCaoActivity.intent(BaoCaoBaiDangActivity.this, postId, reasonCode,
                        data != null ? data.createdAt : null));
                finish(); // bấm back ở màn "Đã gửi" không quay lại form
            }

            @Override
            public void onError(String message) {
                submitCall = null;
                submitFailed(message);
            }
        });
    }

    private void submitFailed(String message) {
        submitting = false;
        compressor.clear(); // lần gửi sau nén lại từ ảnh gốc
        setSubmitEnabled(true);
        AppNotificationHelper.showError(this, message);
    }

    private void setSubmitEnabled(boolean enabled) {
        btnSubmit.setEnabled(enabled);
        btnSubmit.setAlpha(enabled ? 1f : 0.5f);
    }
}
