package com.example.roomie.ui.review;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.roomie.data.posts.PostsApi;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/** B5: phần gọi API đánh giá dùng chung cho màn danh sách và bottom sheet. */
final class ReviewCalls {

    static final String NETWORK_ERROR = "Không kết nối được máy chủ. Kiểm tra mạng hoặc server rồi thử lại.";
    static final String CODE_REVIEW_HIDDEN = "REVIEW_HIDDEN";

    private ReviewCalls() {}

    interface DeleteListener {
        void onDeleted();

        /** code: mã lỗi backend (vd. REVIEW_HIDDEN), null nếu lỗi mạng hoặc không đọc được. */
        void onError(String message, @Nullable String code);
    }

    /** DELETE /reviews/me (204, không có body nên không dùng ApiCallback). 404 coi như đã xóa. */
    static Call<Void> deleteMine(Activity activity, PostsApi api, String postId, DeleteListener listener) {
        Call<Void> call = api.deleteMyReview(postId);
        call.enqueue(new Callback<Void>() {
            @Override
            public void onResponse(@NonNull Call<Void> c, @NonNull Response<Void> response) {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (response.isSuccessful() || response.code() == 404) {
                    listener.onDeleted();
                } else {
                    ApiError error = readError(response);
                    listener.onError(error.message, error.code);
                }
            }

            @Override
            public void onFailure(@NonNull Call<Void> c, @NonNull Throwable t) {
                if (activity.isFinishing() || activity.isDestroyed() || c.isCanceled()) return;
                listener.onError(NETWORK_ERROR, null);
            }
        });
        return call;
    }

    /** Lỗi backend { error: { code, message, details } }; body lỗi chỉ đọc được một lần nên đọc cả hai cùng lúc. */
    static final class ApiError {
        final String message;
        @Nullable final String code;

        ApiError(String message, @Nullable String code) {
            this.message = message;
            this.code = code;
        }
    }

    static ApiError readError(Response<?> response) {
        String message = null;
        String code = null;
        try {
            if (response.errorBody() != null) {
                JsonObject error = JsonParser.parseString(response.errorBody().string())
                        .getAsJsonObject().getAsJsonObject("error");
                if (error != null) {
                    if (error.has("code")) code = error.get("code").getAsString();
                    if (error.has("details") && error.get("details").isJsonArray()
                            && error.getAsJsonArray("details").size() > 0) {
                        JsonObject first = error.getAsJsonArray("details").get(0).getAsJsonObject();
                        if (first.has("message")) message = first.get("message").getAsString();
                    }
                    if (message == null && error.has("message")) message = error.get("message").getAsString();
                }
            }
        } catch (Exception ignored) {
            // body không phải JSON của backend
        }
        return new ApiError(message != null ? message : "Có lỗi xảy ra (mã " + response.code() + ")", code);
    }
}
