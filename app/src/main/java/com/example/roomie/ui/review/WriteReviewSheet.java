package com.example.roomie.ui.review;

import android.app.Activity;
import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.RatingBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentManager;

import com.example.roomie.R;
import com.example.roomie.data.posts.PostModels;
import com.example.roomie.data.posts.PostsApi;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiClient;
import com.example.roomie.data.remote.ApiResponse;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import retrofit2.Call;

/**
 * B5: bottom sheet viết / sửa đánh giá. Là Fragment nên xoay màn hình vẫn còn, giữ số sao và chữ đang gõ
 * (RatingBar và ô nhận xét có id nên tự lưu trạng thái). Kết quả báo về activity qua Fragment Result API:
 * key {@link #RESULT_KEY}, bundle có {@link #RESULT_ACTION}.
 */
public class WriteReviewSheet extends BottomSheetDialogFragment {

    static final String TAG = "write_review";
    static final String RESULT_KEY = "review_result";
    static final String RESULT_ACTION = "action";
    static final String RESULT_MESSAGE = "message";
    static final String ACTION_CREATED = "created";
    static final String ACTION_UPDATED = "updated";
    static final String ACTION_DELETED = "deleted";
    /** 403: bài của mình (dự phòng khi màn gọi không truyền EXTRA_IS_OWN_POST). */
    static final String ACTION_OWN_POST = "own_post";
    /** 409 REVIEW_HIDDEN: đánh giá đã bị admin ẩn. */
    static final String ACTION_HIDDEN = "hidden";

    private static final String ARG_POST_ID = "post_id";
    private static final String ARG_EXISTING = "existing";
    private static final String ARG_RATING = "rating";
    private static final String ARG_COMMENT = "comment";

    private RatingBar ratingBar;
    private EditText etComment;
    private TextView tvRatingError;
    private TextView tvError;
    private View btnSubmit;
    private View btnDelete;
    @Nullable private Call<?> call;

    /** mine = null: viết mới; khác null: điền sẵn để sửa, có nút Xóa. */
    static WriteReviewSheet newInstance(String postId, @Nullable PostModels.Review mine) {
        Bundle args = new Bundle();
        args.putString(ARG_POST_ID, postId);
        args.putBoolean(ARG_EXISTING, mine != null);
        if (mine != null) {
            args.putInt(ARG_RATING, mine.rating);
            args.putString(ARG_COMMENT, mine.comment);
        }
        WriteReviewSheet sheet = new WriteReviewSheet();
        sheet.setArguments(args);
        return sheet;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
        // Mở hết chiều cao để bàn phím không che nút Gửi
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.getBehavior().setSkipCollapsed(true);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        return dialog;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.layout_write_review, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Bundle args = requireArguments();
        boolean existing = args.getBoolean(ARG_EXISTING);

        ratingBar = view.findViewById(R.id.rb_write_review);
        etComment = view.findViewById(R.id.et_review_comment);
        tvRatingError = view.findViewById(R.id.tv_rating_error);
        tvError = view.findViewById(R.id.tv_review_sheet_error);
        btnSubmit = view.findViewById(R.id.btn_submit_review);
        btnDelete = view.findViewById(R.id.btn_delete_review);

        ((TextView) view.findViewById(R.id.tv_review_sheet_title)).setText(
                existing ? R.string.review_sheet_title_edit : R.string.review_sheet_title_new);
        // Chỉ điền sẵn lần đầu; xoay màn hình thì giữ nội dung người dùng đang sửa
        if (savedInstanceState == null && existing) {
            ratingBar.setRating(args.getInt(ARG_RATING));
            etComment.setText(args.getString(ARG_COMMENT));
        }
        ratingBar.setOnRatingBarChangeListener((bar, rating, fromUser) -> {
            if (rating >= 1) tvRatingError.setVisibility(View.GONE);
        });
        ratingBar.setOnTouchListener(this::onRatingTouch);
        btnSubmit.setOnClickListener(v -> submit());
        btnDelete.setVisibility(existing ? View.VISIBLE : View.GONE);
        btnDelete.setOnClickListener(v -> confirmDelete());
    }

