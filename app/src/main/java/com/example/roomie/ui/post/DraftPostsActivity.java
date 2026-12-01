package com.example.roomie.ui.post;

import android.content.Intent;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.roomie.R;
import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.data.posts.PostModels;
import com.example.roomie.data.posts.PostsApi;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiClient;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/** Màn "Bản nháp bài đăng": danh sách nháp, tiếp tục chỉnh sửa, bỏ nháp. */
public class DraftPostsActivity extends AppCompatActivity {

    private static final int TOTAL_STEPS = 6;
    private static final int MAX_RESUME_STEP = 5; // giống PostFlowActivity, chờ bước 6–7
    private static final int PAGE_LIMIT = 50;     // server giới hạn 10 nháp/người nên một trang là đủ
    private static final int[] STEP_NAMES = {R.string.post_step1_name, R.string.post_step2_name,
            R.string.post_step3_name, R.string.post_step4_name, R.string.post_step5_name, R.string.post_step6_name};

    private PostsApi postsApi;
    private final DraftAdapter adapter = new DraftAdapter();
    private TextView tvEmpty;
    private ProgressBar progress;
    private boolean deleting;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_draft_posts);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_root), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        postsApi = ApiClient.create(this, PostsApi.class);
        tvEmpty = findViewById(R.id.tv_drafts_empty);
        progress = findViewById(R.id.progress_drafts);
        RecyclerView rv = findViewById(R.id.rv_drafts);
        rv.setLayoutManager(new LinearLayoutManager(this));
        rv.setAdapter(adapter);
        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadDrafts(); // quay lại từ PostFlowActivity thì tiến độ đã đổi
    }

    private void loadDrafts() {
        if (adapter.items.isEmpty()) progress.setVisibility(View.VISIBLE);
        postsApi.listMyPosts(PostsApi.STATUS_DRAFT, 1, PAGE_LIMIT)
                .enqueue(new ApiCallback<List<PostModels.MyPostItem>>(this) {
                    @Override
                    public void onSuccess(List<PostModels.MyPostItem> data) {
                        progress.setVisibility(View.GONE);
                        adapter.setItems(data == null ? new ArrayList<>() : data);
                        updateEmpty();
                    }

                    @Override
                    public void onError(String message) {
                        progress.setVisibility(View.GONE);
                        updateEmpty();
                        AppNotificationHelper.showError(DraftPostsActivity.this, message);
                    }
                });
    }

    private void updateEmpty() {
        tvEmpty.setVisibility(adapter.items.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void openDraft(PostModels.MyPostItem item) {
        Intent intent = new Intent(this, PostFlowActivity.class);
        intent.putExtra(PostFlowActivity.EXTRA_POST_ID, item.postId);
        intent.putExtra(PostFlowActivity.EXTRA_STEP, resumeStep(item));
        startActivity(intent);
    }

    private void confirmDiscard(PostModels.MyPostItem item) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.draft_discard_title)
                .setMessage(R.string.draft_discard_message)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.draft_discard_confirm, (d, w) -> discard(item))
                .show();
    }

    private void discard(PostModels.MyPostItem item) {
        if (deleting) return;
        deleting = true;
        postsApi.deletePost(item.postId).enqueue(new Callback<Void>() {
            @Override
            public void onResponse(@NonNull Call<Void> call, @NonNull Response<Void> response) {
                deleting = false;
                if (isFinishing() || isDestroyed()) return;
                // 404: nháp đã bị xóa ở nơi khác, coi như đã bỏ
                if (response.isSuccessful() || response.code() == 404) {
                    adapter.remove(item);
                    updateEmpty();
                    AppNotificationHelper.showSuccess(DraftPostsActivity.this, getString(R.string.draft_discarded));
                } else {
                    AppNotificationHelper.showError(DraftPostsActivity.this, readError(response));
                }
            }

            @Override
            public void onFailure(@NonNull Call<Void> call, @NonNull Throwable t) {
                deleting = false;
                if (isFinishing() || isDestroyed()) return;
                AppNotificationHelper.showError(DraftPostsActivity.this,
                        "Không kết nối được máy chủ. Kiểm tra mạng hoặc server rồi thử lại.");
            }
        });
    }

    private static String readError(Response<?> response) {
        try {
            if (response.errorBody() != null) {
                JsonObject error = JsonParser.parseString(response.errorBody().string())
                        .getAsJsonObject().getAsJsonObject("error");
                if (error != null && error.has("message")) return error.get("message").getAsString();
            }
        } catch (Exception ignored) {
            // body không phải JSON của backend
        }
        return "Có lỗi xảy ra (mã " + response.code() + ")";
    }

    private static int resumeStep(PostModels.MyPostItem item) {
        int step = item.draftStep == null ? 1 : item.draftStep;
        return Math.max(1, Math.min(step, MAX_RESUME_STEP));
    }

    /** "Vừa lưu" / "Hôm nay 14:05" / "Hôm qua" / "dd/MM" */
    private String savedLabel(String updatedAt) {
        Date date = parseIso(updatedAt);
        if (date == null) return "";
        long diff = System.currentTimeMillis() - date.getTime();
        if (diff < DateUtils.HOUR_IN_MILLIS) return getString(R.string.draft_saved_just_now);
        if (DateUtils.isToday(date.getTime())) {
            return getString(R.string.draft_saved_today,
                    new SimpleDateFormat("HH:mm", Locale.getDefault()).format(date));
        }
        if (DateUtils.isToday(date.getTime() + DateUtils.DAY_IN_MILLIS)) {
            return getString(R.string.draft_saved_yesterday);
        }
        return new SimpleDateFormat("dd/MM", Locale.getDefault()).format(date);
    }

    private static Date parseIso(String value) {
        if (value == null) return null;
        for (String pattern : new String[]{"yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'"}) {
            SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            try {
                return f.parse(value);
            } catch (ParseException ignored) {
                // thử mẫu tiếp theo
            }
        }
        return null;
    }

    private class DraftAdapter extends RecyclerView.Adapter<DraftAdapter.Holder> {
        final List<PostModels.MyPostItem> items = new ArrayList<>();

        void setItems(List<PostModels.MyPostItem> data) {
            items.clear();
            items.addAll(data);
            notifyDataSetChanged();
        }

        void remove(PostModels.MyPostItem item) {
            int index = items.indexOf(item);
            if (index < 0) return;
            items.remove(index);
            notifyItemRemoved(index);
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_draft_post, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            PostModels.MyPostItem item = items.get(position);
            int step = item.draftStep == null ? 1 : Math.max(1, Math.min(item.draftStep, TOTAL_STEPS));
            int percent = Math.round(step * 100f / TOTAL_STEPS);

            h.title.setText(isBlank(item.title) ? getString(R.string.draft_untitled_title) : item.title);
            h.address.setText(isBlank(item.addressText)
                    ? getString(R.string.draft_untitled_location) : item.addressText);
            h.step.setText(getString(R.string.post_step_progress, step, TOTAL_STEPS));
            h.percent.setText(getString(R.string.post_step_percent, percent));
            h.progress.setProgress(percent);
            h.sub.setText(getString(R.string.draft_sub_format,
                    getString(STEP_NAMES[step - 1]), savedLabel(item.updatedAt)));
            h.btnContinue.setOnClickListener(v -> openDraft(item));
            h.btnDiscard.setOnClickListener(v -> confirmDiscard(item));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final TextView title, address, step, percent, sub, btnDiscard;
            final ProgressBar progress;
            final View btnContinue;

            Holder(View v) {
                super(v);
                title = v.findViewById(R.id.tv_draft_title);
                address = v.findViewById(R.id.tv_draft_address);
                step = v.findViewById(R.id.tv_draft_step);
                percent = v.findViewById(R.id.tv_draft_percent);
                sub = v.findViewById(R.id.tv_draft_sub);
                progress = v.findViewById(R.id.progress_draft);
                btnContinue = v.findViewById(R.id.btn_draft_continue);
                btnDiscard = v.findViewById(R.id.btn_draft_discard);
            }
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
