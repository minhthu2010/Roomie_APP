package com.example.roomie.ui.post;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ViewFlipper;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.AppCompatButton;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.roomie.R;
import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.data.posts.PostModels;
import com.example.roomie.data.posts.PostsApi;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiClient;
import com.example.roomie.ui.map.MapSupport;
import com.example.roomie.ui.myposts.BaiDangCuaToiActivity;
import com.example.roomie.ui.room.ChiTietPhongActivity;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TimeZone;

public class PostFlowActivity extends AppCompatActivity {

    public static final String EXTRA_STEP = "EXTRA_STEP";
    /** Mở lại bản nháp / bài đã có. Không truyền = tạo bài mới (nháp được tạo khi bấm "Tiếp tục" lần đầu). */
    public static final String EXTRA_POST_ID = "EXTRA_POST_ID";

    private static final int TOTAL_STEPS = 6;
    /** currentStep 1–6 trùng với draftStep. Bước 6 = bài test của phòng. */
    private static final int STEP_ROOM_TEST = 6;
    /**
     * Xem trước / đăng thành công. Đánh số ngoài dải 8–22 (các màn quản lý bài, hồ sơ cũ) để không đụng nhau.
     * TODO(bước 9): đánh số lại khi tách các màn 8–22 sang MyPostDetailActivity.
     */
    private static final int STEP_PREVIEW = 23;
    private static final int STEP_SUCCESS = 24;

    private static final String STATE_POST_ID = "state_post_id";
    private static final String STATE_STEP = "state_step";

    private int currentStep = 3;
    /** Activity được tạo lại (Don't keep activities / hệ thống thu hồi): giữ bước đang mở, không nhảy theo draftStep. */
    private boolean restored;
    /** Bài test xong (RESULT_OK) trong lúc bài còn đang tải lại: tải xong thì sang màn xem trước. */
    private boolean previewAfterLoad;

    private PostsApi postsApi;
    private PostForm form;
    private LocationStep locationStep;
    private PhotoStep photoStep;
    private RoomTestStep roomTestStep;
    private PreviewStep previewStep;
    private String postId;
    private int savedDraftStep;     // draftStep đang lưu trên server (0 = chưa có nháp)
    private boolean saving;
    private boolean loading;        // đang tải bài lần đầu

    /** JSON từng bước (1–4) ở lần lưu thành công gần nhất; chỉ PATCH khi form khác bản này. */
    private final Map<Integer, JsonObject> savedState = new HashMap<>();

    private enum SaveStatus { NONE, SAVING, SAVED, FAILED }
    private SaveStatus saveStatus = SaveStatus.NONE;
    private String savedAtText;

    private ViewFlipper viewFlipper;
    private TextView tvHeaderCaption;
    private TextView tvHeaderTitle;
    private TextView tvHeaderSubtitle;
    private AppCompatButton btnReadAll;
    private LinearLayout progressSection;
    private LinearLayout bottomBar;
    private TextView tvStepTitle;
    private TextView tvStepPercent;
    private ProgressBar progressBar;
    private AppCompatButton btnBack;
    private AppCompatButton btnNext;
    private ImageButton btnBackIcon;

    private AppCompatButton btnManageStatus;
    private AppCompatButton btnEditPost;
    private AppCompatButton btnEditPreview;
    private AppCompatButton btnPublishRoom;

    private RelativeLayout optStatusSearching;
    private RelativeLayout optStatusFound;
    private RelativeLayout optStatusHidden;

    private AppCompatButton btnCancelDelete;
    private AppCompatButton btnConfirmDelete;

    private RelativeLayout cardUserProfile;
    private RelativeLayout menuVerificationSafety;
    private RelativeLayout menuNotifications;
    private RelativeLayout menuSettings;
    private RelativeLayout btnLogoutRow;

    private AppCompatButton btnCancelEditProfile;
    private AppCompatButton btnSaveProfileChanges;

    private AppCompatButton btnReverifyPhone;
    private AppCompatButton btnSendEmailCode;

    private RelativeLayout menuChangePasswordItem;
    private RelativeLayout menuNotifSettingsItem;
    private RelativeLayout menuPrivacyAccountItem;
    private RelativeLayout menuFeedbackItem;
    private RelativeLayout btnLogoutSettings;

    private AppCompatButton btnCancelChangePass;
    private AppCompatButton btnSavePassword;

    private RelativeLayout btnDeviceNotifSettings;
    private TextView btnLinkSendFeedback;

    private AppCompatButton btnCancelFeedback;
    private AppCompatButton btnSubmitFeedbackFinal;

    private RelativeLayout menuChangePassPrivItem;
    private AppCompatButton btnStayLoggedIn;
    private AppCompatButton btnConfirmLogout;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        MapSupport.init(this); // osmdroid: phải gọi trước setContentView (bản đồ bước 4)
        setContentView(R.layout.activity_post_flow);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        if (savedInstanceState != null && savedInstanceState.containsKey(STATE_STEP)) {
            // Tạo lại sau khi bị hủy (VD đang làm bài test với "Don't keep activities"): đúng bài, đúng màn
            restored = true;
            postId = savedInstanceState.getString(STATE_POST_ID);
            currentStep = savedInstanceState.getInt(STATE_STEP, 1);
            if (postId == null) currentStep = 1; // chưa tạo nháp thì chưa có gì để giữ
        } else {
            postId = getIntent().getStringExtra(EXTRA_POST_ID);
            currentStep = getIntent().getIntExtra(EXTRA_STEP, 1);
            if (postId != null) currentStep = Math.max(1, Math.min(currentStep, TOTAL_STEPS));
            else currentStep = 1;
        }

