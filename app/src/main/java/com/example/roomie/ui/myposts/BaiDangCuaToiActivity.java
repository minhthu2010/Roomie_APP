package com.example.roomie.ui.myposts;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.roomie.R;
import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.common.BottomNavHelper;
import com.example.roomie.common.ImageLoader;
import com.example.roomie.data.posts.PostModels;
import com.example.roomie.data.posts.PostsApi;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiClient;
import com.example.roomie.ui.post.DraftPostsActivity;
import com.example.roomie.ui.post.PostFlowActivity;
import com.example.roomie.ui.post.PostFormat;
import com.example.roomie.ui.room.ChiTietPhongActivity;

import java.util.ArrayList;
import java.util.List;

/** Tab Bài đăng: số liệu, lối vào Bản nháp và danh sách bài đã gửi (không gồm bản nháp). */
public class BaiDangCuaToiActivity extends AppCompatActivity {

    private static final int PAGE_LIMIT = 20;
    private static final int LOAD_MORE_BEFORE = 4;

    private PostsApi postsApi;
    private final PostAdapter adapter = new PostAdapter();
    private View progress;
    private View tvEmpty;
    private View tvRetry;

    private int nextPage = 1;
    private int total;
    private boolean loading;
    private int loadNo;        // bỏ kết quả của lần tải cũ khi đã tải lại từ đầu
    private boolean loadFailed; // lỗi thì chờ bấm "Thử lại", không tự gọi lại khi cuộn
    private boolean busy;      // đang đổi trạng thái / gia hạn

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_bai_dang_cua_toi);
        BottomNavHelper.bind(this);
        postsApi = ApiClient.create(this, PostsApi.class);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_root), (view, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        progress = findViewById(R.id.progress_my_posts);
        tvEmpty = findViewById(R.id.tv_my_posts_empty);
        tvRetry = findViewById(R.id.tv_my_posts_retry);
        tvRetry.setOnClickListener(v -> {
            tvRetry.setVisibility(View.GONE);
            loadHeader();
            if (loadFailed) loadPage(nextPage);
        });

        RecyclerView rv = findViewById(R.id.rv_my_posts);
        LinearLayoutManager layoutManager = new LinearLayoutManager(this);
        rv.setLayoutManager(layoutManager);
        rv.setAdapter(adapter);
        rv.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                boolean nearEnd = layoutManager.findLastVisibleItemPosition() >= adapter.items.size() - LOAD_MORE_BEFORE;
                if (dy > 0 && nearEnd && !loading && !loadFailed && (nextPage - 1) * PAGE_LIMIT < total) {
                    loadPage(nextPage);
                }
            }
        });

        // Tạo bài mới: không truyền postId, nháp được tạo khi bấm "Tiếp tục" ở bước 1
        findViewById(R.id.btn_create_post).setOnClickListener(v ->
                startActivity(new Intent(this, PostFlowActivity.class)));
        findViewById(R.id.row_drafts).setOnClickListener(v ->
                startActivity(new Intent(this, DraftPostsActivity.class)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload(); // tab được mở lại bằng REORDER_TO_FRONT nên tải lại mỗi lần quay về
    }

    // ---------- Tải dữ liệu ----------

    private void reload() {
        loadHeader();
        loadPage(1);
    }

    private void loadHeader() {
        postsApi.getMyStats().enqueue(new ApiCallback<PostModels.MyStats>(this) {
            @Override
            public void onSuccess(PostModels.MyStats data) {
                if (data == null) return;
                setNumber(R.id.tv_stat_total, data.totalPosts);
                setNumber(R.id.tv_stat_interested, data.interestedTotal);
                setNumber(R.id.tv_stat_active, data.activeCount);
            }

            @Override
            public void onError(String message) {
                tvRetry.setVisibility(View.VISIBLE);
            }
        });
        postsApi.listMyPosts(PostsApi.STATUS_DRAFT, 1, 1).enqueue(new ApiCallback<List<PostModels.MyPostItem>>(this) {
            @Override
            public void onSuccess(List<PostModels.MyPostItem> data) {
                if (getMeta() == null) return;
                ((TextView) findViewById(R.id.tv_drafts_count))
                        .setText(getString(R.string.my_posts_draft_count_format, getMeta().total));
            }

            @Override
            public void onError(String message) {
                // Giữ chữ "›" mặc định; bấm vào màn Bản nháp sẽ báo lỗi cụ thể
            }
        });
    }

    private void setNumber(int id, int value) {
        ((TextView) findViewById(id)).setText(String.valueOf(value));
    }

    /** Trang 1 thay toàn bộ danh sách; trang sau nối vào cuối. */
    private void loadPage(int page) {
        final int myLoad = ++loadNo;
        loading = true;
        loadFailed = false;
        tvRetry.setVisibility(View.GONE);
        tvEmpty.setVisibility(View.GONE);
        if (adapter.items.isEmpty()) progress.setVisibility(View.VISIBLE);
        postsApi.listActivePosts(page, PAGE_LIMIT).enqueue(new ApiCallback<List<PostModels.MyPostItem>>(this) {
            @Override
            public void onSuccess(List<PostModels.MyPostItem> data) {
                if (myLoad != loadNo) return;
                loading = false;
                progress.setVisibility(View.GONE);
                List<PostModels.MyPostItem> items = data == null ? new ArrayList<>() : data;
                total = getMeta() == null ? items.size() : getMeta().total;
                nextPage = page + 1;
                if (page == 1) adapter.setItems(items);
                else adapter.addItems(items);
                tvEmpty.setVisibility(adapter.items.isEmpty() ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onError(String message) {
                if (myLoad != loadNo) return;
                loading = false;
                loadFailed = true;
                nextPage = page; // "Thử lại" tải đúng trang vừa lỗi
                progress.setVisibility(View.GONE);
                tvRetry.setVisibility(View.VISIBLE);
                AppNotificationHelper.showError(BaiDangCuaToiActivity.this, message);
            }
        });
    }

    // ---------- Thao tác trên một bài ----------

    private void openRoom(PostModels.MyPostItem item) {
        startActivity(new Intent(this, ChiTietPhongActivity.class)
                .putExtra(ChiTietPhongActivity.EXTRA_POST_ID, item.postId));
    }

    private void openManage(PostModels.MyPostItem item, int screen) {
        startActivity(new Intent(this, MyPostDetailActivity.class)
                .putExtra(MyPostDetailActivity.EXTRA_POST_ID, item.postId)
                .putExtra(MyPostDetailActivity.EXTRA_SCREEN, screen));
    }

    private void openStatus(PostModels.MyPostItem item) {
        if (isApproved(item)) openManage(item, MyPostDetailActivity.SCREEN_STATUS);
        else showNeedsApproval();
    }

    private void showNeedsApproval() {
        AppNotificationHelper.showInfo(this, getString(R.string.my_post_status_needs_approval));
    }

    /** "Ẩn" / "Hiện" ngay trên thẻ. */
    private void toggleHidden(PostModels.MyPostItem item) {
        if (!isApproved(item)) {
            showNeedsApproval();
            return;
        }
        if (busy) return;
        busy = true;
        String target = MyPostUi.HIDDEN.equals(item.listingStatus) ? MyPostUi.SEARCHING : MyPostUi.HIDDEN;
        postsApi.setListingStatus(item.postId, new PostModels.ListingStatusRequest(target))
                .enqueue(new ActionCallback() {
                    @Override
                    String successMessage(PostModels.MyPost post) {
                        return getString(R.string.my_post_status_updated);
                    }
                });
    }

    private void renew(PostModels.MyPostItem item) {
        if (busy) return;
        busy = true;
        postsApi.renewPost(item.postId).enqueue(new ActionCallback() {
            @Override
            String successMessage(PostModels.MyPost post) {
                return getString(R.string.my_post_renewed, PostFormat.dayOf(post.expiresAt));
            }
        });
    }

    private abstract class ActionCallback extends ApiCallback<PostModels.MyPost> {
        ActionCallback() {
            super(BaiDangCuaToiActivity.this);
        }

        abstract String successMessage(PostModels.MyPost post);

        @Override
        public void onSuccess(PostModels.MyPost data) {
            busy = false;
            if (data != null) AppNotificationHelper.showSuccess(BaiDangCuaToiActivity.this, successMessage(data));
            reload();
        }

        @Override
        public void onError(String message) {
            busy = false;
            AppNotificationHelper.showError(BaiDangCuaToiActivity.this, message);
        }
    }

    private void showMenu(View anchor, PostModels.MyPostItem item) {
        PopupMenu popup = new PopupMenu(this, anchor);
        Menu menu = popup.getMenu();
        menu.add(R.string.my_post_action_edit).setOnMenuItemClickListener(m -> {
            openManage(item, MyPostDetailActivity.SCREEN_EDIT);
            return true;
        });
        if (isApproved(item)) {
            menu.add(R.string.btn_manage_status).setOnMenuItemClickListener(m -> {
                openStatus(item);
                return true;
            });
        }
        if (item.canRenew) {
            menu.add(R.string.my_post_renew).setOnMenuItemClickListener(m -> {
                renew(item);
                return true;
            });
        }
        menu.add(R.string.my_post_action_delete).setOnMenuItemClickListener(m -> {
            openManage(item, MyPostDetailActivity.SCREEN_DELETE);
            return true;
        });
        popup.show();
    }

    private static boolean isApproved(PostModels.MyPostItem item) {
        return MyPostUi.APPROVED.equals(item.moderationStatus);
    }

    /** Dòng phụ: lý do từ chối / chờ duyệt / hạn (khi sắp hoặc đã hết) / số người quan tâm / ngày đăng. */
    private String subLine(PostModels.MyPostItem item) {
        if (MyPostUi.REJECTED.equals(item.moderationStatus)) {
            return getString(R.string.my_post_reason, item.rejectionReason);
        }
        if (!isApproved(item)) return getString(R.string.my_post_sub_pending);
        if (item.canRenew) return getString(R.string.my_post_expires_on, PostFormat.dayOf(item.expiresAt));
        if (item.interestedCount > 0) return getString(R.string.my_post_interested, item.interestedCount);
        return getString(R.string.my_post_published_on, PostFormat.dayOf(item.firstPublishedAt));
    }

    private class PostAdapter extends RecyclerView.Adapter<PostAdapter.Holder> {
        final List<PostModels.MyPostItem> items = new ArrayList<>();

        void setItems(List<PostModels.MyPostItem> data) {
            items.clear();
            items.addAll(data);
            notifyDataSetChanged();
        }

        /** Bài vừa đổi có thể nhảy trang giữa hai lần tải: bỏ bài đã có. */
        void addItems(List<PostModels.MyPostItem> data) {
            int start = items.size();
            for (PostModels.MyPostItem item : data) {
                boolean exists = false;
                for (PostModels.MyPostItem old : items) if (old.postId.equals(item.postId)) exists = true;
                if (!exists) items.add(item);
            }
            notifyItemRangeInserted(start, items.size() - start);
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_my_post_card, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            PostModels.MyPostItem item = items.get(position);
            ImageLoader.load(h.image, item.coverImageUrl, R.drawable.bg_sample_room);
            h.status.setText(MyPostUi.statusLabel(item.moderationStatus, item.listingStatus, item.isExpired));
            h.kind.setVisibility(PostFormat.isLandlord(item.postKind) ? View.VISIBLE : View.GONE);
            h.title.setText(MyPostUi.orElse(h.itemView.getContext(), item.title, R.string.post_preview_no_title));
            h.price.setText(MyPostUi.price(h.itemView.getContext(), item.monthlyRent));
            h.address.setText(MyPostUi.orElse(h.itemView.getContext(), item.addressText,
                    R.string.post_preview_no_address));
            h.sub.setText(subLine(item));
            h.hide.setText(MyPostUi.HIDDEN.equals(item.listingStatus)
                    ? R.string.my_post_action_show : R.string.my_post_action_hide);
            // Chưa duyệt thì chưa đổi được trạng thái: làm mờ, bấm vào có giải thích
            float alpha = isApproved(item) ? 1f : 0.5f;
            h.hide.setAlpha(alpha);
            h.manage.setAlpha(alpha);

            h.itemView.setOnClickListener(v -> openManage(item, MyPostDetailActivity.SCREEN_DETAIL));
            h.view.setOnClickListener(v -> openRoom(item));
            h.edit.setOnClickListener(v -> openManage(item, MyPostDetailActivity.SCREEN_EDIT));
            h.manage.setOnClickListener(v -> openStatus(item));
            h.hide.setOnClickListener(v -> toggleHidden(item));
            h.delete.setOnClickListener(v -> openManage(item, MyPostDetailActivity.SCREEN_DELETE));
            h.menu.setOnClickListener(v -> showMenu(v, item));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final ImageView image;
            final TextView status, title, price, address, sub, hide;
            final View kind, view, edit, manage, delete, menu;

            Holder(View v) {
                super(v);
                image = v.findViewById(R.id.img_my_post);
                status = v.findViewById(R.id.tv_my_post_status);
                kind = v.findViewById(R.id.tv_my_post_kind);
                title = v.findViewById(R.id.tv_my_post_title);
                price = v.findViewById(R.id.tv_my_post_price);
                address = v.findViewById(R.id.tv_my_post_address);
                sub = v.findViewById(R.id.tv_my_post_date);
                hide = v.findViewById(R.id.btn_my_post_hide);
                view = v.findViewById(R.id.btn_my_post_view);
                edit = v.findViewById(R.id.btn_my_post_edit);
                manage = v.findViewById(R.id.btn_my_post_status);
                delete = v.findViewById(R.id.btn_my_post_delete);
                menu = v.findViewById(R.id.btn_post_menu);
            }
        }
    }
}
