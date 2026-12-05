package com.example.roomie.ui.post;

import android.app.Activity;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.roomie.R;
import com.example.roomie.common.Occupations;
import com.example.roomie.common.ImageLoader;
import com.example.roomie.data.posts.PostModels;
import com.example.roomie.data.posts.PostsApi;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.ui.media.VideoThumbs;
import com.example.roomie.data.remote.ApiResponse;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Bước 7 của PostFlowActivity: màn xem trước (đổ dữ liệu thật từ GET /me/room-posts/:postId),
 * gửi duyệt (POST .../submit) và thẻ bài ở màn đăng thành công.
 */
public class PreviewStep {

    /** Một thiếu sót trả về từ 422 POST_INCOMPLETE. */
    public static final class Issue {
        public final String field;
        public final String message;
        public final int step;

        Issue(String field, String message, int step) {
            this.field = field;
            this.message = message;
            this.step = step;
        }
    }

    interface SubmitListener {
        void onSubmitted(PostModels.MyPost post);

        /** Bài còn thiếu: đã hiện dialog danh sách, bấm một dòng thì gọi jumpToStep. */
        void onIncomplete();

        void onFailed(String message);
    }

    interface StepJumper {
        void jumpToStep(int step);
    }

    private static final String[] ROOM_TYPES =
            {"shared_room", "private_room", "apartment", "whole_house", "studio"};
    private static final int[] ROOM_TYPE_NAMES = {R.string.filter_room_shared, R.string.filter_room_private,
            R.string.filter_room_apartment, R.string.filter_room_house, R.string.filter_room_studio};

    private final AppCompatActivity activity;
    private final PostsApi api;
    private final Supplier<String> postId;
    private final StepJumper jumper;
    private final Map<String, String> amenityNames = new HashMap<>();

    // Màn xem trước
    private final ImageView ivHero;
    private final TextView tvTitle;
    private final TextView tvPrice;
    private final TextView tvAddress;
    private final TextView tvKind;
    private final TextView tvRoommates;
    private final TextView tvMoveIn;
    private final TextView tvRoomType;
    private final ChipGroup chipsAmenities;
    private final TextView tvDescription;
    private final TextView tvRequirementsTitle;
    private final TextView tvRequirements;

    // Màn đăng thành công
    private final ImageView ivSuccessThumb;
    private final TextView tvSuccessTitle;
    private final TextView tvSuccessPrice;
    private final TextView tvSuccessAddress;

    @Nullable private PostModels.MyPost previewPost;
    @Nullable private PostModels.MyPost submittedPost;
    private boolean submitting;
    private int loadNo;

    PreviewStep(AppCompatActivity activity, PostsApi api, Supplier<String> postId, StepJumper jumper) {
        this.activity = activity;
        this.api = api;
        this.postId = postId;
        this.jumper = jumper;
        ivHero = activity.findViewById(R.id.iv_preview_hero);
        tvTitle = activity.findViewById(R.id.tv_preview_title);
        tvPrice = activity.findViewById(R.id.tv_preview_price);
        tvAddress = activity.findViewById(R.id.tv_preview_address);
        tvKind = activity.findViewById(R.id.tv_preview_badge_kind);
        tvRoommates = activity.findViewById(R.id.tv_preview_badge_roommates);
        tvMoveIn = activity.findViewById(R.id.tv_preview_badge_move_in);
        tvRoomType = activity.findViewById(R.id.tv_preview_badge_room_type);
        chipsAmenities = activity.findViewById(R.id.chip_group_preview_amenities);
        tvDescription = activity.findViewById(R.id.tv_preview_description);
        tvRequirementsTitle = activity.findViewById(R.id.tv_req_title);
        tvRequirements = activity.findViewById(R.id.tv_preview_requirements);

        ivSuccessThumb = activity.findViewById(R.id.iv_success_card_thumb);
        tvSuccessTitle = activity.findViewById(R.id.tv_success_title);
        tvSuccessPrice = activity.findViewById(R.id.tv_success_price);
        tvSuccessAddress = activity.findViewById(R.id.tv_success_address);
    }