        postsApi = ApiClient.create(this, PostsApi.class);
        initViews();
        // Các bước có launcher (quyền vị trí, chọn ảnh, bài test) phải tạo ngay trong onCreate
        locationStep = new LocationStep(this);
        photoStep = new PhotoStep(this, postsApi, () -> postId);
        roomTestStep = new RoomTestStep(this, () -> postId, this::onRoomTestCompleted);
        previewStep = new PreviewStep(this, postsApi, () -> postId, this::jumpToStep);
        form = new PostForm(this, locationStep);
        rememberSavedState(); // bài mới: form trống là mốc, chưa gõ gì thì không tạo nháp
        setupListeners();
        setupBottomNavListeners();
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                onSystemBack();
            }
        });
        // loadPost trước updateStepUI: đang tải thì bước 6 chưa tải trạng thái bài test (loadPost xong sẽ tải)
        if (postId != null) loadPost();
        updateStepUI();
        loadAmenities();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_POST_ID, postId);
        outState.putInt(STATE_STEP, currentStep);
    }

    @Override
    protected void onResume() {
        super.onResume();
        locationStep.onResume();
    }

    @Override
    protected void onPause() {
        locationStep.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        locationStep.onDestroy();
        photoStep.onDestroy();
        super.onDestroy();
    }

    // ---------- Nối API bước 1–4 ----------

    private void loadAmenities() {
        postsApi.getAmenities().enqueue(new ApiCallback<List<PostModels.Amenity>>(this) {
            @Override
            public void onSuccess(List<PostModels.Amenity> data) {
                if (data == null) return;
                form.showAmenities(data);
                previewStep.setAmenities(data);
                // Chip vừa dựng xong: tiện ích đang chọn chính là tiện ích đã lưu, không tính là thay đổi
                JsonObject base = savedState.get(2);
                JsonObject now = form.snapshot(2);
                if (base != null && now != null && now.has("amenityCodes")) {
                    base.add("amenityCodes", now.get("amenityCodes"));
                }
            }

            @Override
            public void onError(String message) {
                // Không tải được thì bước 2 chỉ thiếu chip tiện ích; không chặn người dùng
            }
        });
    }

    private void loadPost() {
        loading = true;
        setSaving(true);
        postsApi.getMyPost(postId).enqueue(new ApiCallback<PostModels.MyPost>(this) {
            @Override
            public void onSuccess(PostModels.MyPost data) {
                loading = false;
                setSaving(false);
                if (data == null) return;
                savedDraftStep = data.draftStep == null ? 1 : data.draftStep;
                form.fill(data);
                photoStep.fill(data.images);
                rememberSavedState();
                String at = formatSavedAt(data.updatedAt);
                if (at != null) {
                    savedAtText = at;
                    saveStatus = SaveStatus.SAVED;
                }
                // Mở không kèm bước: vào đúng bước đang soạn (tạo lại sau khi bị hủy thì giữ màn đang mở)
                if (!restored && !getIntent().hasExtra(EXTRA_STEP)) {
                    currentStep = Math.max(1, Math.min(savedDraftStep, TOTAL_STEPS));
                }
                if (previewAfterLoad) {
                    previewAfterLoad = false;
                    currentStep = STEP_PREVIEW;
                }
                updateStepUI();
            }

            @Override
            public void onError(String message) {
                loading = false;
                setSaving(false);
                AppNotificationHelper.showError(PostFlowActivity.this, message);
                finish();
            }
        });
    }

    // ---------- Lưu nháp: "Tiếp tục", "Quay lại", ✕, back hệ thống ----------

    private interface SaveListener {
        /** Đã lưu xong, hoặc không có gì cần lưu. */
        void onSaved();

        /** message = null: form đang sai, lỗi đã hiện tại ô. */
        void onFailed(@Nullable String message);
    }

    /** Kết quả so form với lần lưu trước. */
    private static final class Changes {
        final JsonObject diff = new JsonObject();             // chỉ các trường đã đổi
        final Map<Integer, JsonObject> snapshots = new HashMap<>();
        boolean step2or3Dirty;
    }

    /** Ghi nhớ form hiện tại là "đã lưu" (sau khi đổ dữ liệu từ server hoặc PATCH thành công). */
    private void rememberSavedState() {
        for (int step = PostForm.FIRST_FORM_STEP; step <= PostForm.LAST_FORM_STEP; step++) {
            JsonObject snap = form.snapshot(step);
            if (snap != null) savedState.put(step, snap);
            else savedState.remove(step);
        }
    }

    /**
     * So form bước 1–3 với lần lưu trước. Bước đang mở được kiểm tra có báo lỗi;
     * form đang sai thì trả null. Bước khác đang sai thì bỏ qua (sẽ báo khi rời bước đó).
     */
    @Nullable
    private Changes collectChanges() {
        Changes changes = new Changes();
        for (int step = PostForm.FIRST_FORM_STEP; step <= PostForm.LAST_FORM_STEP; step++) {
            JsonObject now;
            if (step == currentStep) {
                PostModels.UpdatePostRequest req = form.buildStep(step);
                if (req == null) return null;
                now = req.toJson();
            } else {
                now = form.snapshot(step);
                if (now == null) continue;
            }
            changes.snapshots.put(step, now);
            JsonObject base = savedState.get(step);
            for (Map.Entry<String, JsonElement> field : now.entrySet()) {
                if (base == null || !Objects.equals(base.get(field.getKey()), field.getValue())) {
                    changes.diff.add(field.getKey(), field.getValue());
                    if (step != 1) changes.step2or3Dirty = true;
                }
            }
        }
        return changes;
    }

    /**
     * Lưu mọi thay đổi của bước 1–3 trong một PATCH. draftStep chỉ gửi khi {@code targetDraftStep}
     * lớn hơn giá trị đang lưu (truyền 0 để không đổi tiến độ). Không có gì đổi thì không gọi API.
     */
    private void save(int targetDraftStep, SaveListener listener) {
        if (saving) return;
        Changes changes = collectChanges();
        if (changes == null) {
            listener.onFailed(null);
            return;
        }
        boolean advance = targetDraftStep > savedDraftStep;
        if (changes.diff.size() == 0 && !advance) {
            listener.onSaved();
            return;
        }
        setSaving(true);
        showSaveStatus(SaveStatus.SAVING);
        if (postId == null) {
            createDraftThenSave(changes, advance ? targetDraftStep : 0, listener);
        } else {
            patch(changes, advance ? targetDraftStep : 0, listener);
        }
    }

    private void createDraftThenSave(Changes changes, int draftStep, SaveListener listener) {
        postsApi.createDraft().enqueue(new ApiCallback<PostModels.MyPost>(this) {
            @Override
            public void onSuccess(PostModels.MyPost data) {
                if (data == null) {
                    saveFailed(getString(R.string.post_status_failed), listener);
                    return;
                }
                // Giữ postId ngay: PATCH lỗi thì lưu lại không tạo thêm nháp
                postId = data.postId;
                savedDraftStep = data.draftStep == null ? 1 : data.draftStep;
                if (!changes.step2or3Dirty) {
                    // Bước 2–3 nhận giá trị mặc định của server (SĐT trong hồ sơ, Zalo/gọi điện)
                    form.fillStep2(data);
                    form.fillStep3(data);
                    for (int step = 2; step <= 3; step++) {
                        JsonObject snap = form.snapshot(step);
                        if (snap != null) savedState.put(step, snap);
                    }
                }
                if (changes.diff.size() == 0 && draftStep <= savedDraftStep) {
                    saveSucceeded(changes, null, listener);
                } else {
                    patch(changes, draftStep, listener);
                }
            }

            @Override
            public void onError(String message) {
                saveFailed(message, listener);
            }
        });
    }

    private void patch(Changes changes, int draftStep, SaveListener listener) {
        JsonObject body = changes.diff.deepCopy();
        if (draftStep > savedDraftStep) body.addProperty("draftStep", draftStep);
        postsApi.updatePost(postId, PostModels.UpdatePostRequest.bodyOf(body))
                .enqueue(new ApiCallback<PostModels.MyPost>(this) {
                    @Override
                    public void onSuccess(PostModels.MyPost data) {
                        saveSucceeded(changes, data, listener);
                    }

                    @Override
                    public void onError(String message) {
                        saveFailed(message, listener);
                    }
                });
    }

    private void saveSucceeded(Changes changes, @Nullable PostModels.MyPost data, SaveListener listener) {
        if (data != null && data.draftStep != null) savedDraftStep = data.draftStep;
        savedState.putAll(changes.snapshots);
        savedAtText = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
        setSaving(false);
        showSaveStatus(SaveStatus.SAVED);
        listener.onSaved();
    }

    private void saveFailed(String message, SaveListener listener) {
        setSaving(false);
        showSaveStatus(SaveStatus.FAILED);
        listener.onFailed(message);
    }

    /** Lỗi khi đang ở lại màn này: báo bằng snackbar (dòng trạng thái đã hiện "Thử lại"). */
    private void showSaveError(@Nullable String message) {
        if (message != null) AppNotificationHelper.showError(this, message);
    }

    /** "Tiếp tục" ở bước 1–3: lưu (kèm draftStep = bước kế tiếp) rồi sang bước sau. */
    private void goToNextStep() {
        final int step = currentStep;
        save(step + 1, new SaveListener() {
            @Override
            public void onSaved() {
                if (currentStep == step) currentStep = step + 1;
                updateStepUI();
            }

            @Override
            public void onFailed(@Nullable String message) {
                showSaveError(message);
            }
        });
    }

    /**
     * "Tiếp tục" ở bước 4: bắt buộc đủ tỉnh, phường, số nhà và vị trí ghim. Ghim cách tâm phường hơn 20 km
     * thì hỏi lại (server không có ranh giới phường nên chỉ kiểm tra ở app). Rồi lưu với draftStep = 5.
     */
    private void goToNextFromLocation() {
        if (!locationStep.validateForNext()) return;
        Double farKm = locationStep.farFromWardKm();
        if (farKm == null) {
            goToNextStep();
            return;
        }
        String ward = locationStep.wardName();
        new AlertDialog.Builder(this)
                .setTitle(R.string.post_location_far_title)
                .setMessage(getString(R.string.post_location_far_message,
                        ward != null ? ward : "", PostFormat.formatKm(farKm)))
                .setNegativeButton(R.string.post_location_far_fix, null)
                .setPositiveButton(R.string.post_location_far_keep, (d, w) -> goToNextStep())
                .show();
    }

    /** "Xem trước" ở bước 6: chỉ đi tiếp khi server xác nhận bài test đã xong. */
    private void goToPreviewFromRoomTest() {
        if (roomTestStep.canContinue()) goToPreview();
    }

    /** HabitQuizActivity trả RESULT_OK (phòng đã làm đủ bài test): lưu rồi sang màn xem trước. */
    private void onRoomTestCompleted() {
        if (loading) {
            // Activity vừa được tạo lại và bài còn đang tải: tải xong mới sang xem trước
            previewAfterLoad = true;
            return;
        }
        goToPreview();
    }

    /** Lưu thay đổi bước 1–4 còn lại (draftStep đã là 6 từ khi rời bước 5) rồi mở màn xem trước. */
    private void goToPreview() {
        save(STEP_ROOM_TEST, new SaveListener() {
            @Override
            public void onSaved() {
                currentStep = STEP_PREVIEW;
                updateStepUI();
            }

            @Override
            public void onFailed(@Nullable String message) {
                showSaveError(message);
            }
        });
    }

    // ---------- Bước 7: gửi duyệt, đăng thành công ----------

    /**
     * "Đăng phòng": lưu nốt thay đổi bước 1–4 (nếu có) rồi mới gửi duyệt. Lưu lỗi thì DỪNG, không submit,
     * để server không bao giờ duyệt bản cũ. Khóa nút suốt quá trình để không gửi hai lần.
     */
    private void publish() {
        if (saving || previewStep.isSubmitting()) return;
        lockForSubmit(true);
        save(STEP_ROOM_TEST, new SaveListener() {
            @Override
            public void onSaved() {
                lockForSubmit(true); // save() vừa mở khóa nút khi lưu xong
                previewStep.submit(new PreviewStep.SubmitListener() {
                    @Override
                    public void onSubmitted(PostModels.MyPost post) {
                        lockForSubmit(false);
                        currentStep = STEP_SUCCESS;
                        updateStepUI();
                        AppNotificationHelper.showSuccess(PostFlowActivity.this, getString(R.string.post_submit_success));
                    }

                    @Override
                    public void onIncomplete() {
                        lockForSubmit(false); // dialog thiếu sót đã hiện
                    }

                    @Override
                    public void onFailed(String message) {
                        lockForSubmit(false);
                        AppNotificationHelper.showError(PostFlowActivity.this, message);
                    }
                });
            }

            @Override
            public void onFailed(@Nullable String message) {
                lockForSubmit(false);
                AppNotificationHelper.showError(PostFlowActivity.this, getString(R.string.post_submit_save_failed));
            }
        });
    }

    private void lockForSubmit(boolean locked) {
        btnNext.setEnabled(!locked);
        btnNext.setAlpha(locked ? 0.6f : 1f);
        btnBack.setEnabled(!locked);
        btnBackIcon.setEnabled(!locked);
    }

    /** Bấm một dòng trong dialog thiếu sót: nhảy tới bước cần bổ sung. */
    private void jumpToStep(int step) {
        if (step < 1 || step > TOTAL_STEPS) return;
        currentStep = step;
        updateStepUI();
    }

    /** Màn đăng thành công: "Về Bài của tôi", back hệ thống, nút ← đều thoát hẳn luồng đăng bài. */
    private void goToMyPosts() {
        Intent intent = new Intent(this, BaiDangCuaToiActivity.class);
        // Đóng luôn các màn nằm giữa (Bản nháp...) nếu Bài của tôi đã có trong back stack
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    /** "Xem bài": chi tiết phòng của C (chủ bài xem được cả bài chưa duyệt). */
    private void openPostDetail() {
        if (postId == null) return;
        Intent intent = new Intent(this, ChiTietPhongActivity.class);
        intent.putExtra(ChiTietPhongActivity.EXTRA_POST_ID, postId);
        startActivity(intent);
    }

    /** "Quay lại" (bước 2–6): lưu bước hiện tại, không đổi draftStep, rồi về bước trước. */
    private void goToPreviousStep() {
        final int step = currentStep;
        save(0, new SaveListener() {
            @Override
            public void onSaved() {
                if (currentStep == step && step > 1) currentStep = step - 1;
                updateStepUI();
            }

            @Override
            public void onFailed(@Nullable String message) {
                showSaveError(message);
            }
        });
    }

    /**
     * ✕ (và back ở bước 1): lưu rồi về màn đã mở luồng này (Bài của tôi hoặc Bản nháp).
     * Còn ảnh đang tải / tải lỗi thì hỏi trước; mở lại bản nháp sẽ hiện đúng ảnh server đang có.
     */
    private void exitFlow() {
        if (photoStep.hasUnsaved()) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.post_photo_exit_title)
                    .setNegativeButton(R.string.post_exit_stay, null)
                    .setPositiveButton(R.string.post_photo_exit_confirm, (d, w) -> saveAndExit())
                    .show();
            return;
        }
        saveAndExit();
    }

    private void saveAndExit() {
        save(0, new SaveListener() {
            @Override
            public void onSaved() {
                // Bài mới chưa nhập gì thì không có nháp nào để báo
                if (postId != null) {
                    Toast.makeText(PostFlowActivity.this, R.string.post_exit_saved, Toast.LENGTH_SHORT).show();
                }
                finish();
            }

            @Override
            public void onFailed(@Nullable String message) {
                AlertDialog.Builder dialog = new AlertDialog.Builder(PostFlowActivity.this)
                        .setTitle(R.string.post_exit_failed_title)
                        .setNegativeButton(R.string.post_exit_stay, null)
                        .setPositiveButton(R.string.post_exit_discard, (d, w) -> finish());
                if (message != null) dialog.setMessage(message);
                dialog.show();
            }
        });
    }

    /** "Chưa lưu được · Thử lại": lưu lại, ở nguyên bước hiện tại. */
    private void retrySave() {
        save(0, new SaveListener() {
            @Override
            public void onSaved() {
                if (saveStatus == SaveStatus.FAILED) showSaveStatus(SaveStatus.SAVED);
            }

            @Override
            public void onFailed(@Nullable String message) {
                showSaveError(message);
            }
        });
    }

    private void onSystemBack() {
        if (loading) {
            finish();
            return;
        }
        if (saving) return;
        if (currentStep == 1) exitFlow();
        else if (isFormFlowStep()) goToPreviousStep();
        else handleBackNavigation();
    }

    /** Bước 1–6 của luồng đăng bài: ✕ lưu rồi thoát, "Quay lại" lưu rồi về bước trước, có dòng trạng thái lưu. */
    private boolean isFormFlowStep() {
        return currentStep >= 1 && currentStep <= STEP_ROOM_TEST;
    }

    /** Dòng phụ dưới tiêu đề: trạng thái lưu thật của bản nháp. */
    private void showSaveStatus(SaveStatus status) {
        saveStatus = status;
        if (!isFormFlowStep()) return;
        tvHeaderSubtitle.setVisibility(View.VISIBLE);
        tvHeaderSubtitle.setOnClickListener(null);
        tvHeaderSubtitle.setClickable(false);
        switch (status) {
            case SAVING:
                tvHeaderSubtitle.setText(R.string.post_saving);
                break;
            case SAVED:
                if (savedAtText == null) tvHeaderSubtitle.setText(R.string.auto_save_draft);
                else tvHeaderSubtitle.setText(getString(R.string.post_status_saved_at, savedAtText));
                break;
            case FAILED:
                tvHeaderSubtitle.setText(R.string.post_status_failed);
                tvHeaderSubtitle.setOnClickListener(v -> retrySave());
                break;
            default:
                tvHeaderSubtitle.setText(R.string.auto_save_draft);
        }
    }

    /** updatedAt (ISO UTC) => "HH:mm" nếu là hôm nay, ngược lại "dd/MM HH:mm". */
    @Nullable
    private static String formatSavedAt(@Nullable String iso) {
        if (iso == null) return null;
        for (String pattern : new String[]{"yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'"}) {
            SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            try {
                Date date = f.parse(iso);
                if (date == null) return null;
                boolean today = android.text.format.DateUtils.isToday(date.getTime());
                return new SimpleDateFormat(today ? "HH:mm" : "dd/MM HH:mm", Locale.getDefault()).format(date);
            } catch (ParseException ignored) {
                // thử mẫu tiếp theo
            }
        }
        return null;
    }

    /** Khóa các nút điều hướng khi đang gọi API để tránh bấm hai lần */
    private void setSaving(boolean value) {
        saving = value;
        btnNext.setEnabled(!value);
        btnNext.setAlpha(value ? 0.6f : 1f);
        btnBack.setEnabled(!value);
        btnBackIcon.setEnabled(!value);
    }

    /** Thanh tiến độ "BƯỚC x/6" */
    private void showProgress(int step) {
        int percent = Math.round(step * 100f / TOTAL_STEPS);
        tvStepTitle.setText(getString(R.string.post_step_progress, step, TOTAL_STEPS));
        tvStepPercent.setText(getString(R.string.post_step_percent, percent));
        progressBar.setProgress(percent);
    }

    private void initViews() {
        viewFlipper = findViewById(R.id.view_flipper);
        tvHeaderCaption = findViewById(R.id.tv_header_caption);
        tvHeaderTitle = findViewById(R.id.tv_header_title);
        tvHeaderSubtitle = findViewById(R.id.tv_header_subtitle);
        btnReadAll = findViewById(R.id.btn_read_all);
        progressSection = findViewById(R.id.progress_section);
        bottomBar = findViewById(R.id.bottom_bar);
        tvStepTitle = findViewById(R.id.tv_step_title);
        tvStepPercent = findViewById(R.id.tv_step_percent);
        progressBar = findViewById(R.id.progress_bar);
        btnBack = findViewById(R.id.btn_back);
        btnNext = findViewById(R.id.btn_next);
        btnBackIcon = findViewById(R.id.btn_back_icon);

        btnManageStatus = findViewById(R.id.btn_manage_status);
        btnEditPost = findViewById(R.id.btn_edit_post);
        btnEditPreview = findViewById(R.id.btn_edit_preview);
        btnPublishRoom = findViewById(R.id.btn_publish_room);

        optStatusSearching = findViewById(R.id.opt_status_searching);
        optStatusFound = findViewById(R.id.opt_status_found);
        optStatusHidden = findViewById(R.id.opt_status_hidden);

        btnCancelDelete = findViewById(R.id.btn_cancel_delete);
        btnConfirmDelete = findViewById(R.id.btn_confirm_delete);

        cardUserProfile = findViewById(R.id.card_user_profile);
        menuSettings = findViewById(R.id.menu_settings);
        btnLogoutRow = findViewById(R.id.btn_logout_row);

        btnCancelEditProfile = findViewById(R.id.btn_cancel_edit_profile);
        btnSaveProfileChanges = findViewById(R.id.btn_save_profile_changes);


        menuChangePasswordItem = findViewById(R.id.menu_change_password_item);

        btnCancelChangePass = findViewById(R.id.btn_cancel_change_pass);
        btnSavePassword = findViewById(R.id.btn_save_password);



    }

    private void setupBottomNavListeners() {
        int[] profileNavIds = {
            R.id.nav_item_profile_1,
            R.id.nav_item_profile_2,
            R.id.nav_item_profile_4,
            R.id.nav_item_profile_5,
            R.id.nav_item_profile_7
        };
        for (int id : profileNavIds) {
            View navProfile = findViewById(id);
            if (navProfile != null) {
                navProfile.setOnClickListener(v -> {
                    currentStep = 13;
                    updateStepUI();
                });
            }
        }

        int[] postsNavIds = {
            R.id.nav_item_posts_1,
            R.id.nav_item_posts_2,
            R.id.nav_item_posts_4,
            R.id.nav_item_posts_5,
            R.id.nav_item_posts_7
        };
        for (int id : postsNavIds) {
            View navPosts = findViewById(id);
            if (navPosts != null) {
                navPosts.setOnClickListener(v -> {
                    currentStep = 8;
                    updateStepUI();
                });
            }
        }
    }

    private void setupListeners() {
        btnNext.setOnClickListener(v -> {
            if (saving) return;
            if (currentStep >= 1 && currentStep <= 3) {
                goToNextStep();
            } else if (currentStep == 4) {
                goToNextFromLocation();
            } else if (currentStep == 5) {
                // Ảnh đã lưu ngay khi thêm/xóa/đổi thứ tự; ở đây chỉ kiểm tra rồi PATCH draftStep = 6
                if (photoStep.validateForNext()) goToNextStep();
            } else if (currentStep == STEP_ROOM_TEST) {
                goToPreviewFromRoomTest();
            } else if (currentStep == STEP_PREVIEW) {
                publish();
            } else if (currentStep == STEP_SUCCESS) {
                goToMyPosts();
            } else if (currentStep == 10) {
                currentStep = 8;
                updateStepUI();
                Toast.makeText(this, "Đã lưu trạng thái bài đăng!", Toast.LENGTH_SHORT).show();
            }
        });

        // Bước 1–6: "Quay lại" lưu rồi về bước trước; ✕ lưu rồi thoát.
        // Màn xem trước: nút dưới là "Chỉnh sửa" => về bước 1 (đặc tả bước 7). Các màn cũ giữ điều hướng cũ.
        btnBack.setOnClickListener(v -> {
            if (saving || previewStep.isSubmitting()) return;
            if (isFormFlowStep()) {
                goToPreviousStep();
            } else if (currentStep == STEP_PREVIEW) {
                currentStep = 1;
                updateStepUI();
            } else if (currentStep == STEP_SUCCESS) {
                openPostDetail(); // nút dưới bên trái ở màn đăng thành công là "Xem bài"
            } else {
                handleBackNavigation();
            }
        });
        btnBackIcon.setOnClickListener(v -> {
            if (saving || previewStep.isSubmitting()) return;
            if (isFormFlowStep()) exitFlow();
            else handleBackNavigation();
        });

        if (btnManageStatus != null) {
            btnManageStatus.setOnClickListener(v -> {
                currentStep = 10;
                updateStepUI();
            });
        }

        if (btnEditPost != null) {
            btnEditPost.setOnClickListener(v -> {
                currentStep = 9;
                updateStepUI();
            });
        }

        // Hai nút của màn sửa bài cũ (currentStep 9, layout_edit_post): Xem trước / Đăng
        if (btnEditPreview != null) {
            btnEditPreview.setOnClickListener(v -> {
                currentStep = STEP_PREVIEW;
                updateStepUI();
            });
        }

        if (btnPublishRoom != null) {
            btnPublishRoom.setOnClickListener(v -> {
                currentStep = STEP_SUCCESS;
                updateStepUI();
                Toast.makeText(this, "Đăng phòng thành công!", Toast.LENGTH_SHORT).show();
            });
        }

        if (optStatusHidden != null) {
            optStatusHidden.setOnClickListener(v -> {
                currentStep = 11;
                updateStepUI();
            });
        }

        if (optStatusFound != null) {
            optStatusFound.setOnClickListener(v -> {
                currentStep = 11;
                updateStepUI();
            });
        }

        if (optStatusSearching != null) {
            optStatusSearching.setOnClickListener(v ->
                Toast.makeText(this, "Trạng thái hiện tại: Đang tìm", Toast.LENGTH_SHORT).show()
            );
        }

        if (btnCancelDelete != null) {
            btnCancelDelete.setOnClickListener(v -> {
                currentStep = 10;
                updateStepUI();
            });
        }

        if (btnConfirmDelete != null) {
            btnConfirmDelete.setOnClickListener(v -> {
                currentStep = 12;
                updateStepUI();
                Toast.makeText(this, "Đã xóa bài đăng thành công!", Toast.LENGTH_SHORT).show();
            });
        }

        if (cardUserProfile != null) {
            cardUserProfile.setOnClickListener(v -> {
                currentStep = 15;
                updateStepUI();
            });
        }

        if (menuVerificationSafety != null) {
            menuVerificationSafety.setOnClickListener(v -> {
                currentStep = 16;
                updateStepUI();
            });
        }

        if (menuNotifications != null) {
            menuNotifications.setOnClickListener(v -> {
                currentStep = 14;
                updateStepUI();
            });
        }

        if (menuSettings != null) {
            menuSettings.setOnClickListener(v -> {
                currentStep = 17;
                updateStepUI();
            });
        }

        if (btnLogoutRow != null) {
            btnLogoutRow.setOnClickListener(v ->
                Toast.makeText(this, "Đã đăng xuất tài khoản!", Toast.LENGTH_SHORT).show()
            );
        }

        if (btnLogoutSettings != null) {
            btnLogoutSettings.setOnClickListener(v ->
                Toast.makeText(this, "Đã đăng xuất tài khoản!", Toast.LENGTH_SHORT).show()
            );
        }

        if (btnReadAll != null) {
            btnReadAll.setOnClickListener(v ->
                Toast.makeText(this, "Đã đánh dấu đọc tất cả thông báo!", Toast.LENGTH_SHORT).show()
            );
        }

        if (btnCancelEditProfile != null) {
            btnCancelEditProfile.setOnClickListener(v -> {
                currentStep = 13;
                updateStepUI();
            });
        }

        if (btnSaveProfileChanges != null) {
            btnSaveProfileChanges.setOnClickListener(v -> {
                currentStep = 13;
                updateStepUI();
                Toast.makeText(this, "Lưu thay đổi hồ sơ thành công!", Toast.LENGTH_SHORT).show();
            });
        }

        if (btnReverifyPhone != null) {
            btnReverifyPhone.setOnClickListener(v ->
                Toast.makeText(this, "Gửi yêu cầu xác minh lại số điện thoại!", Toast.LENGTH_SHORT).show()
            );
        }

        if (btnSendEmailCode != null) {
            btnSendEmailCode.setOnClickListener(v ->
                Toast.makeText(this, "Đã gửi mã xác minh đến email!", Toast.LENGTH_SHORT).show()
            );
        }

        if (menuChangePasswordItem != null) {
            menuChangePasswordItem.setOnClickListener(v -> {
                currentStep = 18;
                updateStepUI();
            });
        }

        if (menuNotifSettingsItem != null) {
            menuNotifSettingsItem.setOnClickListener(v -> {
                currentStep = 19;
                updateStepUI();
            });
        }

        if (menuPrivacyAccountItem != null) {
            menuPrivacyAccountItem.setOnClickListener(v -> {
                currentStep = 22;
                updateStepUI();
            });
        }

        if (menuFeedbackItem != null) {
            menuFeedbackItem.setOnClickListener(v -> {
                currentStep = 21;
                updateStepUI();
            });
        }

        if (btnCancelChangePass != null) {
            btnCancelChangePass.setOnClickListener(v -> {
                currentStep = 17;
                updateStepUI();
            });
        }

        if (btnSavePassword != null) {
            btnSavePassword.setOnClickListener(v -> {
                currentStep = 17;
                updateStepUI();
                Toast.makeText(this, "Đổi mật khẩu thành công!", Toast.LENGTH_SHORT).show();
            });
        }

        if (btnDeviceNotifSettings != null) {
            btnDeviceNotifSettings.setOnClickListener(v ->
                Toast.makeText(this, "Mở cài đặt thông báo của thiết bị!", Toast.LENGTH_SHORT).show()
            );
        }

        if (btnLinkSendFeedback != null) {
            btnLinkSendFeedback.setOnClickListener(v -> {
                currentStep = 21;
                updateStepUI();
            });
        }

        if (btnCancelFeedback != null) {
            btnCancelFeedback.setOnClickListener(v -> {
                currentStep = 17;
                updateStepUI();
            });
        }

        if (btnSubmitFeedbackFinal != null) {
            btnSubmitFeedbackFinal.setOnClickListener(v -> {
                currentStep = 17;
                updateStepUI();
                Toast.makeText(this, "Gửi phản hồi thành công!", Toast.LENGTH_SHORT).show();
            });
        }

        if (menuChangePassPrivItem != null) {
            menuChangePassPrivItem.setOnClickListener(v -> {
                currentStep = 18;
                updateStepUI();
            });
        }

        if (btnStayLoggedIn != null) {
            btnStayLoggedIn.setOnClickListener(v -> {
                currentStep = 22;
                updateStepUI();
            });
        }

        if (btnConfirmLogout != null) {
            btnConfirmLogout.setOnClickListener(v ->
                Toast.makeText(this, "Đã đăng xuất tài khoản thành công!", Toast.LENGTH_SHORT).show()
            );
        }
    }

    /**
     * Back ở các màn ngoài bước 1–6 (xem trước, đăng thành công, quản lý, hồ sơ...). Bước 1–6 dùng goToPreviousStep/exitFlow.
     * Xem trước / thành công đánh số 23/24 nên phải chỉ rõ, không dùng currentStep-- (sẽ rơi vào màn hồ sơ 22).
     */
    private void handleBackNavigation() {
        if (saving || previewStep.isSubmitting()) return;
        if (currentStep == STEP_PREVIEW) {
            currentStep = STEP_ROOM_TEST;
            updateStepUI();
            return;
        }
        if (currentStep == STEP_SUCCESS) {
            // Bài đã gửi duyệt: không quay lại màn xem trước (tránh bấm "Đăng phòng" lần nữa)
            goToMyPosts();
            return;
        }
        if (currentStep > 1) {
            if (currentStep == 8) {
                finish();                   // màn "bài của tôi" cũ: không còn màn đăng thành công phía trước
                return;
            } else if (currentStep == 9 || currentStep == 10 || currentStep == 12 || currentStep == 13) {
                currentStep = 8;
            } else if (currentStep == 11) {
                currentStep = 10;
            } else if (currentStep == 14 || currentStep == 15 || currentStep == 16 || currentStep == 17) {
                currentStep = 13;
            } else if (currentStep == 18 || currentStep == 19 || currentStep == 21 || currentStep == 22) {
                currentStep = 17;
            } else {
                currentStep--;
            }
            updateStepUI();
        } else {
            finish();
        }
    }

    // TODO(hỏi A): currentStep 13–22 là các màn hồ sơ/cài đặt thừa (đã có trong ProfileSubscreenActivity). Chưa xóa ở bước này.
    private void updateStepUI() {
        showStepScreen();
        // Bản đồ bước 4 chỉ đặt tâm được khi đang hiện (lúc ẩn trong ViewFlipper MapView có kích thước 0)
        if (currentStep == 4) locationStep.onShown();
        else locationStep.onHidden();
        // Bước 6: tải lại trạng thái bài test mỗi lần hiện (chưa có bài khi đang tải lần đầu thì đợi loadPost)
        if (currentStep == STEP_ROOM_TEST && !loading) roomTestStep.onShown();
        // Xem trước: luôn tải lại từ server. Đăng thành công: chỉ tải khi activity được tạo lại (chưa có thẻ)
        if (currentStep == STEP_PREVIEW && !loading) previewStep.loadPreview();
        if (currentStep == STEP_SUCCESS && !loading && !previewStep.hasSubmittedPost()) previewStep.loadSuccess();
    }

    private void showStepScreen() {
        btnReadAll.setVisibility(View.GONE);
        // Bước 1–5: ✕ "Thoát" + dòng trạng thái lưu; các màn cũ giữ mũi tên quay lại
        boolean formFlow = isFormFlowStep();
        btnBackIcon.setImageResource(formFlow ? R.drawable.ic_close : R.drawable.ic_arrow_back);
        btnBackIcon.setContentDescription(getString(formFlow ? R.string.cd_exit_post_flow : R.string.btn_back));
        tvHeaderSubtitle.setOnClickListener(null);
        tvHeaderSubtitle.setClickable(false);
        if (formFlow) showSaveStatus(saveStatus);
        View bottomNavEdit = findViewById(R.id.bottom_nav_bar_edit);
        if (bottomNavEdit != null) {
            bottomNavEdit.setVisibility(View.GONE);
        }

        if (currentStep == 1) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_create_post);
            progressSection.setVisibility(View.VISIBLE);
            bottomBar.setVisibility(View.VISIBLE);
            showProgress(1);
            btnBack.setVisibility(View.GONE);
            btnBack.setText(R.string.btn_back);
            btnNext.setText(R.string.btn_next);
            viewFlipper.setDisplayedChild(0);
        } else if (currentStep == 2) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_create_post);
            progressSection.setVisibility(View.VISIBLE);
            bottomBar.setVisibility(View.VISIBLE);
            showProgress(2);
            btnBack.setVisibility(View.VISIBLE);
            btnBack.setText(R.string.btn_back);
            btnNext.setText(R.string.btn_next);
            viewFlipper.setDisplayedChild(1);
        } else if (currentStep == 3) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_create_post);
            progressSection.setVisibility(View.VISIBLE);
            bottomBar.setVisibility(View.VISIBLE);
            showProgress(3);
            btnBack.setVisibility(View.VISIBLE);
            btnBack.setText(R.string.btn_back);
            btnNext.setText(R.string.btn_next);
            viewFlipper.setDisplayedChild(2);
        } else if (currentStep == 4) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_create_post);
            progressSection.setVisibility(View.VISIBLE);
            bottomBar.setVisibility(View.VISIBLE);
            showProgress(4);
            btnBack.setVisibility(View.VISIBLE);
            btnBack.setText(R.string.btn_back);
            btnNext.setText(R.string.btn_next);
            viewFlipper.setDisplayedChild(3);
        } else if (currentStep == 5) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_create_post);
            progressSection.setVisibility(View.VISIBLE);
            bottomBar.setVisibility(View.VISIBLE);
            showProgress(5);
            btnBack.setVisibility(View.VISIBLE);
            btnBack.setText(R.string.btn_back);
            btnNext.setText(R.string.btn_next);
            viewFlipper.setDisplayedChild(4);
        } else if (currentStep == STEP_ROOM_TEST) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_create_post);
            progressSection.setVisibility(View.VISIBLE);
            bottomBar.setVisibility(View.VISIBLE);
            showProgress(STEP_ROOM_TEST);
            btnBack.setVisibility(View.VISIBLE);
            btnBack.setText(R.string.btn_back);
            btnNext.setText(R.string.btn_preview);
            // Màn bước 6 nằm cuối ViewFlipper (không lệch số thứ tự các màn cũ)
            viewFlipper.setDisplayedChild(viewFlipper.indexOfChild(findViewById(R.id.layout_step_6)));
        } else if (currentStep == STEP_PREVIEW) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_preview_post);
            tvHeaderSubtitle.setText(R.string.subtitle_preview_post);
            tvHeaderSubtitle.setVisibility(View.VISIBLE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.VISIBLE);
            btnBack.setVisibility(View.VISIBLE);
            btnBack.setText(R.string.btn_edit);
            btnNext.setText(R.string.btn_publish);
            viewFlipper.setDisplayedChild(5);
        } else if (currentStep == STEP_SUCCESS) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_post_success_header);
            tvHeaderSubtitle.setVisibility(View.GONE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.VISIBLE);
            btnBack.setVisibility(View.VISIBLE);
            btnBack.setText(R.string.post_btn_view_post);
            btnNext.setText(R.string.post_btn_back_to_my_posts);
            viewFlipper.setDisplayedChild(6);
        } else if (currentStep == 8) {
            tvHeaderCaption.setVisibility(View.VISIBLE);
            tvHeaderCaption.setText(R.string.caption_posted);
            tvHeaderTitle.setText(R.string.title_my_post_header);
            tvHeaderSubtitle.setVisibility(View.GONE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.GONE);
            viewFlipper.setDisplayedChild(7);
        } else if (currentStep == 9) {
            tvHeaderCaption.setVisibility(View.VISIBLE);
            tvHeaderCaption.setText(R.string.caption_draft_saved);
            tvHeaderTitle.setText(R.string.title_edit_post);
            tvHeaderSubtitle.setVisibility(View.GONE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.GONE);
            if (bottomNavEdit != null) {
                bottomNavEdit.setVisibility(View.VISIBLE);
            }
            viewFlipper.setDisplayedChild(8);
        } else if (currentStep == 10) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_manage_status);
            tvHeaderSubtitle.setVisibility(View.GONE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.VISIBLE);
            btnBack.setVisibility(View.VISIBLE);
            btnBack.setText(R.string.btn_cancel);
            btnNext.setText(R.string.btn_save_status);
            viewFlipper.setDisplayedChild(9);
        } else if (currentStep == 11) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_delete_post_header);
            tvHeaderSubtitle.setVisibility(View.GONE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.GONE);
            viewFlipper.setDisplayedChild(10);
        } else if (currentStep == 12) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_drafts_header);
            tvHeaderSubtitle.setVisibility(View.GONE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.GONE);
            viewFlipper.setDisplayedChild(11);
        } else if (currentStep == 13) {
            tvHeaderCaption.setVisibility(View.VISIBLE);
            tvHeaderCaption.setText(R.string.caption_member_since);
            tvHeaderTitle.setText(R.string.title_my_profile);
            tvHeaderSubtitle.setVisibility(View.GONE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.GONE);
            viewFlipper.setDisplayedChild(12);
        } else if (currentStep == 14) {
            tvHeaderCaption.setVisibility(View.VISIBLE);
            tvHeaderCaption.setText(R.string.caption_inbox);
            tvHeaderTitle.setText(R.string.title_notifications);
            tvHeaderSubtitle.setVisibility(View.GONE);
            btnReadAll.setVisibility(View.VISIBLE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.GONE);
            viewFlipper.setDisplayedChild(13);
        } else if (currentStep == 15) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_edit_profile);
            tvHeaderSubtitle.setVisibility(View.GONE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.GONE);
            viewFlipper.setDisplayedChild(14);
        } else if (currentStep == 16) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_verification_safety);
            tvHeaderSubtitle.setVisibility(View.GONE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.GONE);
            viewFlipper.setDisplayedChild(15);
        } else if (currentStep == 17) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_settings);
            tvHeaderSubtitle.setVisibility(View.GONE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.GONE);
            viewFlipper.setDisplayedChild(16);
        } else if (currentStep == 18) {
            tvHeaderCaption.setVisibility(View.VISIBLE);
            tvHeaderCaption.setText(R.string.caption_account_security);
            tvHeaderTitle.setText(R.string.menu_change_password);
            tvHeaderSubtitle.setVisibility(View.GONE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.GONE);
            viewFlipper.setDisplayedChild(17);
        } else if (currentStep == 19) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_notif_settings_header);
            tvHeaderSubtitle.setVisibility(View.GONE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.GONE);
            viewFlipper.setDisplayedChild(18);
        } else if (currentStep == 21) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_send_feedback_header);
            tvHeaderSubtitle.setVisibility(View.GONE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.GONE);
            viewFlipper.setDisplayedChild(20);
        } else if (currentStep == 22) {
            tvHeaderCaption.setVisibility(View.GONE);
            tvHeaderTitle.setText(R.string.title_privacy_account_header);
            tvHeaderSubtitle.setVisibility(View.GONE);
            progressSection.setVisibility(View.GONE);
            bottomBar.setVisibility(View.GONE);
            viewFlipper.setDisplayedChild(21);
        }
    }
}