    /**
     * RatingBar mặc định cộng thêm 0.6 vào vị trí chạm rồi làm tròn, nên chạm mép phải một sao
     * bị tính thành sao kế tiếp (lệch tùy máy theo mật độ màn hình / cảm biến). Tự tính: chạm vào
     * vùng của sao thứ i thì ra đúng i sao. Chỉ chốt khi nhấc tay; TalkBack/bàn phím vẫn dùng cơ chế gốc.
     */
    private boolean onRatingTouch(View v, MotionEvent event) {
        RatingBar bar = (RatingBar) v;
        if (bar.isIndicator()) return true;
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            int stars = bar.getNumStars();
            float usable = bar.getWidth() - bar.getPaddingLeft() - bar.getPaddingRight();
            if (usable > 0 && stars > 0) {
                float x = event.getX() - bar.getPaddingLeft();
                int picked = (int) Math.floor(x / (usable / stars)) + 1;
                bar.setRating(Math.max(1, Math.min(stars, picked)));
            }
            v.performClick();
        }
        return true;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // Server có thể đã nhận request; không hủy để kết quả vẫn tới (báo qua FragmentManager của activity)
        call = null;
    }

    private void submit() {
        if (call != null) return;
        int rating = Math.round(ratingBar.getRating());
        if (rating < 1) {
            tvRatingError.setVisibility(View.VISIBLE);
            return;
        }
        String comment = ReviewFormat.cleanComment(etComment.getText().toString());
        if (comment != null && comment.length() > ReviewFormat.MAX_COMMENT) {
            showError(getString(R.string.review_comment_too_long, ReviewFormat.MAX_COMMENT));
            return;
        }
        boolean existing = requireArguments().getBoolean(ARG_EXISTING);
        Activity activity = requireActivity();
        FragmentManager fm = getParentFragmentManager();
        setBusy(true);
        Call<ApiResponse<PostModels.Review>> c = ApiClient.create(activity, PostsApi.class)
                .putMyReview(postId(), new PostModels.ReviewRequest(rating, comment));
        call = c;
        c.enqueue(new ApiCallback<PostModels.Review>(activity) {
            @Override
            public void onSuccess(PostModels.Review data) {
                finish(fm, existing ? ACTION_UPDATED : ACTION_CREATED, null);
            }

            @Override
            public void onError(String message) {
                if (getHttpStatus() == 403) finish(fm, ACTION_OWN_POST, message);
                else if (ReviewCalls.CODE_REVIEW_HIDDEN.equals(getErrorCode())) finish(fm, ACTION_HIDDEN, message);
                else failed(message);
            }
        });
    }

    private void confirmDelete() {
        if (call != null) return;
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.review_delete_confirm_title)
                .setMessage(R.string.review_delete_confirm)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.review_delete, (d, w) -> delete())
                .show();
    }

    private void delete() {
        if (call != null || !isAdded()) return;
        Activity activity = requireActivity();
        FragmentManager fm = getParentFragmentManager();
        setBusy(true);
        call = ReviewCalls.deleteMine(activity, ApiClient.create(activity, PostsApi.class), postId(),
                new ReviewCalls.DeleteListener() {
                    @Override
                    public void onDeleted() {
                        finish(fm, ACTION_DELETED, null);
                    }

                    @Override
                    public void onError(String message, @Nullable String code) {
                        if (ReviewCalls.CODE_REVIEW_HIDDEN.equals(code)) finish(fm, ACTION_HIDDEN, message);
                        else failed(message);
                    }
                });
    }

    /** Báo kết quả cho activity rồi đóng sheet (sheet có thể đã bị người dùng đóng trong lúc chờ). */
    private void finish(FragmentManager fm, String action, @Nullable String message) {
        call = null;
        Bundle result = new Bundle();
        result.putString(RESULT_ACTION, action);
        result.putString(RESULT_MESSAGE, message);
        fm.setFragmentResult(RESULT_KEY, result); // activity chưa ở STARTED thì được giữ lại tới khi nhận
        if (isAdded() && !isStateSaved()) dismiss();
    }

    private void failed(String message) {
        call = null;
        if (getView() == null) return;
        setBusy(false);
        showError(message);
    }

    private void showError(String message) {
        tvError.setText(message);
        tvError.setVisibility(View.VISIBLE);
    }

    private void setBusy(boolean busy) {
        if (busy) tvError.setVisibility(View.GONE);
        for (View v : new View[]{btnSubmit, btnDelete}) {
            v.setEnabled(!busy);
            v.setAlpha(busy ? 0.5f : 1f);
        }
        ratingBar.setIsIndicator(busy);
        etComment.setEnabled(!busy);
    }

    private String postId() {
        return requireArguments().getString(ARG_POST_ID);
    }
}