    /** Tên tiện ích từ GET /amenities (bước 2 đã tải); chưa có thì hiện mã. */
    void setAmenities(List<PostModels.Amenity> amenities) {
        for (PostModels.Amenity a : amenities) amenityNames.put(a.code, a.name);
        if (previewPost != null) bindAmenities(previewPost);
    }

    boolean isSubmitting() {
        return submitting;
    }

    boolean hasSubmittedPost() {
        return submittedPost != null;
    }

    // ---------- Màn xem trước ----------

    /** Mỗi lần mở màn xem trước: tải lại để luôn đúng dữ liệu trên server. */
    void loadPreview() {
        String id = postId.get();
        if (id == null) return;
        final int myLoad = ++loadNo;
        tvTitle.setText(R.string.post_preview_loading);
        tvTitle.setOnClickListener(null);
        api.getMyPost(id).enqueue(new ApiCallback<PostModels.MyPost>(activity) {
            @Override
            public void onSuccess(PostModels.MyPost data) {
                if (myLoad != loadNo || data == null) return;
                previewPost = data;
                bindPreview(data);
            }

            @Override
            public void onError(String message) {
                if (myLoad != loadNo) return;
                tvTitle.setText(R.string.post_preview_load_failed);
                tvTitle.setOnClickListener(v -> loadPreview());
            }
        });
    }

    private void bindPreview(PostModels.MyPost p) {
        ImageLoader.load(ivHero, coverUrl(p), R.drawable.bg_sample_room);
        tvTitle.setOnClickListener(null);
        tvTitle.setText(orElse(p.title, R.string.post_preview_no_title));
        tvPrice.setText(priceText(p));
        tvAddress.setText(orElse(p.addressText, R.string.post_preview_no_address));

        boolean landlord = PostFormat.isLandlord(p.postKind);
        tvKind.setVisibility(landlord ? View.VISIBLE : View.GONE);
        int roommates = p.seekingRoommates != null ? p.seekingRoommates : 1;
        int occupants = p.currentOccupants != null ? p.currentOccupants : 0;
        if (landlord) {
            tvRoommates.setText(activity.getString(R.string.post_preview_slots, roommates));
        } else if (occupants > 0) {
            // Giống màn chi tiết phòng: chỉ nêu số người đang ở khi > 0
            tvRoommates.setText(activity.getString(R.string.post_preview_roommates_with_current, roommates, occupants));
        } else {
            tvRoommates.setText(activity.getString(R.string.post_preview_roommates, roommates));
        }
        tvRequirementsTitle.setText(landlord ? R.string.section_tenant_requirements
                : R.string.section_roommate_requirements);
        tvMoveIn.setText(p.availableFrom != null
                ? activity.getString(R.string.post_preview_move_in, PostFormat.displayDate(p.availableFrom))
                : activity.getString(R.string.post_preview_move_in_now));
        String roomType = roomTypeName(p.roomType);
        tvRoomType.setText(roomType);
        tvRoomType.setVisibility(roomType == null ? View.GONE : View.VISIBLE);

        bindAmenities(p);
        VideoThumbs.bind(activity, activity.findViewById(R.id.ll_preview_videos),
                activity.findViewById(R.id.layout_preview_videos), p.videos); // B6
        tvDescription.setText(orElse(p.description, R.string.post_preview_no_description));
        tvRequirements.setText(requirementsText(p));
    }

    private void bindAmenities(PostModels.MyPost p) {
        chipsAmenities.removeAllViews();
        List<String> codes = p.amenityCodes != null ? p.amenityCodes : new ArrayList<>();
        if (codes.isEmpty()) {
            chipsAmenities.addView(chip(activity.getString(R.string.post_preview_no_amenities)));
            return;
        }
        for (String code : codes) {
            String name = amenityNames.get(code);
            chipsAmenities.addView(chip(name != null ? name : code));
        }
    }

