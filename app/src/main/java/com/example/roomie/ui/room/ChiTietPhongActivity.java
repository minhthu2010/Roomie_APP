package com.example.roomie.ui.room;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RatingBar;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.roomie.R;
import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.common.BottomNavHelper;
import com.example.roomie.common.ImageLoader;
import com.example.roomie.common.Occupations;
import com.example.roomie.common.PriceLineView;
import com.example.roomie.data.discovery.DiscoveryApi;
import com.example.roomie.data.discovery.MatchingModels;
import com.example.roomie.data.discovery.RoomModels;
import com.example.roomie.data.posts.PostModels;
import com.example.roomie.data.posts.PostsApi;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiClient;
import com.example.roomie.data.remote.ApiResponse;
import com.example.roomie.ui.matching.ChiTietTuongThichPhongActivity;
import com.example.roomie.ui.matching.KetQuaTuongThichActivity;
import com.example.roomie.ui.post.PostFormat;
import com.example.roomie.ui.profile.HoSoNguoiDangActivity;
import com.example.roomie.ui.quiz.QuizUi;
import com.example.roomie.ui.report.BaoCaoBaiDangActivity;
import com.example.roomie.ui.review.DanhGiaPhongActivity;
import com.example.roomie.ui.review.ReviewFormat;
import com.example.roomie.ui.saved.SaveToggle;
import com.example.roomie.ui.search.RoomCardExtras;
import com.example.roomie.ui.search.RoomFormat;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.List;
import java.util.Locale;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/** Chi tiết phòng. Extra bắt buộc: EXTRA_POST_ID. */
public class ChiTietPhongActivity extends AppCompatActivity {

    public static final String EXTRA_POST_ID = "POST_ID";
    /** Thời gian hiệu ứng mở màn (~300ms) */
    private static final long OPEN_ANIMATION_MS = 320;
    private boolean firstResume = true;

    public static Intent intent(Context context, String postId) {
        return new Intent(context, ChiTietPhongActivity.class).putExtra(EXTRA_POST_ID, postId);
    }

    /** Lịch sử giá 12 tháng (C4) */
    private static final int PRICE_MONTHS = 12;
    /** Số đánh giá mới nhất hiện ở chi tiết phòng (C5) */
    private static final int REVIEW_PREVIEW = 3;

