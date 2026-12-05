package com.example.roomie.ui.post;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.AppCompatButton;

import com.example.roomie.R;
import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.data.discovery.DiscoveryApi;
import com.example.roomie.data.discovery.QuizModels;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiClient;
import com.example.roomie.ui.quiz.HabitQuizActivity;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Bước 6 của PostFlowActivity: bài test nếp sinh hoạt của phòng. Câu hỏi do HabitQuizActivity của C
 * hiển thị (MODE_ROOM); ở đây chỉ hiện trạng thái và nút Bắt đầu / Làm tiếp / Làm lại.
 * <p>
 * Bài nháp: chưa làm xong vẫn sang được màn xem trước (chỉ nhắc, có nút "Làm sau"); server bắt buộc khi gửi duyệt.
 * Chế độ sửa: chỉ gửi duyệt lại khi server xác nhận isCompleted = true. Không tải được trạng thái (lỗi mạng)
 * thì báo "Chưa kiểm tra được", không báo nhầm là "chưa làm xong".
 */
class RoomTestStep {

    interface Listener {
        /** HabitQuizActivity trả RESULT_OK: phòng đã làm đủ bài test. */
        void onRoomTestCompleted();
    }

    private enum Status { LOADING, ERROR, READY }

    private final AppCompatActivity activity;
    private final DiscoveryApi api;
    private final Supplier<String> postId;
    private final Listener listener;
    private final ActivityResultLauncher<Intent> quizLauncher;

    private final TextView tvStatus;
    private final ProgressBar progress;
    private final AppCompatButton btnAction;

    private Status status = Status.LOADING;
    @Nullable private QuizModels.LifestyleTest test;
    /** Thứ tự câu hỏi của bài test phòng, để "Làm tiếp" mở đúng câu đầu tiên chưa trả lời. */
    @Nullable private List<QuizModels.Question> questions;
    private int requestNo;
    private final AppCompatButton btnLater;
    @Nullable private Runnable onLater;

