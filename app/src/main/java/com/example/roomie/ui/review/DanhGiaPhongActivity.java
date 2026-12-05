package com.example.roomie.ui.review;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RatingBar;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.roomie.R;
import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.common.ImageLoader;
import com.example.roomie.data.posts.PostModels;
import com.example.roomie.data.posts.PostsApi;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiClient;
import com.example.roomie.ui.post.PostFormat;
import com.example.roomie.ui.report.BaoCaoBaiDangActivity;
import com.example.roomie.ui.room.ChiTietPhongActivity;

import java.util.ArrayList;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * B5: danh sách đánh giá của một bài: tóm tắt điểm (trung bình, phân bố 5→1 sao), danh sách tải thêm theo trang,
 * nút "Viết đánh giá". Mở bằng {@link #intent}. Có thay đổi (viết / sửa / xóa) thì đóng với RESULT_OK.
 */
public class DanhGiaPhongActivity extends AppCompatActivity {

    /** Bắt buộc: mã bài (cùng giá trị với ChiTietPhongActivity.EXTRA_POST_ID). */
    public static final String EXTRA_POST_ID = "POST_ID";
    /** Tùy chọn: true khi người xem là chủ bài => không có nút viết đánh giá. */
    public static final String EXTRA_IS_OWN_POST = "IS_OWN_POST";

    private static final int PAGE_LIMIT = 20;
    private static final int LOAD_MORE_BEFORE = 3;
    private static final String STATE_CHANGED = "changed";
    private static final String STATE_OWN_POST = "own_post";

    public static Intent intent(Context context, String postId, boolean isOwnPost) {
        return new Intent(context, DanhGiaPhongActivity.class)
                .putExtra(EXTRA_POST_ID, postId)
                .putExtra(EXTRA_IS_OWN_POST, isOwnPost);
    }

    /** Nút "Viết đánh giá" ở chi tiết phòng: mở màn đánh giá rồi mở luôn bảng viết / sửa đánh giá của mình. */
    public static Intent intentWrite(Context context, String postId) {
        return intent(context, postId, false).putExtra(EXTRA_OPEN_WRITE, true);
    }

    static final String EXTRA_OPEN_WRITE = "OPEN_WRITE";

    private final ReviewAdapter adapter = new ReviewAdapter();
    private PostsApi api;
    private String postId;
    private boolean isOwnPost;
    private boolean changed;
    /** Mở bảng viết đánh giá ngay khi biết đánh giá của mình (chỉ lần mở đầu, không lặp lại khi xoay màn hình) */
    private boolean openWrite;

    private ProgressBar progress;
    private TextView tvRetry;

    // Phân trang
    private int nextPage = 1;
    private int total;
    private int loadNo;
    private boolean loading;
    private boolean loadFailed;

    // Đánh giá của mình (GET /reviews/me)
    @Nullable private PostModels.Review myReview;
    private boolean mineLoaded;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_danh_gia_phong);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_root), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        View header = findViewById(R.id.header_bar);
        ((TextView) header.findViewById(R.id.tv_header_title)).setText(R.string.title_reviews);
        header.findViewById(R.id.btn_back).setOnClickListener(v -> finish());

        postId = getIntent().getStringExtra(EXTRA_POST_ID);
        isOwnPost = getIntent().getBooleanExtra(EXTRA_IS_OWN_POST, false);
        if (savedInstanceState != null) {
            changed = savedInstanceState.getBoolean(STATE_CHANGED);
            isOwnPost = isOwnPost || savedInstanceState.getBoolean(STATE_OWN_POST);
        }
        if (changed) setResult(RESULT_OK);
        openWrite = savedInstanceState == null && getIntent().getBooleanExtra(EXTRA_OPEN_WRITE, false);

        progress = findViewById(R.id.progress_reviews);
        tvRetry = findViewById(R.id.tv_reviews_retry);
        tvRetry.setOnClickListener(v -> {
            tvRetry.setVisibility(View.GONE);
            loadPage(nextPage);
            if (!mineLoaded) loadMine();
        });
        findViewById(R.id.btn_write_review).setOnClickListener(v -> openSheet(myReview));

        RecyclerView rv = findViewById(R.id.rv_reviews);
        LinearLayoutManager layoutManager = new LinearLayoutManager(this);
        rv.setLayoutManager(layoutManager);
        rv.setAdapter(adapter);
        rv.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                boolean nearEnd = layoutManager.findLastVisibleItemPosition() >= adapter.getItemCount() - LOAD_MORE_BEFORE;
                if (dy > 0 && nearEnd && !loading && !loadFailed && adapter.items.size() < total) {
                    loadPage(nextPage);
                }
            }
        });

        // Kết quả của bottom sheet (cũng tới được sau khi xoay màn hình)
        getSupportFragmentManager().setFragmentResultListener(WriteReviewSheet.RESULT_KEY, this,
                (key, result) -> onSheetResult(result));

        if (postId == null) {
            AppNotificationHelper.showError(this, getString(R.string.reviews_missing_post));
            return;
        }
        api = ApiClient.create(this, PostsApi.class);
        reloadAll();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_CHANGED, changed);
        outState.putBoolean(STATE_OWN_POST, isOwnPost);
    }

    // ---------- Tải dữ liệu ----------

    private void reloadAll() {
        loadPage(1);
        loadMine();
    }

    /** Trang 1 thay toàn bộ danh sách và tóm tắt; trang sau nối vào cuối. */
    private void loadPage(int page) {
        final int myLoad = ++loadNo;
        loading = true;
        loadFailed = false;
        tvRetry.setVisibility(View.GONE);
        if (adapter.meta == null) progress.setVisibility(View.VISIBLE);
        api.listReviews(postId, page, PAGE_LIMIT).enqueue(new Callback<PostModels.ReviewList>() {
            @Override
            public void onResponse(@NonNull Call<PostModels.ReviewList> call,
                                   @NonNull Response<PostModels.ReviewList> response) {
                if (isGone() || myLoad != loadNo) return;
                PostModels.ReviewList body = response.body();
                if (!response.isSuccessful() || body == null) {
                    failed(page, ReviewCalls.readError(response).message);
                    return;
                }
                loading = false;
                progress.setVisibility(View.GONE);
                List<PostModels.Review> items = body.data == null ? new ArrayList<>() : body.data;
                if (body.meta != null) total = body.meta.total;
                nextPage = page + 1;
                if (page == 1) adapter.setPage1(body.meta, items);
                else adapter.addItems(items);
            }

            @Override
            public void onFailure(@NonNull Call<PostModels.ReviewList> call, @NonNull Throwable t) {
                if (isGone() || myLoad != loadNo) return;
                failed(page, ReviewCalls.NETWORK_ERROR);
            }
        });
    }

    private void failed(int page, String message) {
        loading = false;
        loadFailed = true;
        nextPage = page; // "Thử lại" tải đúng trang vừa lỗi
        progress.setVisibility(View.GONE);
        tvRetry.setVisibility(View.VISIBLE);
        AppNotificationHelper.showError(this, message);
    }

    /** Đánh giá của mình: quyết định nút "Viết" / "Sửa" hay dòng "đã bị ẩn". Chủ bài thì bỏ qua. */
    private void loadMine() {
        if (isOwnPost) {
            updateActions();
            return;
        }
        api.getMyReview(postId).enqueue(new ApiCallback<PostModels.Review>(this) {
            @Override
            public void onSuccess(PostModels.Review data) {
                myReview = data;
                mineLoaded = true;
                updateActions();
            }

            @Override
            public void onError(String message) {
                // 404 = chưa đánh giá. Lỗi khác: vẫn cho viết (PUT tạo hoặc sửa nên không sợ trùng)
                myReview = null;
                mineLoaded = true;
                updateActions();
            }
        });
    }

    private void updateActions() {
        View actions = findViewById(R.id.layout_review_actions);
        if (isOwnPost || !mineLoaded) {
            actions.setVisibility(View.GONE);
            return;
        }
        boolean hidden = myReview != null && myReview.isHidden;
        actions.setVisibility(View.VISIBLE);
        if (openWrite) {
            openWrite = false;
            if (!hidden) openSheet(myReview);
        }
        findViewById(R.id.tv_review_hidden_notice).setVisibility(hidden ? View.VISIBLE : View.GONE);
        Button btn = findViewById(R.id.btn_write_review);
        btn.setVisibility(hidden ? View.GONE : View.VISIBLE);
        btn.setText(myReview != null ? R.string.review_edit_mine : R.string.review_write);
    }

    // ---------- Viết / sửa / xóa ----------

    private void openSheet(@Nullable PostModels.Review mine) {
        if (isOwnPost || getSupportFragmentManager().findFragmentByTag(WriteReviewSheet.TAG) != null) return;
        WriteReviewSheet.newInstance(postId, mine).show(getSupportFragmentManager(), WriteReviewSheet.TAG);
    }

    private void onSheetResult(Bundle result) {
        String action = result.getString(WriteReviewSheet.RESULT_ACTION);
        String message = result.getString(WriteReviewSheet.RESULT_MESSAGE);
        if (WriteReviewSheet.ACTION_OWN_POST.equals(action)) {
            isOwnPost = true;
            updateActions();
            AppNotificationHelper.showError(this, getString(R.string.review_own_post));
            return;
        }
        if (WriteReviewSheet.ACTION_HIDDEN.equals(action)) {
            AppNotificationHelper.showError(this, message);
            reloadAll();
            return;
        }
        int done = WriteReviewSheet.ACTION_CREATED.equals(action) ? R.string.review_saved
                : WriteReviewSheet.ACTION_UPDATED.equals(action) ? R.string.review_updated : R.string.review_deleted;
        onChanged(getString(done));
    }

    private void onChanged(String message) {
        changed = true;
        setResult(RESULT_OK);
        AppNotificationHelper.showSuccess(this, message);
        reloadAll();
    }

    private void confirmDeleteFromList() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.review_delete_confirm_title)
                .setMessage(R.string.review_delete_confirm)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.review_delete, (d, w) -> deleteFromList())
                .show();
    }

    private void deleteFromList() {
        ReviewCalls.deleteMine(this, api, postId, new ReviewCalls.DeleteListener() {
            @Override
            public void onDeleted() {
                onChanged(getString(R.string.review_deleted));
            }

            @Override
            public void onError(String message, @Nullable String code) {
                AppNotificationHelper.showError(DanhGiaPhongActivity.this, message);
                if (ReviewCalls.CODE_REVIEW_HIDDEN.equals(code)) reloadAll();
            }
        });
    }

    private void showMenu(View anchor, PostModels.Review review) {
        PopupMenu menu = new PopupMenu(this, anchor);
        if (review.isMine) {
            menu.getMenu().add(0, R.string.review_menu_edit, 0, R.string.review_menu_edit);
            menu.getMenu().add(0, R.string.review_menu_delete, 1, R.string.review_menu_delete);
        } else {
            menu.getMenu().add(0, R.string.review_menu_report, 0, R.string.review_menu_report);
        }
        menu.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.string.review_menu_edit) {
                openSheet(myReview != null ? myReview : review);
            } else if (id == R.string.review_menu_delete) {
                confirmDeleteFromList();
            } else if (id == R.string.review_menu_report) {
                startActivity(new Intent(this, BaoCaoBaiDangActivity.class)
                        .putExtra(ChiTietPhongActivity.EXTRA_POST_ID, postId)
                        .putExtra(BaoCaoBaiDangActivity.EXTRA_REVIEW_ID, review.reviewId));
            }
            return true;
        });
        menu.show();
    }

    private boolean isGone() {
        return isFinishing() || isDestroyed();
    }

    // ---------- Danh sách: dòng 0 là tóm tắt, sau đó là các đánh giá ----------

    private class ReviewAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        private static final int TYPE_SUMMARY = 0;
        private static final int TYPE_REVIEW = 1;

        final List<PostModels.Review> items = new ArrayList<>();
        @Nullable PostModels.ReviewMeta meta;

        void setPage1(@Nullable PostModels.ReviewMeta newMeta, List<PostModels.Review> page) {
            meta = newMeta != null ? newMeta : new PostModels.ReviewMeta();
            items.clear();
            items.addAll(page);
            notifyDataSetChanged();
        }

        void addItems(List<PostModels.Review> page) {
            int start = getItemCount();
            items.addAll(page);
            notifyItemRangeInserted(start, page.size());
        }

        private int headerCount() {
            return meta == null ? 0 : 1;
        }

        @Override
        public int getItemCount() {
            return headerCount() + items.size();
        }

        @Override
        public int getItemViewType(int position) {
            return position < headerCount() ? TYPE_SUMMARY : TYPE_REVIEW;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == TYPE_SUMMARY) {
                return new RecyclerView.ViewHolder(inflater.inflate(R.layout.layout_review_summary, parent, false)) {};
            }
            return new ReviewHolder(inflater.inflate(R.layout.item_review, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            if (holder instanceof ReviewHolder) ((ReviewHolder) holder).bind(items.get(position - headerCount()));
            else bindSummary(holder.itemView);
        }

        private void bindSummary(View v) {
            PostModels.ReviewMeta m = meta;
            if (m == null) return;
            Double avg = m.averageRating;
            ((TextView) v.findViewById(R.id.tv_review_average)).setText(avg != null ? ReviewFormat.rating(avg) : "–");
            ((RatingBar) v.findViewById(R.id.rb_review_average)).setRating(avg != null ? avg.floatValue() : 0f);
            ((TextView) v.findViewById(R.id.tv_review_count)).setText(getString(R.string.review_count, m.ratingCount));

            LinearLayout bars = v.findViewById(R.id.layout_rating_bars);
            bars.removeAllViews();
            LayoutInflater inflater = LayoutInflater.from(v.getContext());
            for (int star = 5; star >= 1; star--) {
                int count = ReviewFormat.countOf(m.distribution, star);
                View row = inflater.inflate(R.layout.item_review_bar, bars, false);
                ((TextView) row.findViewById(R.id.tv_bar_star)).setText(getString(R.string.review_star_label, star));
                ((ProgressBar) row.findViewById(R.id.progress_bar_star))
                        .setProgress(ReviewFormat.percent(count, m.ratingCount));
                ((TextView) row.findViewById(R.id.tv_bar_count)).setText(String.valueOf(count));
                bars.addView(row);
            }
            v.findViewById(R.id.tv_reviews_empty).setVisibility(m.ratingCount == 0 ? View.VISIBLE : View.GONE);
        }
    }

    private class ReviewHolder extends RecyclerView.ViewHolder {
        private final ImageView avatar;
        private final TextView name;
        private final TextView mine;
        private final RatingBar rating;
        private final TextView date;
        private final TextView comment;
        private final View more;

        ReviewHolder(View v) {
            super(v);
            avatar = v.findViewById(R.id.iv_review_avatar);
            name = v.findViewById(R.id.tv_review_name);
            mine = v.findViewById(R.id.tv_review_mine);
            rating = v.findViewById(R.id.rb_review);
            date = v.findViewById(R.id.tv_review_date);
            comment = v.findViewById(R.id.tv_review_comment);
            more = v.findViewById(R.id.btn_review_more);
        }

        void bind(PostModels.Review r) {
            PostModels.Reviewer who = r.reviewer;
            ImageLoader.load(avatar, who == null ? null : who.avatarUrl, R.drawable.ic_avatar_placeholder);
            String displayName = who == null ? null : who.displayName;
            name.setText(displayName == null || displayName.trim().isEmpty()
                    ? getString(R.string.review_no_name) : displayName);
            mine.setVisibility(r.isMine ? View.VISIBLE : View.GONE);
            rating.setRating(r.rating);
            rating.setContentDescription(getString(R.string.cd_review_rating, r.rating));
            String day = PostFormat.vnDay(r.createdAt);
            date.setText(ReviewFormat.isEdited(r.createdAt, r.updatedAt)
                    ? getString(R.string.review_date_edited, day, getString(R.string.review_edited)) : day);
            comment.setText(r.comment);
            comment.setVisibility(r.comment == null || r.comment.isEmpty() ? View.GONE : View.VISIBLE);
            more.setOnClickListener(v -> showMenu(v, r));
        }
    }
}