    private Chip chip(String text) {
        // Chip chỉ để hiển thị: không bấm, không chọn
        Chip chip = (Chip) LayoutInflater.from(activity).inflate(R.layout.item_amenity_chip, chipsAmenities, false);
        chip.setText(text);
        chip.setCheckable(false);
        chip.setClickable(false);
        chip.setFocusable(false);
        return chip;
    }

    /** "Giới tính: Nữ · Đối tượng: Sinh viên · Không hút thuốc" + mong muốn (xuống dòng). */
    private String requirementsText(PostModels.MyPost p) {
        List<String> parts = new ArrayList<>();
        if ("female".equals(p.preferredGender)) {
            parts.add(activity.getString(R.string.post_preview_req_gender, activity.getString(R.string.chip_female)));
        } else if ("male".equals(p.preferredGender)) {
            parts.add(activity.getString(R.string.post_preview_req_gender, activity.getString(R.string.chip_male)));
        }
        String occupations = Occupations.join(activity,
                Occupations.fromApi(p.preferredOccupations, p.preferredOccupation));
        if (!occupations.isEmpty()) {
            parts.add(activity.getString(R.string.post_preview_req_occupation, occupations));
        }
        if (Boolean.FALSE.equals(p.smokingAllowed)) parts.add(activity.getString(R.string.chip_no_smoking));

        StringBuilder sb = new StringBuilder(TextUtils.join(" · ", parts));
        if (!isBlank(p.roommateExpectations)) {
            if (sb.length() > 0) sb.append("\n");
            sb.append(p.roommateExpectations.trim());
        }
        return sb.length() > 0 ? sb.toString() : activity.getString(R.string.post_preview_req_none);
    }

    // ---------- Gửi duyệt ----------

    /** PostFlowActivity gọi sau khi đã lưu xong mọi thay đổi bước 1–4. */
    void submit(SubmitListener listener) {
        String id = postId.get();
        if (id == null || submitting) return;
        submitting = true;
        api.submitPost(id).enqueue(new SubmitCallback(activity) {
            @Override
            protected void onSubmitted(PostModels.MyPost post) {
                submitting = false;
                submittedPost = post;
                bindSuccess(post);
                listener.onSubmitted(post);
            }

            @Override
            protected void onIncomplete(List<Issue> issues) {
                submitting = false;
                showIssues(issues);
                listener.onIncomplete();
            }

            @Override
            protected void onError(String message) {
                submitting = false;
                listener.onFailed(message);
            }
        });
    }

