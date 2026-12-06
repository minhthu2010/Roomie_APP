package com.example.roomie.ui.post;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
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

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public class PostFlowActivity extends AppCompatActivity {

    public static final String EXTRA_STEP = "EXTRA_STEP";
    /** Mở lại bản nháp / bài đã có. Không truyền = tạo bài mới (nháp được tạo khi bấm "Tiếp tục" lần đầu). */
    public static final String EXTRA_POST_ID = "EXTRA_POST_ID";

    /** Sửa bài đã gửi duyệt / đã đăng (MyPostDetailActivity mở, kèm EXTRA_POST_ID): không gửi duyệt như bài nháp. */
    public static final String EXTRA_EDIT_MODE = "EXTRA_EDIT_MODE";
    /** Dùng cùng EXTRA_EDIT_MODE: chỉ sửa bước EXTRA_STEP (vị trí hoặc ảnh), lưu xong là đóng. */
    public static final String EXTRA_SINGLE_STEP = "EXTRA_SINGLE_STEP";
    /** Kết quả của chế độ sửa: true nếu có thay đổi làm bài đã duyệt phải duyệt lại. */
    public static final String RESULT_REQUIRES_REAPPROVAL = "RESULT_REQUIRES_REAPPROVAL";

    private static final int TOTAL_STEPS = 6;
    /** currentStep 1–6 trùng với draftStep; 7, 8 là xem trước và đăng thành công. */
    private static final int STEP_BASIC_INFO = 1;
    private static final int STEP_PRICE = 2;
    private static final int STEP_ROOMMATE = 3;
    public static final int STEP_LOCATION = 4;
    public static final int STEP_PHOTOS = 5;
    private static final int STEP_ROOM_TEST = 6;
    private static final int STEP_PREVIEW = 7;
    private static final int STEP_SUCCESS = 8;

    private static final String STATE_POST_ID = "state_post_id";
    private static final String STATE_STEP = "state_step";
    private static final String STATE_REAPPROVAL = "state_reapproval";

    private int currentStep = STEP_BASIC_INFO;
    private boolean editMode;
    private boolean singleStep;
    private boolean rejectedPost;       // chế độ sửa: bài bị từ chối, nút cuối là "Gửi duyệt lại"
    private boolean requiresReapproval; // trả về cho MyPostDetailActivity để báo một lần khi sửa xong
    /** Activity được tạo lại (Don't keep activities / hệ thống thu hồi): giữ bước đang mở, không nhảy theo draftStep. */
    private boolean restored;
    /** Bài test xong (RESULT_OK) trong lúc bài còn đang tải lại: tải xong thì sang màn xem trước. */
    private boolean previewAfterLoad;

    private PostsApi postsApi;
    private PostForm form;
    private LocationStep locationStep;
    private PhotoStep photoStep;
    private VideoStep videoStep; // B6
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
    private TextView tvHeaderTitle;
    private TextView tvHeaderSubtitle;
    private LinearLayout progressSection;
    private LinearLayout bottomBar;
    private TextView tvStepTitle;
    private TextView tvStepPercent;
    private ProgressBar progressBar;
    private AppCompatButton btnBack;
    private AppCompatButton btnNext;
    private ImageButton btnBackIcon;
    private AppCompatButton btnSaveDraft;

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

        editMode = getIntent().getBooleanExtra(EXTRA_EDIT_MODE, false);
        singleStep = editMode && getIntent().getBooleanExtra(EXTRA_SINGLE_STEP, false);
        if (savedInstanceState != null && savedInstanceState.containsKey(STATE_STEP)) {
            // Tạo lại sau khi bị hủy (VD đang làm bài test với "Don't keep activities"): đúng bài, đúng màn
            restored = true;
            postId = savedInstanceState.getString(STATE_POST_ID);
            currentStep = savedInstanceState.getInt(STATE_STEP, 1);
            requiresReapproval = savedInstanceState.getBoolean(STATE_REAPPROVAL, false);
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
        photoStep = new PhotoStep(this, postsApi, () -> postId, () -> requiresReapproval = true);
        videoStep = new VideoStep(this, postsApi, () -> postId, () -> requiresReapproval = true);
        roomTestStep = new RoomTestStep(this, () -> postId, this::onRoomTestCompleted);
        previewStep = new PreviewStep(this, postsApi, () -> postId, this::jumpToStep);
        form = new PostForm(this, locationStep);
        // Đổi loại bài ở bước 1: thanh tiến độ đổi giữa "x/6" và "x/5"
        form.setOnKindChanged(() -> {
            if (isFormFlowStep()) showProgress(currentStep);
        });
        // "Làm sau" chỉ có ở bản nháp
        if (!editMode) roomTestStep.setOnLater(() -> {
            if (!saving) goToPreview(0);
        });
        rememberSavedState(); // bài mới: form trống là mốc, chưa gõ gì thì không tạo nháp
        setupListeners();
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
        outState.putBoolean(STATE_REAPPROVAL, requiresReapproval);
    }

    /** Chế độ sửa: mọi đường thoát đều báo cho MyPostDetailActivity biết bài có phải duyệt lại không. */
    @Override
    public void finish() {
        if (editMode) {
            setResult(RESULT_OK, new Intent().putExtra(RESULT_REQUIRES_REAPPROVAL, requiresReapproval));
        }
        super.finish();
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
        videoStep.onDestroy();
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
                rejectedPost = "rejected".equals(data.moderationStatus);
                form.fill(data);
                photoStep.fill(data.images);
                videoStep.fill(data.videos);
                rememberSavedState();
                String at = formatSavedAt(data.updatedAt);
                if (at != null) {
                    savedAtText = at;
                    saveStatus = SaveStatus.SAVED;
                }
                // Mở không kèm bước: vào đúng bước đang soạn (tạo lại sau khi bị hủy thì giữ màn đang mở)
                if (!restored && !getIntent().hasExtra(EXTRA_STEP)) {
                    currentStep = Math.max(1, Math.min(savedDraftStep, lastFormStep()));
                } else if (currentStep > lastFormStep() && currentStep <= STEP_ROOM_TEST) {
                    currentStep = lastFormStep(); // bài chủ nhà không có bước 6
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
        // draftStep chỉ có nghĩa với bản nháp
        boolean advance = !editMode && targetDraftStep > savedDraftStep;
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
        if (data != null && Boolean.TRUE.equals(data.requiresReapproval)) requiresReapproval = true;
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

    /**
     * "Tiếp tục" ở bước 1–5: lưu (kèm draftStep = bước kế tiếp) rồi sang bước sau.
     * Bước còn thiếu trường bắt buộc thì chỉ nhắc rồi vẫn đi tiếp (server bắt đủ khi gửi duyệt).
     */
    private void goToNextStep() {
        final int step = currentStep;
        final List<String> missing = missingInStep(step);
        save(step + 1, new SaveListener() {
            @Override
            public void onSaved() {
                if (singleStep) {
                    finish(); // chỉ sửa một bước: lưu xong quay về màn quản lý bài
                    return;
                }
                remindMissing(missing);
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
     * "Tiếp tục" ở bước 4: chỉ chặn ghim ngoài Việt Nam; thiếu tỉnh/phường/số nhà/ghim thì goToNextStep nhắc
     * rồi vẫn đi tiếp. Ghim cách tâm phường hơn 5 km (xã: 15 km) thì hỏi lại (server không có ranh giới phường nên chỉ
     * kiểm tra ở app). Rồi lưu với draftStep = 5.
     */
    private void goToNextFromLocation() {
        // Bài đã gửi duyệt / đã đăng: vẫn bắt đủ địa chỉ như trước
        if (!(editMode ? locationStep.validateRequired() : locationStep.validateForNext())) return;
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

    /** "Xem trước" ở bước 6: chưa làm xong bài test thì nhắc rồi vẫn sang màn xem trước. */
    private void goToPreviewFromRoomTest() {
        goToPreview(STEP_ROOM_TEST);
    }

    /** HabitQuizActivity trả RESULT_OK (phòng đã làm đủ bài test): lưu rồi sang màn xem trước. */
    private void onRoomTestCompleted() {
        if (editMode) { // sửa bài: ở lại bước 6 (đang tải lại bài thì loadPost sẽ tải trạng thái bài test)
            if (!loading) roomTestStep.onShown();
            return;
        }
        if (loading) {
            // Activity vừa được tạo lại và bài còn đang tải: tải xong mới sang xem trước
            previewAfterLoad = true;
            return;
        }
        goToPreview(0);
    }

    /**
     * Lưu thay đổi bước 1–4 còn lại rồi mở màn xem trước, với draftStep = 6 (bài chủ nhà đi thẳng từ bước 5).
     * remindStep: nhắc thiếu sót của bước này (6: bài test, 5: ảnh của bài chủ nhà); 0 = không nhắc
     * ("Làm sau" và làm xong bài test).
     */
    private void goToPreview(int remindStep) {
        final List<String> missing = remindStep > 0 ? missingInStep(remindStep) : new ArrayList<>();
        save(STEP_ROOM_TEST, new SaveListener() {
            @Override
            public void onSaved() {
                remindMissing(missing);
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
                        if (editMode) {
                            Toast.makeText(PostFlowActivity.this, R.string.post_submit_success, Toast.LENGTH_SHORT).show();
                            finish();
                            return;
                        }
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

    /** Nút cuối khi sửa bài: bài bị từ chối thì gửi duyệt lại, bài khác chỉ lưu rồi đóng. */
    private void finishEdit() {
        if (rejectedPost) {
            // Bài chủ nhà không có bài test
            if (form.isLandlord() || roomTestStep.canContinue()) publish();
        } else {
            saveAndExit();
        }
    }

    private void lockForSubmit(boolean locked) {
        btnNext.setEnabled(!locked);
        btnNext.setAlpha(locked ? 0.6f : 1f);
        btnBack.setEnabled(!locked);
        btnBackIcon.setEnabled(!locked);
        btnSaveDraft.setEnabled(!locked);
    }

    // ---------- Còn thiếu: nhắc khi đi tiếp ----------

    /** Trường bắt buộc còn thiếu của một bước (dựa trên dữ liệu form đang có), cùng 11 điều kiện với submitPost. */
    private List<String> missingInStep(int step) {
        if (form == null) return new ArrayList<>();
        switch (step) {
            case STEP_BASIC_INFO:
            case STEP_PRICE:
            case STEP_ROOMMATE:
                return form.missing(step);
            case STEP_LOCATION:
                return locationStep.missing();
            case STEP_PHOTOS: {
                List<String> out = new ArrayList<>();
                if (photoStep.isMissing()) out.add(getString(R.string.post_missing_photo));
                return out;
            }
            case STEP_ROOM_TEST: {
                List<String> out = new ArrayList<>();
                // Bài chủ nhà không có bài test
                if (!form.isLandlord() && roomTestStep.isMissing()) out.add(getString(R.string.post_missing_room_test));
                return out;
            }
            default:
                return new ArrayList<>();
        }
    }

    /** "Còn thiếu: ... Bạn có thể bổ sung trước khi đăng." (không có gì thiếu thì im lặng). */
    private void remindMissing(List<String> missing) {
        if (missing.isEmpty()) return;
        AppNotificationHelper.showInfo(this,
                getString(R.string.post_missing_reminder, PostFormat.joinMissing(missing)));
    }

    /** Bấm một dòng trong dialog thiếu sót: nhảy tới bước cần bổ sung. */
    private void jumpToStep(int step) {
        if (step < 1 || step > TOTAL_STEPS) return;
        currentStep = Math.min(step, lastFormStep()); // bài chủ nhà không có bước 6
        updateStepUI();
    }

    /** Bước cuối của form: 5 với bài chủ nhà (bỏ bài test), 6 với bài người ở ghép. */
    private int lastFormStep() {
        return form != null && form.isLandlord() ? STEP_PHOTOS : STEP_ROOM_TEST;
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
     * Còn ảnh / video đang tải / tải lỗi thì hỏi trước; mở lại bản nháp sẽ hiện đúng ảnh, video server đang có.
     */
    private void exitFlow() {
        if (photoStep.hasUnsaved() || videoStep.hasUnsaved()) {
            new AlertDialog.Builder(this)
                    .setTitle(photoStep.hasUnsaved() ? R.string.post_photo_exit_title : R.string.post_video_exit_title)
                    .setNegativeButton(R.string.post_exit_stay, null)
                    .setPositiveButton(R.string.post_photo_exit_confirm, (d, w) -> exitAfterPhotos())
                    .show();
            return;
        }
        exitAfterPhotos();
    }

    /** Bản nháp tự lưu khi thoát. Bài đã gửi thì hỏi: lưu có thể khiến bài tạm ẩn để duyệt lại. */
    private void exitAfterPhotos() {
        if (!editMode) {
            saveAndExit();
            return;
        }
        Changes changes = collectChanges();
        if (changes != null && changes.diff.size() == 0) {
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.post_edit_exit_title)
                .setNeutralButton(R.string.post_exit_stay, null)
                .setNegativeButton(R.string.post_exit_discard, (d, w) -> finish())
                .setPositiveButton(R.string.btn_save_changes, (d, w) -> saveAndExit())
                .show();
    }

    private void saveAndExit() {
        if (saving) return;
        save(0, new SaveListener() {
            @Override
            public void onSaved() {
                // Bài mới chưa nhập gì thì không có nháp nào để báo
                if (postId != null && !editMode) {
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
        if (currentStep == STEP_BASIC_INFO || singleStep) exitFlow();
        else if (isFormFlowStep()) goToPreviousStep();
        else handleBackNavigation();
    }

    /** Bước 1–6 (bài chủ nhà 1–5) của luồng đăng bài: ✕ lưu rồi thoát, "Quay lại" lưu rồi về bước trước, có dòng trạng thái lưu. */
    private boolean isFormFlowStep() {
        return currentStep >= 1 && currentStep <= lastFormStep();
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
                tvHeaderSubtitle.setText(editMode ? R.string.post_edit_subtitle : R.string.auto_save_draft);
        }
    }

    /** updatedAt (ISO UTC) => "HH:mm" nếu là hôm nay, ngược lại "dd/MM HH:mm". */
    @Nullable
    private static String formatSavedAt(@Nullable String iso) {
        Date date = PostFormat.parseIso(iso);
        if (date == null) return null;
        boolean today = android.text.format.DateUtils.isToday(date.getTime());
        return new SimpleDateFormat(today ? "HH:mm" : "dd/MM HH:mm", Locale.getDefault()).format(date);
    }

    /** Khóa các nút điều hướng khi đang gọi API để tránh bấm hai lần */
    private void setSaving(boolean value) {
        saving = value;
        btnNext.setEnabled(!value);
        btnNext.setAlpha(value ? 0.6f : 1f);
        btnBack.setEnabled(!value);
        btnBackIcon.setEnabled(!value);
        btnSaveDraft.setEnabled(!value);
    }

    /** Thanh tiến độ "BƯỚC x/6" (bài chủ nhà "BƯỚC x/5") */
    private void showProgress(int step) {
        int total = lastFormStep();
        int percent = Math.round(step * 100f / total);
        tvStepTitle.setText(getString(R.string.post_step_progress, step, total));
        tvStepPercent.setText(getString(R.string.post_step_percent, percent));
        progressBar.setProgress(percent);
    }

    private void initViews() {
        viewFlipper = findViewById(R.id.view_flipper);
        tvHeaderTitle = findViewById(R.id.tv_header_title);
        tvHeaderSubtitle = findViewById(R.id.tv_header_subtitle);
        progressSection = findViewById(R.id.progress_section);
        bottomBar = findViewById(R.id.bottom_bar);
        tvStepTitle = findViewById(R.id.tv_step_title);
        tvStepPercent = findViewById(R.id.tv_step_percent);
        progressBar = findViewById(R.id.progress_bar);
        btnBack = findViewById(R.id.btn_back);
        btnNext = findViewById(R.id.btn_next);
        btnBackIcon = findViewById(R.id.btn_back_icon);
        btnSaveDraft = findViewById(R.id.btn_save_draft);
    }

    private void setupListeners() {
        btnNext.setOnClickListener(v -> {
            if (saving || previewStep.isSubmitting()) return;
            switch (currentStep) {
                case STEP_BASIC_INFO:
                case STEP_PRICE:
                case STEP_ROOMMATE:
                    goToNextStep();
                    break;
                case STEP_LOCATION:
                    goToNextFromLocation();
                    break;
                case STEP_PHOTOS:
                    // Ảnh đã lưu ngay khi thêm/xóa/đổi thứ tự; ở đây chỉ kiểm tra rồi PATCH draftStep = 6
                    if (!photoStep.validateForNext()) break;
                    if (!videoStep.validateForNext()) break; // B6: video không bắt buộc, chỉ chặn khi đang xử lý
                    if (editMode && photoStep.isMissing()) {
                        // Bài đã gửi duyệt / đã đăng: vẫn cần ít nhất 1 ảnh như trước
                        AppNotificationHelper.showError(this, getString(R.string.post_photo_required));
                        break;
                    }
                    if (singleStep || !form.isLandlord()) {
                        goToNextStep();
                    } else if (editMode) {
                        finishEdit();            // bài chủ nhà: bước 5 là bước cuối
                    } else {
                        goToPreview(STEP_PHOTOS); // bài chủ nhà bỏ bước 6, sang thẳng xem trước
                    }
                    break;
                case STEP_ROOM_TEST:
                    if (editMode) finishEdit();
                    else goToPreviewFromRoomTest();
                    break;
                case STEP_PREVIEW:
                    publish();
                    break;
                case STEP_SUCCESS:
                    goToMyPosts();
                    break;
            }
        });

        // Bước 1–6: "Quay lại" lưu rồi về bước trước; ✕ lưu rồi thoát.
        // Màn xem trước: nút dưới là "Chỉnh sửa" => về bước 1 (đặc tả bước 7).
        btnBack.setOnClickListener(v -> {
            if (saving || previewStep.isSubmitting()) return;
            if (isFormFlowStep()) {
                goToPreviousStep();
            } else if (currentStep == STEP_PREVIEW) {
                currentStep = STEP_BASIC_INFO;
                updateStepUI();
            } else {
                openPostDetail(); // nút dưới bên trái ở màn đăng thành công là "Xem bài"
            }
        });
        btnBackIcon.setOnClickListener(v -> {
            if (saving || previewStep.isSubmitting()) return;
            if (isFormFlowStep()) exitFlow();
            else handleBackNavigation();
        });
        // "Lưu nháp": giống ✕ (lưu rồi về màn đã mở luồng: Bản nháp / Bài của tôi), chỉ có nút rõ ràng hơn
        btnSaveDraft.setOnClickListener(v -> {
            if (saving || previewStep.isSubmitting() || !isFormFlowStep()) return;
            exitFlow();
        });
    }

    /** Back ở màn xem trước / đăng thành công. Bước 1–6 dùng goToPreviousStep/exitFlow. */
    private void handleBackNavigation() {
        if (saving || previewStep.isSubmitting()) return;
        if (currentStep == STEP_PREVIEW) {
            currentStep = lastFormStep();
            updateStepUI();
        } else {
            // Bài đã gửi duyệt: không quay lại màn xem trước (tránh bấm "Đăng phòng" lần nữa)
            goToMyPosts();
        }
    }

    private void updateStepUI() {
        showStepScreen();
        // Bản đồ bước 4 chỉ đặt tâm được khi đang hiện (lúc ẩn trong ViewFlipper MapView có kích thước 0)
        if (currentStep == STEP_LOCATION) locationStep.onShown();
        else locationStep.onHidden();
        // Bước 6: tải lại trạng thái bài test mỗi lần hiện (chưa có bài khi đang tải lần đầu thì đợi loadPost)
        if (currentStep == STEP_ROOM_TEST && !loading) roomTestStep.onShown();
        // Xem trước: luôn tải lại từ server. Đăng thành công: chỉ tải khi activity được tạo lại (chưa có thẻ)
        if (currentStep == STEP_PREVIEW && !loading) previewStep.loadPreview();
        if (currentStep == STEP_SUCCESS && !loading && !previewStep.hasSubmittedPost()) previewStep.loadSuccess();
    }

    private void showStepScreen() {
        // Bước 1–6: ✕ "Thoát" + dòng trạng thái lưu; xem trước / thành công dùng mũi tên quay lại
        boolean formFlow = isFormFlowStep();
        btnBackIcon.setImageResource(formFlow ? R.drawable.ic_close : R.drawable.ic_arrow_back);
        btnBackIcon.setContentDescription(getString(formFlow ? R.string.cd_exit_post_flow : R.string.btn_back));
        tvHeaderSubtitle.setOnClickListener(null);
        tvHeaderSubtitle.setClickable(false);
        bottomBar.setVisibility(View.VISIBLE);
        progressSection.setVisibility(formFlow && !singleStep ? View.VISIBLE : View.GONE);
        btnSaveDraft.setVisibility(formFlow && !editMode ? View.VISIBLE : View.GONE);

        if (formFlow) {
            showSaveStatus(saveStatus);
            tvHeaderTitle.setText(editMode ? R.string.title_edit_post : R.string.title_create_post);
            showProgress(currentStep);
            btnBack.setVisibility(currentStep == STEP_BASIC_INFO || singleStep ? View.GONE : View.VISIBLE);
            btnBack.setText(R.string.btn_back);
            btnNext.setText(nextButtonText());
        } else if (currentStep == STEP_PREVIEW) {
            tvHeaderTitle.setText(R.string.title_preview_post);
            tvHeaderSubtitle.setText(R.string.subtitle_preview_post);
            tvHeaderSubtitle.setVisibility(View.VISIBLE);
            btnBack.setVisibility(View.VISIBLE);
            btnBack.setText(R.string.btn_edit);
            btnNext.setText(R.string.btn_publish);
        } else {
            tvHeaderTitle.setText(R.string.title_post_success_header);
            tvHeaderSubtitle.setVisibility(View.GONE);
            btnBack.setVisibility(View.VISIBLE);
            btnBack.setText(R.string.post_btn_view_post);
            btnNext.setText(R.string.post_btn_back_to_my_posts);
        }
        viewFlipper.setDisplayedChild(viewFlipper.indexOfChild(findViewById(screenId(currentStep))));
    }

    private int nextButtonText() {
        if (singleStep) return R.string.post_edit_done;
        if (currentStep != lastFormStep()) return R.string.btn_next;
        if (!editMode) return R.string.btn_preview;
        return rejectedPost ? R.string.my_post_resubmit : R.string.post_edit_done;
    }

    private static int screenId(int step) {
        switch (step) {
            case STEP_PRICE: return R.id.layout_step_2;
            case STEP_ROOMMATE: return R.id.layout_step_3;
            case STEP_LOCATION: return R.id.layout_step_4;
            case STEP_PHOTOS: return R.id.layout_step_5;
            case STEP_ROOM_TEST: return R.id.layout_step_6;
            case STEP_PREVIEW: return R.id.layout_preview;
            case STEP_SUCCESS: return R.id.layout_success;
            default: return R.id.layout_step_1;
        }
    }
}