    private String postId;
    private DiscoveryApi api;
    private PostsApi postsApi;
    private RoomModels.RoomDetail room;
    @Nullable private PostModels.PriceHistory priceHistory;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_chi_tiet_phong);
        BottomNavHelper.bind(this);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_root), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        api = ApiClient.create(this, DiscoveryApi.class);
        postsApi = ApiClient.create(this, PostsApi.class);
        postId = getIntent().getStringExtra(EXTRA_POST_ID);

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());

        // Ảnh bìa và "Xem tất cả ảnh" -> Thư viện ảnh
        View.OnClickListener openGallery = v -> startActivity(ThuVienAnhPhongActivity.intent(this, postId, 0));
        findViewById(R.id.btn_view_all_photos).setOnClickListener(openGallery);
        findViewById(R.id.img_cover).setOnClickListener(openGallery);

        // Nhấn vào địa chỉ phòng -> Mở màn hình Vị trí phòng
        findViewById(R.id.layout_address_location).setOnClickListener(v ->
                startActivity(ViTriPhongActivity.intent(this, postId)));

        // Tương thích với phòng / với chủ phòng
        findViewById(R.id.layout_room_compatibility).setOnClickListener(v ->
                startActivity(ChiTietTuongThichPhongActivity.intent(this, postId)));
        findViewById(R.id.layout_host_compatibility).setOnClickListener(v ->
                startActivity(KetQuaTuongThichActivity.intent(this, postId)));

        // Chủ bài đăng -> Hồ sơ người đăng
        findViewById(R.id.layout_host_card).setOnClickListener(v -> {
            if (room != null && room.owner != null) {
                startActivity(HoSoNguoiDangActivity.intent(this, room.owner.userId));
            }
        });

        // Đánh giá (C5)
        findViewById(R.id.btn_reviews_all).setOnClickListener(v ->
                startActivity(DanhGiaPhongActivity.intent(this, postId, room != null && room.isOwnPost)));
        findViewById(R.id.btn_detail_write_review).setOnClickListener(v ->
                startActivity(DanhGiaPhongActivity.intentWrite(this, postId)));

        // Lịch sử giá (C4)
        findViewById(R.id.tv_price_change).setOnClickListener(v -> showPriceSheet());

        // Báo cáo bài đăng
        findViewById(R.id.btn_report).setOnClickListener(v ->
                startActivity(new Intent(this, BaoCaoBaiDangActivity.class).putExtra(EXTRA_POST_ID, postId)));

        // Lưu phòng
        ImageView imgFavorite = findViewById(R.id.img_favorite);
        findViewById(R.id.btn_favorite).setOnClickListener(v -> {
            if (room == null) return;
            SaveToggle.toggle(this, postId, room.isSaved, imgFavorite, saved -> room.isSaved = saved);
        });

        // Liên hệ
        findViewById(R.id.btn_contact_zalo).setOnClickListener(v -> {
            if (room != null) ContactActions.zalo(this, postId, room.contact);
        });
        findViewById(R.id.btn_call_phone).setOnClickListener(v -> {
            if (room != null) ContactActions.call(this, postId, room.contact);
        });

        if (postId == null) {
            AppNotificationHelper.showError(this, getString(R.string.match_missing_post));
            return;
        }
        loadDetail();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Lần đầu mở màn: % phù hợp tải sau hiệu ứng mở màn, để không dựng 2 khối nội dung cùng lúc giữa hiệu ứng
        if (firstResume) {
            firstResume = false;
            getWindow().getDecorView().postDelayed(() -> {
                if (!isFinishing()) loadCompatibility();
            }, OPEN_ANIMATION_MS);
        } else {
            loadCompatibility();
            // Quay lại từ màn đánh giá: có thể vừa viết / sửa / xóa đánh giá
            if (room != null) loadReviews();
        }
    }

    // ---------- Chi tiết ----------

    private void loadDetail() {
        api.getRoomDetail(postId).enqueue(new ApiCallback<RoomModels.RoomDetail>(this) {
            @Override
            public void onSuccess(RoomModels.RoomDetail data) {
                if (data == null) return;
                room = data;
                render();
                loadPriceHistory();
                loadReviews();
            }

            @Override
            public void onError(String message) {
                AppNotificationHelper.showError(ChiTietPhongActivity.this, message);
            }
        });
    }

    private void render() {
        // Ảnh
        int photoCount = room.images.size();
        ImageLoader.load(findViewById(R.id.img_cover),
                photoCount > 0 ? room.images.get(0).url : null, R.drawable.img_detail_room);
        TextView tvPhotoCount = findViewById(R.id.tv_photo_count);
        tvPhotoCount.setVisibility(photoCount > 0 ? View.VISIBLE : View.GONE);
        tvPhotoCount.setText(getString(R.string.detail_photo_count, 1, photoCount));
        // C6: video xem chung trong Thư viện ảnh (sau các ảnh)
        int videoCount = room.videos != null ? room.videos.size() : 0;
        ((TextView) findViewById(R.id.tv_view_all_photos)).setText(
                photoCount > 0 && videoCount > 0 ? getString(R.string.detail_view_all_media, photoCount, videoCount)
                        : photoCount > 0 ? getString(R.string.detail_view_all_photos, photoCount)
                        : videoCount > 0 ? getString(R.string.detail_view_all_videos, videoCount)
                        : getString(R.string.gallery_empty));

        SaveToggle.bindIcon(findViewById(R.id.img_favorite), room.isSaved);

        // Chủ bài không báo cáo và không lưu được bài của mình (server cũng chặn lưu: CANNOT_SAVE_OWN_POST)
        findViewById(R.id.btn_report).setVisibility(room.isOwnPost ? View.GONE : View.VISIBLE);
        findViewById(R.id.btn_favorite).setVisibility(room.isOwnPost ? View.GONE : View.VISIBLE);

        // Giá, tiêu đề, địa chỉ
        boolean landlord = RoomCardExtras.isLandlord(room.postKind);
        setText(R.id.tv_price, getString(R.string.detail_price_month, RoomFormat.money(room.monthlyRent)));
        RoomCardExtras.bindKind(findViewById(R.id.tv_kind_badge), room.postKind);
        // Bài chủ nhà không có bài test phòng: ẩn cả 2 thẻ % tương thích
        findViewById(R.id.layout_room_compatibility).setVisibility(landlord ? View.GONE : View.VISIBLE);
        findViewById(R.id.layout_host_compatibility).setVisibility(landlord ? View.GONE : View.VISIBLE);
        setText(R.id.tv_title, room.title);
        String address = room.addressText != null ? room.addressText : "";
        if (room.landmark != null) {
            String landmark = room.landmark.shortName != null ? room.landmark.shortName : room.landmark.name;
            address = getString(R.string.detail_address_landmark, address, landmark);
        }
        setText(R.id.tv_address, address);

        // Tiện ích
        LinearLayout amenities = findViewById(R.id.layout_amenities);
        amenities.removeAllViews();
        for (RoomModels.Amenity a : room.amenities) {
            amenities.addView(chip(amenities, a.name, amenityIcon(a.iconKey)));
        }

        // Mô tả và thông tin
        setText(R.id.tv_description, room.description);
        // Bài chủ nhà: "Số chỗ còn trống · Còn N chỗ", không có "đang ở"
        int occupants = room.currentOccupants != null ? room.currentOccupants : 0;
        setText(R.id.tv_label_roommates, getString(landlord ? R.string.detail_slots_left_label
                : R.string.detail_roommate_needed));
        setText(R.id.tv_val_roommates, landlord
                ? getString(R.string.detail_slots_left, room.seekingRoommates)
                : occupants > 0
                ? getString(R.string.detail_people_with_current, room.seekingRoommates, occupants)
                : getString(R.string.detail_people, room.seekingRoommates));
        setText(R.id.tv_val_move_in, room.availableFrom != null
                ? formatDate(room.availableFrom) : getString(R.string.detail_not_set));
        setText(R.id.tv_val_area, room.areaM2 != null
                ? getString(R.string.detail_area_value, RoomFormat.km(room.areaM2)) : getString(R.string.detail_not_set));
        setText(R.id.tv_val_deposit, room.depositAmount == null ? getString(R.string.detail_not_set)
                : room.depositAmount == 0 ? getString(R.string.detail_no_deposit)
                : getString(R.string.detail_price, RoomFormat.money(room.depositAmount)));

        showSection(R.id.tv_bills_title, R.id.tv_bills, room.utilityCostNote);
        showSection(R.id.tv_expectations_title, R.id.tv_expectations, room.roommateExpectations);

        // Ưu tiên bạn cùng phòng
        LinearLayout prefs = findViewById(R.id.layout_prefs);
        prefs.removeAllViews();
        prefs.addView(selectedChip(prefs, getString("female".equals(room.preferredGender) ? R.string.chip_gender_female
                : "male".equals(room.preferredGender) ? R.string.chip_gender_male : R.string.pref_any_gender)));
        // Đối tượng (C3): nhiều mã; rỗng = không giới hạn (không hiện chip)
        for (String code : Occupations.fromApi(room.preferredOccupations, room.preferredOccupation)) {
            int label = Occupations.labelRes(code);
            if (label != 0) prefs.addView(selectedChip(prefs, getString(label)));
        }
        if (room.smokingAllowed != null) {
            prefs.addView(selectedChip(prefs, getString(room.smokingAllowed ? R.string.pref_smoking_ok : R.string.pref_no_smoking)));
        }
        if (room.petsAllowed != null) {
            prefs.addView(selectedChip(prefs, getString(room.petsAllowed ? R.string.pref_pets_ok : R.string.pref_no_pets)));
        }

        // Chủ bài đăng
        if (room.owner != null) {
            setText(R.id.tv_host_name, room.owner.displayName);
            String since = QuizUi.formatDate(room.owner.memberSince);
            String year = since != null ? since.substring(since.length() - 4) : "";
            String occupation = occupationLabel(room.owner.occupation);
            setText(R.id.tv_host_role, occupation != null
                    ? getString(R.string.detail_host_role, occupation, year)
                    : getString(R.string.detail_host_role_short, year));
            ImageLoader.load(findViewById(R.id.img_avatar), room.owner.avatarUrl, R.drawable.img_avatar_host);
        }
    }

    // ---------- Lịch sử giá (C4) ----------

    /** Lỗi hoặc giá chưa từng đổi thì không hiện dòng (chỉ là thông tin thêm). */
    private void loadPriceHistory() {
        api.getPriceHistory(postId, PRICE_MONTHS).enqueue(new Callback<PostModels.PriceHistory>() {
            @Override
            public void onResponse(@NonNull Call<PostModels.PriceHistory> call,
                                   @NonNull Response<PostModels.PriceHistory> response) {
                if (isFinishing() || isDestroyed()) return;
                bindPriceChange(response.isSuccessful() ? response.body() : null);
            }

            @Override
            public void onFailure(@NonNull Call<PostModels.PriceHistory> call, @NonNull Throwable t) {
                if (!isFinishing() && !isDestroyed()) bindPriceChange(null);
            }
        });
    }

    private void bindPriceChange(@Nullable PostModels.PriceHistory history) {
        TextView tv = findViewById(R.id.tv_price_change);
        List<PostModels.PricePoint> points = history == null ? null : history.data;
        String direction = history == null || history.meta == null ? null : history.meta.direction;
        boolean changed = "up".equals(direction) || "down".equals(direction);
        if (points == null || points.size() < 2 || !changed) {
            priceHistory = null;
            tv.setVisibility(View.GONE);
            return;
        }
        priceHistory = history;
        tv.setVisibility(View.VISIBLE);
        tv.setText(priceSummary(history));
        tv.setTextColor(priceSummaryColor(direction));
    }

    /** "↓ Giảm 15,8% so với 08/2026": giá hiện tại so với mốc đầu trong 12 tháng */
    private String priceSummary(PostModels.PriceHistory history) {
        String since = PostFormat.vnMonth(history.data.get(0).effectiveFrom);
        String direction = history.meta.direction;
        Double percent = history.meta.changePercent;
        if (!"up".equals(direction) && !"down".equals(direction)) {
            return getString(R.string.price_history_same, since);
        }
        String pct = percent == null ? "" : PostFormat.formatPercent(percent);
        return getString("up".equals(direction) ? R.string.price_history_up : R.string.price_history_down, pct, since);
    }

    private int priceSummaryColor(@Nullable String direction) {
        return ContextCompat.getColor(this, "up".equals(direction) ? R.color.price_up
                : "down".equals(direction) ? R.color.roomie_success : R.color.text_secondary);
    }

    private void showPriceSheet() {
        PostModels.PriceHistory history = priceHistory;
        if (history == null) return;
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        View v = LayoutInflater.from(this).inflate(R.layout.sheet_price_history, null, false);
        TextView summary = v.findViewById(R.id.tv_sheet_price_summary);
        summary.setText(priceSummary(history));
        summary.setTextColor(priceSummaryColor(history.meta.direction));

        List<PostModels.PricePoint> points = history.data;
        long[] prices = new long[points.size()];
        for (int i = 0; i < prices.length; i++) prices[i] = points.get(i).monthlyRent;
        ((PriceLineView) v.findViewById(R.id.sheet_price_line)).setPrices(prices);

        // Mốc mới nhất lên đầu, mũi tên so với mốc trước
        LinearLayout list = v.findViewById(R.id.layout_sheet_price_points);
        float d = getResources().getDisplayMetrics().density;
        for (int i = points.size() - 1; i >= 0; i--) {
            PostModels.PricePoint p = points.get(i);
            int trend = i == 0 ? 0 : PostFormat.priceTrend(points.get(i - 1).monthlyRent, p.monthlyRent);
            String text = getString(R.string.price_history_row, PostFormat.vnDay(p.effectiveFrom),
                    getString(R.string.detail_price_month, RoomFormat.money(p.monthlyRent)));
            if (trend != 0) text += trend > 0 ? "  ↑" : "  ↓";
            TextView row = new TextView(this);
            row.setText(text);
            row.setTextSize(13);
            row.setPadding(0, (int) (4 * d), 0, (int) (4 * d));
            row.setTextColor(trend == 0 ? getColor(R.color.text_primary)
                    : priceSummaryColor(trend > 0 ? "up" : "down"));
            list.addView(row);
        }
        sheet.setContentView(v);
        sheet.show();
    }

    // ---------- Đánh giá (C5) ----------

    private void loadReviews() {
        loadMyReview();
        postsApi.listReviews(postId, 1, REVIEW_PREVIEW).enqueue(new Callback<PostModels.ReviewList>() {
            @Override
            public void onResponse(@NonNull Call<PostModels.ReviewList> call,
                                   @NonNull Response<PostModels.ReviewList> response) {
                if (isFinishing() || isDestroyed()) return;
                PostModels.ReviewList body = response.isSuccessful() ? response.body() : null;
                if (body != null) bindReviews(body);
            }

            @Override
            public void onFailure(@NonNull Call<PostModels.ReviewList> call, @NonNull Throwable t) {
                // Giữ nguyên phần đang hiện; "Xem tất cả" vẫn mở được màn đánh giá
            }
        });
    }

    /** Nút "Viết đánh giá" / "Sửa đánh giá của bạn"; ẩn với chủ bài và khi đánh giá của mình đã bị ẩn. */
    private void loadMyReview() {
        TextView btn = findViewById(R.id.btn_detail_write_review);
        if (room.isOwnPost) {
            btn.setVisibility(View.GONE);
            return;
        }
        postsApi.getMyReview(postId).enqueue(new Callback<ApiResponse<PostModels.Review>>() {
            @Override
            public void onResponse(@NonNull Call<ApiResponse<PostModels.Review>> call,
                                   @NonNull Response<ApiResponse<PostModels.Review>> response) {
                if (isFinishing() || isDestroyed()) return;
                // 404 = chưa đánh giá
                PostModels.Review mine = response.isSuccessful() && response.body() != null ? response.body().data : null;
                btn.setVisibility(mine != null && mine.isHidden ? View.GONE : View.VISIBLE);
                btn.setText(mine != null ? R.string.review_edit_mine : R.string.review_write);
            }

            @Override
            public void onFailure(@NonNull Call<ApiResponse<PostModels.Review>> call, @NonNull Throwable t) {
                if (!isFinishing() && !isDestroyed()) btn.setVisibility(View.VISIBLE);
            }
        });
    }

    private void bindReviews(PostModels.ReviewList list) {
        PostModels.ReviewMeta meta = list.meta;
        int count = meta != null ? meta.ratingCount : 0;
        TextView summary = findViewById(R.id.tv_reviews_summary);
        if (meta != null && meta.averageRating != null && count > 0) {
            summary.setVisibility(View.VISIBLE);
            summary.setText(getString(R.string.detail_reviews_summary, ReviewFormat.rating(meta.averageRating), count));
        } else {
            summary.setVisibility(View.GONE);
        }

        LinearLayout container = findViewById(R.id.layout_reviews);
        container.removeAllViews();
        List<PostModels.Review> items = list.data;
        boolean empty = items == null || items.isEmpty();
        findViewById(R.id.tv_reviews_empty).setVisibility(empty ? View.VISIBLE : View.GONE);
        findViewById(R.id.btn_reviews_all).setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) return;
        LayoutInflater inflater = LayoutInflater.from(this);
        for (PostModels.Review r : items) {
            View row = inflater.inflate(R.layout.item_review, container, false);
            PostModels.Reviewer who = r.reviewer;
            ImageLoader.load(row.findViewById(R.id.iv_review_avatar), who == null ? null : who.avatarUrl,
                    R.drawable.ic_avatar_placeholder);
            String name = who == null ? null : who.displayName;
            ((TextView) row.findViewById(R.id.tv_review_name)).setText(name == null || name.trim().isEmpty()
                    ? getString(R.string.review_no_name) : name);
            row.findViewById(R.id.tv_review_mine).setVisibility(r.isMine ? View.VISIBLE : View.GONE);
            RatingBar bar = row.findViewById(R.id.rb_review);
            bar.setRating(r.rating);
            bar.setContentDescription(getString(R.string.cd_review_rating, r.rating));
            String day = PostFormat.vnDay(r.createdAt);
            ((TextView) row.findViewById(R.id.tv_review_date)).setText(ReviewFormat.isEdited(r.createdAt, r.updatedAt)
                    ? getString(R.string.review_date_edited, day, getString(R.string.review_edited)) : day);
            TextView comment = row.findViewById(R.id.tv_review_comment);
            comment.setText(r.comment);
            comment.setVisibility(r.comment == null || r.comment.isEmpty() ? View.GONE : View.VISIBLE);
            // Sửa / xóa / báo cáo nằm ở màn "Tất cả đánh giá"
            row.findViewById(R.id.btn_review_more).setVisibility(View.GONE);
            row.setOnClickListener(v ->
                    startActivity(DanhGiaPhongActivity.intent(this, postId, room != null && room.isOwnPost)));
            container.addView(row);
        }
    }

    private void loadCompatibility() {
        TextView tvRoomRate = findViewById(R.id.tv_room_compat_rate);
        TextView tvHostRate = findViewById(R.id.tv_host_compat_rate);
        if (postId == null) return;
        api.getCompatibility(postId).enqueue(new ApiCallback<MatchingModels.Compatibility>(this) {
            @Override
            public void onSuccess(MatchingModels.Compatibility data) {
                if (data == null) return;
                tvRoomRate.setText(percentText(data.room.overall));
                tvHostRate.setText(percentText(data.host.overall));
                ((ProgressBar) findViewById(R.id.pb_room_compat))
                        .setProgress(data.room.overall != null ? data.room.overall : 0);
                ((ProgressBar) findViewById(R.id.pb_host_compat))
                        .setProgress(data.host.overall != null ? data.host.overall : 0);
            }

            @Override
            public void onError(String message) {
                // Giữ "--%"; mở màn tương thích sẽ thấy lỗi chi tiết
            }
        });
    }

    // ---------- Tiện ích hiển thị ----------

    private void setText(int id, String text) {
        ((TextView) findViewById(id)).setText(text != null ? text : "");
    }

    private void showSection(int titleId, int textId, String text) {
        int visibility = text == null || text.isEmpty() ? View.GONE : View.VISIBLE;
        findViewById(titleId).setVisibility(visibility);
        findViewById(textId).setVisibility(visibility);
        setText(textId, text);
    }

    private View chip(LinearLayout parent, String text, int iconRes) {
        View chip = LayoutInflater.from(this).inflate(R.layout.item_detail_chip, parent, false);
        ((TextView) chip.findViewById(R.id.tv_chip_text)).setText(text);
        ImageView icon = chip.findViewById(R.id.img_chip_icon);
        if (iconRes != 0) {
            icon.setVisibility(View.VISIBLE);
            icon.setImageResource(iconRes);
            icon.setImageTintList(ColorStateList.valueOf(getColor(R.color.text_primary)));
        }
        return chip;
    }

    private View selectedChip(LinearLayout parent, String text) {
        View chip = chip(parent, text, 0);
        chip.setBackgroundResource(R.drawable.bg_chip_selected);
        float d = getResources().getDisplayMetrics().density;
        chip.setPadding((int) (16 * d), (int) (8 * d), (int) (16 * d), (int) (8 * d));
        TextView tv = chip.findViewById(R.id.tv_chip_text);
        tv.setTextColor(getColor(R.color.white));
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        return chip;
    }

    // icon_key trong bảng amenities trùng tên drawable (ic_ac, ic_kitchen...); chưa có thì dùng dấu tích
    private int amenityIcon(String iconKey) {
        int res = iconKey != null ? getResources().getIdentifier(iconKey, "drawable", getPackageName()) : 0;
        return res != 0 ? res : R.drawable.ic_check_small;
    }

    private String occupationLabel(String occupation) {
        if ("student".equals(occupation)) return getString(R.string.occupation_student);
        if ("worker".equals(occupation)) return getString(R.string.occupation_worker);
        return null;
    }

    /** "2026-11-09" -> "09/11/2026" */
    private static String formatDate(String ymd) {
        String[] p = ymd.split("-");
        return p.length == 3 ? p[2] + "/" + p[1] + "/" + p[0] : ymd;
    }

    private static String percentText(Integer percent) {
        return percent == null ? "--%" : String.format(Locale.getDefault(), "%d%%", percent);
    }
}
