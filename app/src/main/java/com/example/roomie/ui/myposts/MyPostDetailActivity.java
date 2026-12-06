package com.example.roomie.ui.myposts;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ViewFlipper;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.roomie.R;
import com.example.roomie.common.Occupations;
import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.common.ImageLoader;
import com.example.roomie.common.PriceLineView;
import com.example.roomie.data.posts.PostModels;
import com.example.roomie.data.posts.PostsApi;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiClient;
import com.example.roomie.ui.post.PostFlowActivity;
import com.example.roomie.ui.post.PostFormat;
import com.example.roomie.ui.post.PreviewStep;
import com.example.roomie.ui.media.VideoThumbs;
import com.example.roomie.ui.review.DanhGiaPhongActivity;
import com.example.roomie.ui.review.ReviewFormat;
import com.example.roomie.ui.room.ChiTietPhongActivity;
import com.example.roomie.ui.room.ThuVienAnhPhongActivity;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Quản lý một bài đã gửi duyệt / đã đăng: chi tiết, sửa nhanh, trạng thái, xóa.
 * Địa chỉ, ảnh và các mục còn lại sửa bằng {@link PostFlowActivity} (EXTRA_EDIT_MODE).
 */
public class MyPostDetailActivity extends AppCompatActivity {

    public static final String EXTRA_POST_ID = "EXTRA_POST_ID";
    /** Mở thẳng một màn (SCREEN_*); mặc định là chi tiết. */
    public static final String EXTRA_SCREEN = "EXTRA_SCREEN";

    /** Trùng vị trí trong ViewFlipper của activity_my_post_detail. */
    public static final int SCREEN_DETAIL = 0;
    public static final int SCREEN_EDIT = 1;
    public static final int SCREEN_STATUS = 2;
    public static final int SCREEN_DELETE = 3;
    private static final int[] TITLES = {R.string.title_my_post_header, R.string.title_edit_post,
            R.string.title_manage_status, R.string.title_delete_post_header};

    private static final String STATE_SCREEN = "state_screen";
    private static final String STATE_REAPPROVAL = "state_reapproval";
    private static final long MAX_MONEY = 1_000_000_000L;

    private PostsApi api;
    private String postId;
    @Nullable private PostModels.MyPost post;
    private int screen = SCREEN_DETAIL;
    /** Đã vào màn đầu tiên (show): trước đó screen chưa phải màn thật, vd. mở thẳng Chỉnh sửa còn đang hỏi xác nhận. */
    private boolean screenShown;
    /** Màn cần mở sau khi tải xong lần đầu. */
    private int firstScreen;
    /** Màn mở thẳng từ danh sách: back ở đó thì về danh sách. */
    private int rootScreen;
    private boolean busy;
    private int loadNo;
    /** Đã có thay đổi phải duyệt lại nhưng chưa báo (báo một lần khi sửa xong). */
    private boolean reapprovalPending;
    private boolean returnToDetail; // vừa mở "Sửa đầy đủ": sửa xong thì về màn chi tiết