    /** Gọi trong onCreate của PostFlowActivity (registerForActivityResult phải đăng ký trước khi STARTED). */
    RoomTestStep(AppCompatActivity activity, Supplier<String> postId, Listener listener) {
        this.activity = activity;
        this.postId = postId;
        this.listener = listener;
        api = ApiClient.create(activity, DiscoveryApi.class);
        tvStatus = activity.findViewById(R.id.tv_room_test_status);
        progress = activity.findViewById(R.id.progress_room_test);
        btnAction = activity.findViewById(R.id.btn_room_test_action);
        btnLater = activity.findViewById(R.id.btn_room_test_later);
        btnLater.setOnClickListener(v -> {
            if (onLater != null) onLater.run();
        });

        // Activity bị hủy khi đang làm bài test (Don't keep activities) thì kết quả vẫn về đây sau khi tạo lại
        quizLauncher = activity.registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(), result -> {
                    if (result.getResultCode() == Activity.RESULT_OK) {
                        listener.onRoomTestCompleted();
                    } else {
                        reload(); // thoát giữa chừng: các câu đã trả lời vẫn được lưu
                    }
                });
        btnAction.setOnClickListener(v -> openQuiz());
        render();
    }

    /** Bước 6 vừa hiện: luôn tải lại trạng thái (có thể đã làm bài test ở nơi khác). */
    void onShown() {
        reload();
    }

    /**
     * Đã tải được trạng thái và bài test chưa xong. Đang tải / tải lỗi thì không tính là thiếu
     * (không biết chắc; server vẫn kiểm tra khi gửi duyệt).
     */
    boolean isMissing() {
        return status == Status.READY && (test == null || !test.isCompleted);
    }

    /** Nút "Làm sau" (chỉ bài nháp; chế độ sửa thì không hiện). */
    void setOnLater(@Nullable Runnable listener) {
        onLater = listener;
        render();
    }

    /** Chế độ sửa: kiểm tra trước khi gửi duyệt lại; sai thì báo và trả false. */
    boolean canContinue() {
        switch (status) {
            case LOADING:
                AppNotificationHelper.showInfo(activity, activity.getString(R.string.post_room_test_checking));
                return false;
            case ERROR:
                AppNotificationHelper.showError(activity, activity.getString(R.string.post_room_test_check_failed));
                reload();
                return false;
            default:
                if (test != null && test.isCompleted) return true;
                AppNotificationHelper.showError(activity, activity.getString(R.string.post_room_test_required));
                return false;
        }
    }

    private void reload() {
        String id = postId.get();
        if (id == null) return;
        final int myRequest = ++requestNo;
        status = Status.LOADING;
        render();
        api.getPostAnswers(id).enqueue(new ApiCallback<QuizModels.LifestyleTest>(activity) {
            @Override
            public void onSuccess(QuizModels.LifestyleTest data) {
                if (myRequest != requestNo) return; // đã có lần tải mới hơn
                test = data;
                status = data != null ? Status.READY : Status.ERROR;
                render();
            }

            @Override
            public void onError(String message) {
                if (myRequest != requestNo) return;
                status = Status.ERROR;
                render();
            }
        });
        if (questions == null) loadQuestions();
    }

    private void loadQuestions() {
        api.getQuestionnaire(DiscoveryApi.MODE_ROOM).enqueue(new ApiCallback<QuizModels.Questionnaire>(activity) {
            @Override
            public void onSuccess(QuizModels.Questionnaire data) {
                if (data != null && data.questions != null && !data.questions.isEmpty()) {
                    questions = data.questions;
                    render();
                }
            }

            @Override
            public void onError(String message) {
                // Không có thứ tự câu hỏi thì "Làm tiếp" mở từ câu 1 (đáp án cũ vẫn được điền sẵn)
            }
        });
    }

    private void openQuiz() {
        String id = postId.get();
        if (id == null) return;
        Intent intent = new Intent(activity, HabitQuizActivity.class);
        intent.putExtra(HabitQuizActivity.EXTRA_MODE, DiscoveryApi.MODE_ROOM);
        intent.putExtra(HabitQuizActivity.EXTRA_POST_ID, id);
        Long next = firstUnanswered();
        if (next != null) intent.putExtra(HabitQuizActivity.EXTRA_START_QUESTION_ID, (long) next);
        quizLauncher.launch(intent);
    }

    /** "Làm tiếp": câu đầu tiên chưa trả lời. Chưa làm / đã xong / chưa biết thứ tự câu thì null (mở từ câu 1). */
    @Nullable
    private Long firstUnanswered() {
        if (status != Status.READY || test == null || test.isCompleted || test.answeredCount == 0 || questions == null) {
            return null;
        }
        Set<Long> answered = new HashSet<>();
        for (QuizModels.Answer a : test.answers) answered.add(a.questionId);
        for (QuizModels.Question q : questions) {
            if (!answered.contains(q.questionId)) return q.questionId;
        }
        return null;
    }

    private void render() {
        progress.setVisibility(status == Status.LOADING ? View.VISIBLE : View.GONE);
        tvStatus.setOnClickListener(null);
        tvStatus.setClickable(false);
        tvStatus.setTextColor(activity.getColor(status == Status.ERROR ? R.color.roomie_error : R.color.roomie_text_secondary));
        btnAction.setEnabled(status != Status.LOADING);
        btnAction.setAlpha(status == Status.LOADING ? 0.5f : 1f);
        boolean completed = status == Status.READY && test != null && test.isCompleted;
        btnLater.setVisibility(onLater != null && !completed ? View.VISIBLE : View.GONE);

        switch (status) {
            case LOADING:
                tvStatus.setText(R.string.post_room_test_loading);
                break;
            case ERROR:
                // Không biết đã làm chưa: vẫn cho mở bài test, và chạm dòng trạng thái để tải lại
                tvStatus.setText(R.string.post_room_test_check_failed);
                tvStatus.setOnClickListener(v -> reload());
                btnAction.setText(R.string.post_room_test_open);
                break;
            default:
                int total = test != null ? test.totalQuestions : 0;
                int answered = test != null ? test.answeredCount : 0;
                if (test != null && test.isCompleted) {
                    tvStatus.setText(activity.getString(R.string.post_room_test_done, answered, total));
                    btnAction.setText(R.string.post_room_test_redo);
                } else if (answered == 0) {
                    tvStatus.setText(R.string.post_room_test_not_started);
                    btnAction.setText(R.string.post_room_test_start);
                } else {
                    tvStatus.setText(activity.getString(R.string.post_room_test_progress, answered, total));
                    btnAction.setText(R.string.post_room_test_continue);
                }
        }
    }
}