    /** Dialog liệt kê mọi thiếu sót; bấm một dòng thì nhảy tới bước đó. */
    private void showIssues(List<Issue> issues) {
        List<String> lines = new ArrayList<>();
        for (Issue i : issues) lines.add(activity.getString(R.string.post_submit_issue, i.step, i.message));
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_list_item_1, lines);
        new AlertDialog.Builder(activity)
                .setTitle(R.string.post_submit_incomplete_title)
                .setAdapter(adapter, (d, which) -> jumper.jumpToStep(issues.get(which).step))
                .setNegativeButton(R.string.post_submit_close, null)
                .show();
    }

    // ---------- Màn đăng thành công ----------

    /** Activity được tạo lại ở màn đăng thành công: tải lại thẻ bài. */
    void loadSuccess() {
        String id = postId.get();
        if (id == null) return;
        api.getMyPost(id).enqueue(new ApiCallback<PostModels.MyPost>(activity) {
            @Override
            public void onSuccess(PostModels.MyPost data) {
                if (data == null) return;
                submittedPost = data;
                bindSuccess(data);
            }

            @Override
            public void onError(String message) {
                // Thẻ chỉ để xem; lỗi thì để trống, các nút vẫn dùng được
            }
        });
    }

    private void bindSuccess(PostModels.MyPost p) {
        ImageLoader.load(ivSuccessThumb, coverUrl(p), R.drawable.bg_sample_room);
        tvSuccessTitle.setText(orElse(p.title, R.string.post_preview_no_title));
        tvSuccessPrice.setText(priceText(p));
        tvSuccessAddress.setText(orElse(p.addressText, R.string.post_preview_no_address));
    }

    // ---------- tiện ích ----------

    @Nullable
    private static String coverUrl(PostModels.MyPost p) {
        if (p.images == null || p.images.isEmpty()) return null;
        for (PostModels.PostImage img : p.images) if (img.isCover) return img.imageUrl;
        return p.images.get(0).imageUrl;
    }

    private String priceText(PostModels.MyPost p) {
        return p.monthlyRent != null && p.monthlyRent > 0
                ? activity.getString(R.string.post_preview_price, PostFormat.groupThousands(p.monthlyRent))
                : activity.getString(R.string.post_preview_no_price);
    }

    @Nullable
    private String roomTypeName(@Nullable String code) {
        for (int i = 0; i < ROOM_TYPES.length; i++) {
            if (ROOM_TYPES[i].equals(code)) return activity.getString(ROOM_TYPE_NAMES[i]);
        }
        return null;
    }

    private String orElse(@Nullable String value, int fallbackRes) {
        return isBlank(value) ? activity.getString(fallbackRes) : value;
    }

    private static boolean isBlank(@Nullable String s) {
        return s == null || s.trim().isEmpty();
    }

    /**
     * Callback riêng cho submit: ApiCallback (dùng chung) chỉ đọc details[0], còn ở đây cần đủ
     * danh sách { field, message, step } của 422 POST_INCOMPLETE.
     */
    public abstract static class SubmitCallback implements Callback<ApiResponse<PostModels.MyPost>> {
        private final Activity activity;

        protected SubmitCallback(Activity activity) {
            this.activity = activity;
        }

        protected abstract void onSubmitted(PostModels.MyPost post);

        protected abstract void onIncomplete(List<Issue> issues);

        protected abstract void onError(String message);

        @Override
        public void onResponse(@NonNull Call<ApiResponse<PostModels.MyPost>> call,
                               @NonNull Response<ApiResponse<PostModels.MyPost>> response) {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            if (response.isSuccessful() && response.body() != null && response.body().data != null) {
                onSubmitted(response.body().data);
                return;
            }
            String message = "Có lỗi xảy ra (mã " + response.code() + ")";
            try {
                if (response.errorBody() != null) {
                    JsonObject error = JsonParser.parseString(response.errorBody().string())
                            .getAsJsonObject().getAsJsonObject("error");
                    if (error != null) {
                        List<Issue> issues = parseIssues(error);
                        if ("POST_INCOMPLETE".equals(str(error, "code")) && !issues.isEmpty()) {
                            onIncomplete(issues);
                            return;
                        }
                        String m = !issues.isEmpty() ? issues.get(0).message : str(error, "message");
                        if (m != null) message = m;
                    }
                }
            } catch (Exception ignored) {
                // body không phải JSON của backend: giữ thông báo chung
            }
            onError(message);
        }

        @Override
        public void onFailure(@NonNull Call<ApiResponse<PostModels.MyPost>> call, @NonNull Throwable t) {
            if (activity.isFinishing() || activity.isDestroyed() || call.isCanceled()) return;
            onError("Không kết nối được máy chủ. Kiểm tra mạng hoặc server rồi thử lại.");
        }

        static List<Issue> parseIssues(JsonObject error) {
            List<Issue> issues = new ArrayList<>();
            JsonElement details = error.get("details");
            if (details == null || !details.isJsonArray()) return issues;
            JsonArray arr = details.getAsJsonArray();
            for (JsonElement e : arr) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                String message = str(o, "message");
                if (message == null) continue;
                int step = o.has("step") && o.get("step").isJsonPrimitive() ? o.get("step").getAsInt() : 0;
                issues.add(new Issue(str(o, "field"), message, step));
            }
            return issues;
        }

        @Nullable
        private static String str(JsonObject o, String key) {
            JsonElement e = o.get(key);
            return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
        }
    }
}