    private ViewFlipper flipper;
    private View progress;
    private View tvRetry;
    private EditText etTitle;
    private EditText etDescription;
    private EditText etPrice;
    private EditText etArea;
    private ActivityResultLauncher<Intent> flowLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_my_post_detail);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_root), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        postId = getIntent().getStringExtra(EXTRA_POST_ID);
        if (postId == null) {
            finish();
            return;
        }
        rootScreen = getIntent().getIntExtra(EXTRA_SCREEN, SCREEN_DETAIL);
        firstScreen = rootScreen;
        if (savedInstanceState != null) {
            firstScreen = savedInstanceState.getInt(STATE_SCREEN, rootScreen);
            reapprovalPending = savedInstanceState.getBoolean(STATE_REAPPROVAL, false);
        }

        api = ApiClient.create(this, PostsApi.class);
        flowLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(), this::onFlowResult);
        flipper = findViewById(R.id.flipper_my_post);
        progress = findViewById(R.id.progress_my_post);
        tvRetry = findViewById(R.id.tv_my_post_retry);
        etTitle = findViewById(R.id.et_edit_post_title);
        etDescription = findViewById(R.id.et_edit_description);
        etPrice = findViewById(R.id.et_edit_price);
        etArea = findViewById(R.id.et_edit_area);

        setupListeners();
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                goBack();
            }
        });
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_SCREEN, post == null ? firstScreen : screen);
        outState.putBoolean(STATE_REAPPROVAL, reapprovalPending);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (postId != null && !busy) load();
    }

    // ---------- Tải và hiển thị ----------

    private void load() {
        final int myLoad = ++loadNo;
        tvRetry.setVisibility(View.GONE);
        if (post == null) progress.setVisibility(View.VISIBLE);
        api.getMyPost(postId).enqueue(new ApiCallback<PostModels.MyPost>(this) {
            @Override
            public void onSuccess(PostModels.MyPost data) {
                if (myLoad != loadNo || data == null) return;
                progress.setVisibility(View.GONE);
                boolean first = post == null;
                bind(data);
                loadPriceHistory(myLoad);
                if (!first) return;
                flipper.setVisibility(View.VISIBLE);
                if (firstScreen == SCREEN_EDIT) openEdit();
                else show(firstScreen);
            }

            @Override
            public void onError(String message) {
                if (myLoad != loadNo) return;
                progress.setVisibility(View.GONE);
                if (getHttpStatus() == 404) {
                    Toast.makeText(MyPostDetailActivity.this, R.string.my_post_not_found, Toast.LENGTH_SHORT).show();
                    finish();
                    return;
                }
                tvRetry.setVisibility(View.VISIBLE);
                AppNotificationHelper.showError(MyPostDetailActivity.this, message);
            }
        });
    }

    // ---------- B4: Giá 12 tháng qua ----------

    private static final int PRICE_HISTORY_MONTHS = 12;

    /** Lỗi hoặc chưa đủ 2 mốc thì ẩn thẻ, không báo lỗi (chỉ là thông tin thêm). */
    private void loadPriceHistory(int myLoad) {
        api.getMyPriceHistory(postId, PRICE_HISTORY_MONTHS).enqueue(new Callback<PostModels.PriceHistory>() {
            @Override
            public void onResponse(@NonNull Call<PostModels.PriceHistory> call,
                                   @NonNull Response<PostModels.PriceHistory> response) {
                if (isFinishing() || isDestroyed() || myLoad != loadNo) return;
                bindPriceHistory(response.isSuccessful() ? response.body() : null);
            }

            @Override
            public void onFailure(@NonNull Call<PostModels.PriceHistory> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed() || myLoad != loadNo) return;
                bindPriceHistory(null);
            }
        });
    }

    private void bindPriceHistory(@Nullable PostModels.PriceHistory history) {
        View card = findViewById(R.id.card_price_history);
        List<PostModels.PricePoint> points = history == null ? null : history.data;
        if (points == null || points.size() < 2) {
            card.setVisibility(View.GONE);
            return;
        }
        card.setVisibility(View.VISIBLE);

        // Tóm tắt: giá hiện tại (mốc cuối) so với mốc đầu trong khoảng
        PostModels.PricePoint first = points.get(0);
        String since = PostFormat.vnMonth(first.effectiveFrom);
        String direction = history.meta != null ? history.meta.direction : null;
        Double percent = history.meta != null ? history.meta.changePercent : null;
        TextView tvSummary = findViewById(R.id.tv_price_history_summary);
        if ("up".equals(direction) || "down".equals(direction)) {
            boolean up = "up".equals(direction);
            String pct = percent == null ? "" : PostFormat.formatPercent(percent);
            tvSummary.setText(getString(up ? R.string.price_history_up : R.string.price_history_down, pct, since));
            tvSummary.setTextColor(ContextCompat.getColor(this,
                    up ? R.color.maroon_primary : R.color.roomie_text_dark_green));
        } else {
            tvSummary.setText(getString(R.string.price_history_same, since));
            tvSummary.setTextColor(ContextCompat.getColor(this, R.color.roomie_text_secondary));
        }

        long[] prices = new long[points.size()];
        for (int i = 0; i < prices.length; i++) prices[i] = points.get(i).monthlyRent;
        ((PriceLineView) findViewById(R.id.price_line)).setPrices(prices);

        // Danh sách mốc, mới nhất lên đầu, kèm mũi tên so với mốc trước
        LinearLayout list = findViewById(R.id.layout_price_points);
        list.removeAllViews();
        for (int i = points.size() - 1; i >= 0; i--) {
            PostModels.PricePoint p = points.get(i);
            int trend = i == 0 ? 0 : PostFormat.priceTrend(points.get(i - 1).monthlyRent, p.monthlyRent);
            String text = getString(R.string.price_history_row, PostFormat.vnDay(p.effectiveFrom),
                    MyPostUi.price(this, p.monthlyRent));
            if (trend != 0) text += trend > 0 ? "  ↑" : "  ↓";
            TextView row = new TextView(this);
            row.setText(text);
            row.setTextSize(13);
            row.setPadding(0, dp(3), 0, dp(3));
            row.setTextColor(ContextCompat.getColor(this, trend > 0 ? R.color.maroon_primary
                    : trend < 0 ? R.color.roomie_text_dark_green : R.color.roomie_text_secondary));
            list.addView(row);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void bind(PostModels.MyPost data) {
        // Đang sửa dở mà màn được tải lại (chuyển app rồi quay lại): giữ chữ người dùng đang gõ
        boolean keepForm = post != null && screen == SCREEN_EDIT && isEditDirty();
        post = data;
        bindDetail(data);
        bindStatus(data);
        bindSummary(data, R.id.iv_status_summary_thumb, R.id.tv_status_summary_title,
                R.id.tv_status_summary_address, R.id.tv_status_summary_price);
        bindSummary(data, R.id.iv_del_thumb, R.id.tv_delete_summary_title,
                R.id.tv_delete_summary_address, R.id.tv_delete_summary_price);
        if (!keepForm) fillEditForm(data);
        bindEditReadOnly(data);
    }

    private void bindDetail(PostModels.MyPost p) {
        ImageLoader.load(findViewById(R.id.iv_my_post_hero), coverUrl(p), R.drawable.bg_sample_room);
        int photoCount = p.images == null ? 0 : p.images.size();
        setVisible(R.id.tv_my_post_photo_count, photoCount > 0);
        setText(R.id.tv_my_post_photo_count, getString(R.string.detail_photo_count, 1, photoCount));
        findViewById(R.id.iv_my_post_hero).setOnClickListener(photoCount > 0 ? v -> openGallery(0) : null);
        findViewById(R.id.iv_my_post_hero).setClickable(photoCount > 0);
        setText(R.id.tv_status_pill, getString(MyPostUi.statusLabel(p.moderationStatus, p.listingStatus, p.isExpired)));
        setText(R.id.tv_my_post_interested, getString(R.string.my_post_interested, p.interestedCount));
        setVisible(R.id.tv_my_post_kind, PostFormat.isLandlord(p.postKind));
        bindRating(p);
        setText(R.id.tv_my_post_detail_title, MyPostUi.orElse(this, p.title, R.string.post_preview_no_title));
        setText(R.id.tv_my_post_detail_price, MyPostUi.price(this, p.monthlyRent));
        setText(R.id.tv_my_post_detail_address, MyPostUi.orElse(this, p.addressText, R.string.post_preview_no_address));
        setText(R.id.tv_my_post_detail_date, p.firstPublishedAt != null
                ? getString(R.string.my_post_published_on, PostFormat.dayOf(p.firstPublishedAt))
                : getString(R.string.my_post_created_on, PostFormat.dayOf(p.createdAt)));
        setText(R.id.tv_my_post_detail_description,
                MyPostUi.orElse(this, p.description, R.string.post_preview_no_description));
        VideoThumbs.bind(this, findViewById(R.id.ll_my_post_videos), findViewById(R.id.layout_my_post_videos),
                p.videos); // B6
        String occupations = Occupations.join(this, Occupations.fromApi(p.preferredOccupations, p.preferredOccupation));
        TextView tvOccupations = findViewById(R.id.tv_my_post_detail_occupations);
        tvOccupations.setText(getString(R.string.my_post_occupations, occupations));
        tvOccupations.setVisibility(occupations.isEmpty() ? View.GONE : View.VISIBLE);

        boolean approved = MyPostUi.APPROVED.equals(p.moderationStatus);
        boolean rejected = MyPostUi.REJECTED.equals(p.moderationStatus);
        int noticeTitle;
        String notice;
        if (rejected) {
            noticeTitle = R.string.my_post_notice_rejected_title;
            notice = getString(R.string.my_post_notice_rejected_sub, p.rejectionReason);
        } else if (!approved) {
            noticeTitle = R.string.my_post_notice_pending_title;
            notice = getString(R.string.my_post_notice_pending_sub);
        } else if (p.isExpired) {
            noticeTitle = R.string.my_post_notice_expired_title;
            notice = getString(R.string.my_post_notice_expired_sub, PostFormat.dayOf(p.expiresAt));
        } else {
            noticeTitle = R.string.notice_my_post_title;
            notice = p.expiresAt != null
                    ? getString(R.string.my_post_notice_active_sub, PostFormat.dayOf(p.expiresAt))
                    : getString(R.string.notice_my_post_sub);
        }
        setText(R.id.tv_notice_title, getString(noticeTitle));
        setText(R.id.tv_notice_sub, notice);

        setVisible(R.id.btn_resubmit_post, rejected);
        setVisible(R.id.btn_renew_post, p.canRenew);
        // Hết hạn: server không cho về "Đang tìm" (409) nên chỉ còn Gia hạn
        setVisible(R.id.btn_manage_status, approved && !p.isExpired);
        updatePreviewButton();
    }

    /** Icon "Xem như người thuê" trên thanh tiêu đề: chỉ ở màn chi tiết (mọi bài, kể cả chưa duyệt: chủ bài xem được). */
    private void updatePreviewButton() {
        setVisible(R.id.btn_preview_post, screenShown && screen == SCREEN_DETAIL && post != null);
    }

    /** B5: "★ 4,5 (12 đánh giá)" hoặc "Chưa có đánh giá"; chỉ với bài đã duyệt. */
    private void bindRating(PostModels.MyPost p) {
        TextView chip = findViewById(R.id.tv_my_post_rating);
        boolean approved = MyPostUi.APPROVED.equals(p.moderationStatus);
        chip.setVisibility(approved ? View.VISIBLE : View.GONE);
        chip.setText(p.ratingCount > 0 && p.averageRating != null
                ? getString(R.string.my_post_rating, ReviewFormat.rating(p.averageRating), p.ratingCount)
                : getString(R.string.my_post_no_rating));
    }

    private void bindStatus(PostModels.MyPost p) {
        String current = p.isExpired ? "" : p.listingStatus; // hết hạn: không lựa chọn nào đang áp dụng
        bindOption(R.id.opt_status_searching, R.id.iv_check_selected, MyPostUi.SEARCHING.equals(current));
        bindOption(R.id.opt_status_found, R.id.iv_arrow_opt2, MyPostUi.FILLED.equals(current));
        bindOption(R.id.opt_status_hidden, R.id.iv_arrow_opt3, MyPostUi.HIDDEN.equals(current));
    }

    private void bindOption(int optionId, int iconId, boolean selected) {
        findViewById(optionId).setBackgroundResource(
                selected ? R.drawable.bg_status_option_selected : R.drawable.bg_status_option_unselected);
        ((ImageView) findViewById(iconId)).setImageResource(
                selected ? R.drawable.ic_check_maroon : R.drawable.ic_chevron_right);
    }

    private void bindSummary(PostModels.MyPost p, int imageId, int titleId, int addressId, int priceId) {
        ImageLoader.load(findViewById(imageId), coverUrl(p), R.drawable.bg_sample_room);
        setText(titleId, MyPostUi.orElse(this, p.title, R.string.post_preview_no_title));
        setText(addressId, MyPostUi.orElse(this, p.addressText, R.string.post_preview_no_address));
        setText(priceId, MyPostUi.price(this, p.monthlyRent));
    }

    @Nullable
    private static String coverUrl(PostModels.MyPost p) {
        if (p.images == null || p.images.isEmpty()) return null;
        for (PostModels.PostImage img : p.images) if (img.isCover) return img.imageUrl;
        return p.images.get(0).imageUrl;
    }

    private void setText(int id, String text) {
        ((TextView) findViewById(id)).setText(text);
    }

    private void setVisible(int id, boolean visible) {
        findViewById(id).setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    // ---------- Chuyển màn ----------

    private void show(int target) {
        screen = target;
        screenShown = true;
        hideKeyboard();
        setText(R.id.tv_my_post_header, getString(TITLES[target]));
        updatePreviewButton();
        if (flipper.getDisplayedChild() != target) flipper.setDisplayedChild(target);
    }

    private void goBack() {
        if (busy) return;
        if (post != null && screen == SCREEN_EDIT && isEditDirty()) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.my_post_discard_title)
                    .setNegativeButton(R.string.post_exit_stay, null)
                    .setPositiveButton(R.string.my_post_discard_confirm, (d, w) -> {
                        fillEditForm(post);
                        leaveScreen();
                    })
                    .show();
            return;
        }
        leaveScreen();
    }

    private void leaveScreen() {
        if (post == null || screen == SCREEN_DETAIL || screen == rootScreen) finish();
        else show(SCREEN_DETAIL);
    }

    private void hideKeyboard() {
        View focused = getCurrentFocus();
        if (focused == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(focused.getWindowToken(), 0);
        focused.clearFocus();
    }

    private void setupListeners() {
        findViewById(R.id.btn_back).setOnClickListener(v -> goBack());
        findViewById(R.id.btn_preview_post).setOnClickListener(v ->
                startActivity(new Intent(this, ChiTietPhongActivity.class)
                        .putExtra(ChiTietPhongActivity.EXTRA_POST_ID, postId)));
        tvRetry.setOnClickListener(v -> load());

        // Chi tiết
        findViewById(R.id.btn_edit_post).setOnClickListener(v -> openEdit());
        findViewById(R.id.tv_my_post_rating).setOnClickListener(v ->
                startActivity(DanhGiaPhongActivity.intent(this, postId, true)));
        findViewById(R.id.btn_manage_status).setOnClickListener(v -> show(SCREEN_STATUS));
        findViewById(R.id.btn_delete_post).setOnClickListener(v -> show(SCREEN_DELETE));
        findViewById(R.id.btn_renew_post).setOnClickListener(v -> renew());
        findViewById(R.id.btn_resubmit_post).setOnClickListener(v -> resubmit());

        // Sửa nhanh
        setupMoneyField();
        setupAreaField();
        findViewById(R.id.card_edit_photos).setOnClickListener(v -> saveThenOpenStep(PostFlowActivity.STEP_PHOTOS));
        findViewById(R.id.row_edit_address).setOnClickListener(v -> saveThenOpenStep(PostFlowActivity.STEP_LOCATION));
        findViewById(R.id.btn_edit_full).setOnClickListener(v -> saveQuickEdit(() -> openFlow(1, false)));
        findViewById(R.id.btn_save_edit).setOnClickListener(v -> saveQuickEdit(() -> {
            show(SCREEN_DETAIL);
            if (reapprovalPending) showReapprovalDialog();
            else AppNotificationHelper.showSuccess(this, getString(R.string.my_post_edit_saved));
        }));

        // Trạng thái
        findViewById(R.id.opt_status_searching).setOnClickListener(v -> setListingStatus(MyPostUi.SEARCHING));
        findViewById(R.id.opt_status_found).setOnClickListener(v -> setListingStatus(MyPostUi.FILLED));
        findViewById(R.id.opt_status_hidden).setOnClickListener(v -> setListingStatus(MyPostUi.HIDDEN));

        // Xóa
        findViewById(R.id.btn_cancel_delete).setOnClickListener(v -> goBack());
        findViewById(R.id.btn_confirm_delete).setOnClickListener(v -> deletePost());
    }

    // ---------- Sửa nhanh ----------

    /** Bài đã duyệt: báo trước là sửa xong phải duyệt lại. Bài chờ duyệt / bị từ chối thì vào thẳng. */
    private void openEdit() {
        if (post == null) return;
        if (!MyPostUi.APPROVED.equals(post.moderationStatus)) {
            show(SCREEN_EDIT);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.my_post_edit_warning_title)
                .setMessage(R.string.my_post_edit_warning)
                .setNegativeButton(R.string.btn_cancel, (d, w) -> cancelEdit())
                .setPositiveButton(R.string.my_post_edit_continue, (d, w) -> show(SCREEN_EDIT))
                .setOnCancelListener(d -> cancelEdit())
                .show();
    }

    private void cancelEdit() {
        if (rootScreen == SCREEN_EDIT) finish(); // bấm "Chỉnh sửa" từ danh sách thì về danh sách
    }

    private void fillEditForm(PostModels.MyPost p) {
        for (EditText field : new EditText[]{etTitle, etDescription, etPrice, etArea}) field.setError(null);
        etTitle.setText(p.title);
        etDescription.setText(p.description);
        showMoney(p.monthlyRent, etPrice.hasFocus());
        etArea.setText(p.areaM2 == null ? "" : PostFormat.formatArea(p.areaM2));
    }

    /** Ảnh và địa chỉ chỉ hiển thị; bấm vào thì sửa ở PostFlowActivity. */
    private void bindEditReadOnly(PostModels.MyPost p) {
        int count = p.images == null ? 0 : p.images.size();
        setText(R.id.tv_edit_photo_count, getString(R.string.post_photo_count, count, 10));
        setText(R.id.tv_edit_address, MyPostUi.orElse(this, p.addressText, R.string.post_preview_no_address));
        LinearLayout row = findViewById(R.id.ll_edit_photos);
        row.removeAllViews();
        float density = getResources().getDisplayMetrics().density;
        for (int i = 0; i < count; i++) {
            ShapeableImageView image = new ShapeableImageView(this);
            image.setShapeAppearanceModel(image.getShapeAppearanceModel().withCornerSize(12 * density));
            image.setContentDescription(getString(R.string.section_room_photos));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Math.round(100 * density), Math.round(100 * density));
            lp.setMarginEnd(Math.round(12 * density));
            row.addView(image, lp);
            ImageLoader.load(image, p.images.get(i).imageUrl, R.drawable.bg_sample_room);
            int galleryIndex = galleryIndexOf(p, i);
            image.setOnClickListener(v -> openGallery(galleryIndex));
        }
    }

    /** Xem ảnh trong Thư viện ảnh (dùng chung với người thuê); sửa ảnh ở thẻ "Sửa ảnh". */
    private void openGallery(int startIndex) {
        startActivity(ThuVienAnhPhongActivity.intent(this, postId, startIndex));
    }

    /**
     * Thư viện ảnh xếp ảnh bìa lên đầu rồi theo display_order (room.service listImages),
     * còn p.images chỉ theo display_order: đổi vị trí cho khớp.
     */
    private static int galleryIndexOf(PostModels.MyPost p, int index) {
        if (p.images.get(index).isCover) return 0;
        int coverAt = -1;
        for (int i = 0; i < p.images.size(); i++) {
            if (p.images.get(i).isCover) { coverAt = i; break; }
        }
        return coverAt >= 0 && coverAt > index ? index + 1 : index;
    }

    /** Đang sửa: chỉ còn chữ số; rời ô: hiện "3.800.000". */
    private void setupMoneyField() {
        etPrice.setOnFocusChangeListener((v, hasFocus) -> showMoney(typedRent(), hasFocus));
    }

    private void showMoney(@Nullable Long value, boolean editing) {
        if (value == null) {
            if (etPrice.getText().length() > 0 && typedDigits().isEmpty()) etPrice.setText("");
            return; // số quá lớn: giữ nguyên để người dùng sửa
        }
        etPrice.setText(editing ? String.valueOf(value) : PostFormat.groupThousands(value));
        if (editing) etPrice.setSelection(etPrice.getText().length());
    }

    private String typedDigits() {
        return etPrice.getText().toString().replaceAll("[^0-9]", "");
    }

    @Nullable
    private Long typedRent() {
        String digits = typedDigits();
        return digits.isEmpty() || digits.length() > 10 ? null : Long.valueOf(digits);
    }

    private void setupAreaField() {
        etArea.setFilters(new InputFilter[]{(source, start, end, dest, dstart, dend) -> {
            String result = dest.subSequence(0, dstart) + source.subSequence(start, end).toString()
                    + dest.subSequence(dend, dest.length());
            return PostFormat.isAreaTyping(result) ? null : "";
        }});
    }

    /** Các trường khác với bài đang lưu. Không kiểm tra hợp lệ (xem validateEdit). */
    private JsonObject editDiff() {
        JsonObject diff = new JsonObject();
        if (post == null) return diff;
        String title = etTitle.getText().toString().trim();
        String description = etDescription.getText().toString().trim();
        if (!title.equals(trimmed(post.title))) diff.addProperty("title", title);
        if (!description.equals(trimmed(post.description))) diff.addProperty("description", description);
        Long rent = typedRent();
        if (!Objects.equals(rent, post.monthlyRent)) diff.addProperty("monthlyRent", rent);
        // So theo chữ hiển thị: diện tích lưu nhiều số lẻ hơn không bị coi là đã sửa
        String area = etArea.getText().toString().trim();
        if (!area.equals(post.areaM2 == null ? "" : PostFormat.formatArea(post.areaM2))) {
            Double value = PostFormat.parseArea(area);
            if (value == null) diff.add("areaM2", JsonNull.INSTANCE);
            else diff.addProperty("areaM2", value);
        }
        return diff;
    }

    private static String trimmed(@Nullable String s) {
        return s == null ? "" : s.trim();
    }

    private boolean isEditDirty() {
        return editDiff().size() > 0;
    }

    private boolean validateEdit() {
        if (etTitle.getText().toString().trim().isEmpty()) return invalid(etTitle, R.string.my_post_error_title);
        if (etDescription.getText().toString().trim().isEmpty()) {
            return invalid(etDescription, R.string.my_post_error_description);
        }
        if (typedDigits().isEmpty()) return invalid(etPrice, R.string.my_post_error_rent);
        Long rent = typedRent();
        if (rent == null || rent <= 0 || rent > MAX_MONEY) return invalid(etPrice, R.string.post_error_rent_invalid);
        Double area = PostFormat.parseArea(etArea.getText().toString());
        if (area != null && area.isNaN()) return invalid(etArea, R.string.post_error_area_invalid);
        return true;
    }

    private boolean invalid(EditText field, int messageRes) {
        field.requestFocus();
        field.setError(getString(messageRes));
        return false;
    }

    /** Lưu phần đã sửa (nếu có) rồi chạy {@code then}; lỗi thì ở lại màn sửa. */
    private void saveQuickEdit(Runnable then) {
        if (busy || post == null) return;
        JsonObject diff = editDiff();
        if (diff.size() == 0) {
            then.run();
            return;
        }
        if (!validateEdit()) return;
        startWork();
        api.updatePost(postId, PostModels.UpdatePostRequest.bodyOf(diff))
                .enqueue(new PostCallback() {
                    @Override
                    void onDone(PostModels.MyPost data) {
                        if (Boolean.TRUE.equals(data.requiresReapproval)) reapprovalPending = true;
                        fillEditForm(data);
                        then.run();
                    }
                });
    }

    private void saveThenOpenStep(int step) {
        saveQuickEdit(() -> openFlow(step, true));
    }

    private void openFlow(int step, boolean singleStep) {
        returnToDetail = !singleStep;
        flowLauncher.launch(new Intent(this, PostFlowActivity.class)
                .putExtra(PostFlowActivity.EXTRA_POST_ID, postId)
                .putExtra(PostFlowActivity.EXTRA_STEP, step)
                .putExtra(PostFlowActivity.EXTRA_EDIT_MODE, true)
                .putExtra(PostFlowActivity.EXTRA_SINGLE_STEP, singleStep));
    }

    /** Sửa xong ở PostFlowActivity; onResume sẽ tải lại bài. */
    private void onFlowResult(ActivityResult result) {
        Intent data = result.getData();
        if (data != null && data.getBooleanExtra(PostFlowActivity.RESULT_REQUIRES_REAPPROVAL, false)) {
            reapprovalPending = true;
        }
        if (returnToDetail && post != null) show(SCREEN_DETAIL);
        returnToDetail = false;
        if (reapprovalPending) showReapprovalDialog();
    }

    private void showReapprovalDialog() {
        reapprovalPending = false;
        new AlertDialog.Builder(this)
                .setMessage(R.string.my_post_reapproval_message)
                .setPositiveButton(R.string.my_post_reapproval_ok, null)
                .show();
    }

    // ---------- Trạng thái, gia hạn, gửi duyệt lại, xóa ----------

    private void setListingStatus(String status) {
        if (busy || post == null) return;
        if (!MyPostUi.APPROVED.equals(post.moderationStatus)) {
            AppNotificationHelper.showInfo(this, getString(R.string.my_post_status_needs_approval));
            return;
        }
        if (!post.isExpired && status.equals(post.listingStatus)) return;
        startWork();
        api.setListingStatus(postId, new PostModels.ListingStatusRequest(status)).enqueue(new PostCallback() {
            @Override
            void onDone(PostModels.MyPost data) {
                AppNotificationHelper.showSuccess(MyPostDetailActivity.this,
                        getString(R.string.my_post_status_updated));
            }
        });
    }

    private void renew() {
        if (busy) return;
        startWork();
        api.renewPost(postId).enqueue(new PostCallback() {
            @Override
            void onDone(PostModels.MyPost data) {
                AppNotificationHelper.showSuccess(MyPostDetailActivity.this,
                        getString(R.string.my_post_renewed, PostFormat.dayOf(data.expiresAt)));
            }
        });
    }

    private void resubmit() {
        if (busy) return;
        startWork();
        api.submitPost(postId).enqueue(new PreviewStep.SubmitCallback(this) {
            @Override
            protected void onSubmitted(PostModels.MyPost data) {
                endWork();
                bind(data);
                AppNotificationHelper.showSuccess(MyPostDetailActivity.this, getString(R.string.post_submit_success));
            }

            @Override
            protected void onIncomplete(List<PreviewStep.Issue> issues) {
                endWork();
                showIssues(issues);
            }

            @Override
            protected void onError(String message) {
                endWork();
                AppNotificationHelper.showError(MyPostDetailActivity.this, message);
            }
        });
    }

    /** Bài còn thiếu: bấm một dòng thì mở đúng bước để bổ sung. */
    private void showIssues(List<PreviewStep.Issue> issues) {
        List<String> lines = new ArrayList<>();
        for (PreviewStep.Issue i : issues) lines.add(getString(R.string.post_submit_issue, i.step, i.message));
        new AlertDialog.Builder(this)
                .setTitle(R.string.post_submit_incomplete_title)
                .setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, lines),
                        (d, which) -> openFlow(issues.get(which).step, false))
                .setNegativeButton(R.string.post_submit_close, null)
                .show();
    }

    private void deletePost() {
        if (busy) return;
        startWork();
        MyPostUi.delete(this, api, postId, () -> {
            Toast.makeText(this, R.string.my_post_deleted, Toast.LENGTH_SHORT).show();
            finish();
        }, this::endWork);
    }

    /** Đang gọi API thay đổi bài: chặn bấm tiếp và bỏ kết quả của lần tải cũ đang chạy. */
    private void startWork() {
        busy = true;
        loadNo++;
        progress.setVisibility(View.VISIBLE);
        tvRetry.setVisibility(View.GONE);
    }

    private void endWork() {
        busy = false;
        progress.setVisibility(View.GONE);
    }

    private abstract class PostCallback extends ApiCallback<PostModels.MyPost> {
        PostCallback() {
            super(MyPostDetailActivity.this);
        }

        abstract void onDone(PostModels.MyPost data);

        @Override
        public void onSuccess(PostModels.MyPost data) {
            endWork();
            if (data == null) {
                load();
                return;
            }
            bind(data);
            onDone(data);
        }

        @Override
        public void onError(String message) {
            endWork();
            AppNotificationHelper.showError(MyPostDetailActivity.this, message);
        }
    }
}
