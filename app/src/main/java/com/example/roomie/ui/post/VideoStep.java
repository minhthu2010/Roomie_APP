package com.example.roomie.ui.post;

import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Space;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.Effect;
import androidx.media3.effect.Presentation;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.DefaultEncoderFactory;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;
import androidx.media3.transformer.VideoEncoderSettings;

import com.bumptech.glide.Glide;
import com.example.roomie.R;
import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.common.ImageLoader;
import com.example.roomie.data.posts.PostModels;
import com.example.roomie.data.posts.PostsApi;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiResponse;
import com.example.roomie.ui.media.VideoFormat;
import com.example.roomie.ui.media.VideoPlayerActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import okio.BufferedSink;
import okio.Okio;
import okio.Source;
import retrofit2.Call;

/**
 * B6: mục Video ở bước 5 (tối đa 3, không bắt buộc). Mỗi lần xử lý MỘT video:
 * chọn (PickVisualMedia VideoOnly) → đọc thời lượng / kích thước (MediaMetadataRetriever, luồng nền; > 120 giây thì báo lỗi)
 * → nén bằng Media3 Transformer (H.264/AAC, cạnh ngắn 720, 2,5 Mbps, HDR tone-map về SDR)
 * → lấy khung hình làm thumbnail JPEG → tải lên có % tiến độ. Đang làm thì hủy được; lỗi tải thì thử lại hoặc bỏ;
 * video đã lưu bấm để phát, ✕ để xóa. File tạm ở cacheDir/post_video, dọn sau khi xong / bỏ / đóng màn.
 * Như ảnh: thay đổi gửi lên server ngay, không đi qua PATCH của PostForm.
 */
class VideoStep {

    private static final String CACHE_DIR = "post_video";
    private static final long PROGRESS_POLL_MS = 300;
    private static final int THUMB_MAX_SIDE = 720;
    private static final int THUMB_QUALITY = 80;
    private static final MediaType VIDEO_MP4 = MediaType.get("video/mp4");
    private static final MediaType IMAGE_JPEG = MediaType.get("image/jpeg");
    private static final MediaType TEXT = MediaType.get("text/plain; charset=utf-8");

    private enum State { PREPARING, COMPRESSING, UPLOADING, FAILED }

    /** Video đang xử lý (chưa lưu trên server). */
    private static final class Pending {
        final Uri uri;
        State state = State.PREPARING;
        int percent;
        int durationSec;
        @Nullable File video;     // đã nén
        @Nullable File thumbnail; // JPEG

        Pending(Uri uri) {
            this.uri = uri;
        }
    }

    private final AppCompatActivity activity;
    private final PostsApi api;
    private final Supplier<String> postId;
    private final Runnable onRequiresReapproval;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final File cacheDir;
    private final TextView tvCount;
    private final LinearLayout row;
    private final ActivityResultLauncher<PickVisualMediaRequest> pickLauncher;

    private final List<PostModels.PostVideo> saved = new ArrayList<>();
    @Nullable private Pending pending;
    @Nullable private Transformer transformer;
    @Nullable private Call<?> uploadCall;
    @Nullable private View pendingView;
    private boolean apiBusy;   // đang xóa video đã lưu
    private boolean destroyed;

    private final Runnable pollProgress = new Runnable() {
        private final ProgressHolder holder = new ProgressHolder();

        @Override
        public void run() {
            Pending p = pending;
            if (transformer == null || p == null || p.state != State.COMPRESSING) return;
            if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                p.percent = holder.progress;
                updatePendingView();
            }
            main.postDelayed(this, PROGRESS_POLL_MS);
        }
    };

    VideoStep(AppCompatActivity activity, PostsApi api, Supplier<String> postId, Runnable onRequiresReapproval) {
        this.activity = activity;
        this.api = api;
        this.postId = postId;
        this.onRequiresReapproval = onRequiresReapproval;
        cacheDir = new File(activity.getCacheDir(), CACHE_DIR);
        tvCount = activity.findViewById(R.id.tv_video_count);
        row = activity.findViewById(R.id.ll_post_videos);
        // Đăng ký trong onCreate của activity
        pickLauncher = activity.registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), this::onPicked);
        clearCache(); // file còn sót từ lần trước (app bị đóng giữa chừng)
        render();
    }

    // ---------- PostFlowActivity gọi ----------

    void fill(@Nullable List<PostModels.PostVideo> videos) {
        saved.clear();
        if (videos != null) saved.addAll(videos);
        render();
    }

    /** Đang đọc / nén / tải, hoặc đang xóa video đã lưu. */
    boolean isBusy() {
        return apiBusy || (pending != null && pending.state != State.FAILED);
    }

    /** Còn video chưa lưu (đang xử lý hoặc lỗi): thoát thì mất. */
    boolean hasUnsaved() {
        return pending != null;
    }

    /** Trước "Tiếp tục": video không bắt buộc, chỉ chặn khi đang xử lý hoặc tải lỗi chưa xử lý. */
    boolean validateForNext() {
        Integer error = null;
        if (isBusy()) error = R.string.post_video_processing;
        else if (hasUnsaved()) error = R.string.post_video_failed_pending;
        if (error != null) AppNotificationHelper.showError(activity, activity.getString(error));
        return error == null;
    }

    void onDestroy() {
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        if (transformer != null) transformer.cancel();
        if (uploadCall != null) uploadCall.cancel();
        clearCache();
    }

    // ---------- Chọn và đọc video ----------

    private void openPicker() {
        if (saved.size() >= VideoFormat.MAX_VIDEOS) {
            AppNotificationHelper.showInfo(activity, activity.getString(R.string.post_video_full, VideoFormat.MAX_VIDEOS));
            return;
        }
        if (pending != null || apiBusy) {
            AppNotificationHelper.showInfo(activity, activity.getString(R.string.post_video_busy));
            return;
        }
        pickLauncher.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.VideoOnly.INSTANCE).build());
    }

    private void onPicked(@Nullable Uri uri) {
        if (uri == null || destroyed || pending != null) return;
        Pending p = new Pending(uri);
        pending = p;
        render();
        worker.execute(() -> {
            long durationMs = -1;
            int width = 0;
            int height = 0;
            int rotation = 0;
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(activity, uri);
                durationMs = parse(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                width = (int) parse(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                height = (int) parse(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                rotation = (int) parse(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
            } catch (RuntimeException ignored) {
                // file hỏng / không phải video: durationMs = -1
            } finally {
                release(r);
            }
            final long ms = durationMs;
            final int w = width;
            final int h = height;
            final int rot = rotation;
            main.post(() -> {
                if (destroyed || pending != p) return;
                if (ms <= 0) {
                    drop(p, activity.getString(R.string.post_video_unreadable));
                } else if (VideoFormat.isTooLong(ms)) {
                    drop(p, activity.getString(R.string.post_video_too_long, VideoFormat.duration(VideoFormat.durationSec(ms))));
                } else {
                    p.durationSec = VideoFormat.durationSec(ms);
                    compress(p, w, h, rot);
                }
            });
        });
    }

    private static long parse(@Nullable String value) {
        try {
            return value == null ? 0 : Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static void release(MediaMetadataRetriever r) {
        try {
            r.release();
        } catch (IOException | RuntimeException ignored) {
            // không quan trọng
        }
    }

    // ---------- Nén (Media3 Transformer) ----------

    private void compress(Pending p, int width, int height, int rotation) {
        if (!cacheDir.exists() && !cacheDir.mkdirs()) {
            drop(p, activity.getString(R.string.post_video_compress_failed));
            return;
        }
        p.state = State.COMPRESSING;
        p.percent = 0;
        p.video = new File(cacheDir, UUID.randomUUID() + ".mp4");
        updatePendingView();

        List<Effect> videoEffects = new ArrayList<>();
        int targetHeight = VideoFormat.targetHeight(width, height, rotation);
        if (targetHeight > 0) videoEffects.add(Presentation.createForHeight(targetHeight)); // nhỏ hơn 720p: giữ nguyên
        EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(p.uri))
                .setEffects(new Effects(Collections.<AudioProcessor>emptyList(), videoEffects))
                .build();
        // HDR (điện thoại mới quay HDR10 / HLG) chuyển về SDR để mọi máy phát đúng màu
        Composition composition = new Composition.Builder(new EditedMediaItemSequence.Builder(item).build())
                .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
                .build();

        Transformer t = new Transformer.Builder(activity)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(new DefaultEncoderFactory.Builder(activity)
                        .setRequestedVideoEncoderSettings(new VideoEncoderSettings.Builder()
                                .setBitrate(VideoFormat.VIDEO_BITRATE).build())
                        .build())
                .addListener(new Transformer.Listener() {
                    @Override
                    public void onCompleted(@NonNull Composition c, @NonNull ExportResult result) {
                        transformer = null;
                        main.removeCallbacks(pollProgress);
                        if (destroyed || pending != p) {
                            deleteFiles(p);
                            return;
                        }
                        makeThumbnail(p);
                    }

                    @Override
                    public void onError(@NonNull Composition c, @NonNull ExportResult result,
                                        @NonNull ExportException exception) {
                        transformer = null;
                        main.removeCallbacks(pollProgress);
                        if (destroyed || pending != p) {
                            deleteFiles(p);
                            return;
                        }
                        // Không tự tải file gốc: chỉ báo lỗi và dọn file tạm
                        drop(p, activity.getString(R.string.post_video_compress_failed));
                    }
                })
                .build();
        transformer = t;
        t.start(composition, p.video.getAbsolutePath());
        main.postDelayed(pollProgress, PROGRESS_POLL_MS);
    }

    /** Khung hình ở giây thứ 1 (hoặc giữa video nếu ngắn hơn) của file đã nén → JPEG, cạnh dài ≤ 720px. */
    private void makeThumbnail(Pending p) {
        File video = p.video;
        if (video == null || video.length() > VideoFormat.MAX_SIZE_BYTES) {
            drop(p, activity.getString(R.string.post_video_too_big));
            return;
        }
        File thumb = new File(cacheDir, UUID.randomUUID() + ".jpg");
        worker.execute(() -> {
            boolean ok = false;
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(video.getAbsolutePath());
                long atUs = Math.min(1_000_000L, p.durationSec * 500_000L);
                Bitmap frame = r.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (frame != null) {
                    Bitmap scaled = scaleDown(frame);
                    try (OutputStream out = new FileOutputStream(thumb)) {
                        ok = scaled.compress(Bitmap.CompressFormat.JPEG, THUMB_QUALITY, out);
                    }
                    if (scaled != frame) scaled.recycle();
                    frame.recycle();
                }
            } catch (IOException | RuntimeException ignored) {
                ok = false;
            } finally {
                release(r);
            }
            final boolean done = ok;
            main.post(() -> {
                if (destroyed || pending != p) {
                    PhotoCompressor.deleteQuietly(thumb);
                    return;
                }
                p.thumbnail = thumb;
                if (!done) {
                    drop(p, activity.getString(R.string.post_video_compress_failed));
                    return;
                }
                upload(p);
            });
        });
    }

    private static Bitmap scaleDown(Bitmap src) {
        int longSide = Math.max(src.getWidth(), src.getHeight());
        if (longSide <= THUMB_MAX_SIDE) return src;
        float scale = THUMB_MAX_SIDE / (float) longSide;
        return Bitmap.createScaledBitmap(src, Math.round(src.getWidth() * scale), Math.round(src.getHeight() * scale), true);
    }

    // ---------- Tải lên ----------

    private void upload(Pending p) {
        String id = postId.get();
        if (id == null || p.video == null || p.thumbnail == null) {
            failed(p, null);
            return;
        }
        p.state = State.UPLOADING;
        p.percent = 0;
        updatePendingView();
        MultipartBody.Part video = MultipartBody.Part.createFormData("video", "video.mp4",
                new ProgressBody(p.video, VIDEO_MP4, percent -> main.post(() -> {
                    if (pending == p && p.state == State.UPLOADING && percent != p.percent) {
                        p.percent = percent;
                        updatePendingView();
                    }
                })));
        MultipartBody.Part thumbnail = MultipartBody.Part.createFormData("thumbnail", "thumbnail.jpg",
                RequestBody.create(p.thumbnail, IMAGE_JPEG));
        Call<ApiResponse<PostModels.VideosResult>> call = api.uploadVideo(id, video, thumbnail,
                RequestBody.create(String.valueOf(p.durationSec), TEXT));
        uploadCall = call;
        call.enqueue(new ApiCallback<PostModels.VideosResult>(activity) {
            @Override
            public void onSuccess(PostModels.VideosResult data) {
                uploadCall = null;
                if (pending != p) return;
                deleteFiles(p);
                pending = null;
                if (data != null) applyResult(data);
                else render();
            }

            @Override
            public void onError(String message) {
                uploadCall = null;
                if (pending == p) failed(p, message);
            }
        });
    }

    private void failed(Pending p, @Nullable String message) {
        p.state = State.FAILED;
        render();
        if (message != null) AppNotificationHelper.showError(activity, message);
    }

    /** Thử lại: đã nén xong thì chỉ tải lại, không nén lại. */
    private void retry(Pending p) {
        if (p.video != null && p.video.exists() && p.thumbnail != null && p.thumbnail.exists()) upload(p);
        else drop(p, activity.getString(R.string.post_video_compress_failed));
    }

    /** Hủy video đang xử lý (✕) hoặc bỏ video lỗi. */
    private void cancel(Pending p) {
        if (p.state == State.COMPRESSING && transformer != null) {
            transformer.cancel();
            transformer = null;
            main.removeCallbacks(pollProgress);
        }
        if (p.state == State.UPLOADING && uploadCall != null) {
            uploadCall.cancel();
            uploadCall = null;
            AppNotificationHelper.showInfo(activity, activity.getString(R.string.post_video_cancelled));
        }
        drop(p, null);
    }

    /** Bỏ video đang xử lý: dọn file tạm, báo lỗi (nếu có). */
    private void drop(Pending p, @Nullable String message) {
        deleteFiles(p);
        if (pending == p) pending = null;
        render();
        if (message != null) AppNotificationHelper.showError(activity, message);
    }

    private void applyResult(PostModels.VideosResult data) {
        if (Boolean.TRUE.equals(data.requiresReapproval)) onRequiresReapproval.run();
        fill(data.videos);
    }

    // ---------- Video đã lưu: phát, xóa ----------

    private void confirmDelete(PostModels.PostVideo video) {
        if (isBusy()) {
            AppNotificationHelper.showInfo(activity, activity.getString(R.string.post_video_busy));
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.post_video_delete_title)
                .setMessage(R.string.post_video_delete_message)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.post_video_delete_confirm, (d, w) -> deleteSaved(video))
                .show();
    }

    private void deleteSaved(PostModels.PostVideo video) {
        String id = postId.get();
        if (id == null || isBusy()) return;
        apiBusy = true;
        api.deleteVideo(id, video.videoId).enqueue(new ApiCallback<PostModels.VideosResult>(activity) {
            @Override
            public void onSuccess(PostModels.VideosResult data) {
                apiBusy = false;
                if (data != null) applyResult(data);
            }

            @Override
            public void onError(String message) {
                apiBusy = false;
                AppNotificationHelper.showError(activity, message);
            }
        });
    }

    // ---------- Hiển thị ----------

    /** Hàng 3 cột bằng nhau: video đã lưu, video đang xử lý, ô "Thêm video", còn lại là chỗ trống. */
    private void render() {
        int count = saved.size() + (pending != null ? 1 : 0);
        tvCount.setText(activity.getString(R.string.post_video_count, count, VideoFormat.MAX_VIDEOS));
        row.removeAllViews();
        pendingView = null;
        LayoutInflater inflater = LayoutInflater.from(activity);
        for (PostModels.PostVideo video : saved) row.addView(savedView(inflater, video));
        if (pending != null) {
            pendingView = inflater.inflate(R.layout.item_post_video, row, false);
            row.addView(pendingView);
            bindPending(pendingView, pending);
        }
        if (count < VideoFormat.MAX_VIDEOS) {
            View add = inflater.inflate(R.layout.item_add_video, row, false);
            add.setOnClickListener(v -> openPicker());
            row.addView(add);
        }
        while (row.getChildCount() < VideoFormat.MAX_VIDEOS) {
            Space space = new Space(activity);
            row.addView(space, new LinearLayout.LayoutParams(0, 1, 1));
        }
    }

    private View savedView(LayoutInflater inflater, PostModels.PostVideo video) {
        View v = inflater.inflate(R.layout.item_post_video, row, false);
        ImageLoader.load((ImageView) v.findViewById(R.id.iv_video), video.thumbnailUrl, R.drawable.bg_card_rounded);
        v.findViewById(R.id.iv_video_play).setVisibility(View.VISIBLE);
        TextView tvDuration = v.findViewById(R.id.tv_video_item_duration);
        tvDuration.setVisibility(View.VISIBLE);
        tvDuration.setText(VideoFormat.duration(video.durationSec));
        v.findViewById(R.id.layout_video_overlay).setVisibility(View.GONE);
        v.setContentDescription(activity.getString(R.string.cd_play_video, VideoFormat.duration(video.durationSec)));
        v.setOnClickListener(x -> activity.startActivity(VideoPlayerActivity.intent(activity, video.videoUrl)));
        v.findViewById(R.id.btn_video_remove).setOnClickListener(x -> confirmDelete(video));
        return v;
    }

    private void bindPending(View v, Pending p) {
        // Glide tự lấy một khung hình của video trên máy làm ảnh xem trước
        Glide.with(v).load(p.uri).centerCrop().into((ImageView) v.findViewById(R.id.iv_video));
        v.findViewById(R.id.iv_video_play).setVisibility(View.GONE);
        v.findViewById(R.id.tv_video_item_duration).setVisibility(View.GONE);
        v.findViewById(R.id.layout_video_overlay).setVisibility(View.VISIBLE);
        v.findViewById(R.id.btn_video_remove).setOnClickListener(x -> cancel(p));
        updatePendingView();
    }

    private void updatePendingView() {
        View v = pendingView;
        Pending p = pending;
        if (v == null || p == null) return;
        TextView tvState = v.findViewById(R.id.tv_video_state);
        ProgressBar progress = v.findViewById(R.id.progress_video);
        boolean failed = p.state == State.FAILED;
        progress.setVisibility(failed ? View.GONE : View.VISIBLE);
        progress.setIndeterminate(p.state == State.PREPARING);
        progress.setProgress(p.percent);
        if (p.state == State.PREPARING) tvState.setText(R.string.post_video_preparing);
        else if (p.state == State.COMPRESSING) tvState.setText(activity.getString(R.string.post_video_compressing, p.percent));
        else if (p.state == State.UPLOADING) tvState.setText(activity.getString(R.string.post_video_uploading, p.percent));
        else tvState.setText(R.string.post_video_failed);
        v.setOnClickListener(failed ? x -> retry(p) : null);
    }

    // ---------- File tạm ----------

    private static void deleteFiles(Pending p) {
        PhotoCompressor.deleteQuietly(p.video);
        PhotoCompressor.deleteQuietly(p.thumbnail);
    }

    private void clearCache() {
        File[] files = cacheDir.listFiles();
        if (files != null) for (File f : files) PhotoCompressor.deleteQuietly(f);
    }

    /**
     * Body file có báo tiến độ. isOneShot = true: HttpLoggingInterceptor (mức BODY ở bản debug) bỏ qua body thay vì
     * chép cả video vào RAM để ghi log, và file chỉ được đọc một lần. Đổi lại OkHttp không tự gửi lại request
     * (vd. khi làm mới token): ô video báo lỗi, người dùng bấm thử lại.
     */
    private static final class ProgressBody extends RequestBody {
        interface Listener {
            void onPercent(int percent);
        }

        private final File file;
        private final MediaType type;
        private final Listener listener;

        ProgressBody(File file, MediaType type, Listener listener) {
            this.file = file;
            this.type = type;
            this.listener = listener;
        }

        @Override
        public MediaType contentType() {
            return type;
        }

        @Override
        public long contentLength() {
            return file.length();
        }

        @Override
        public boolean isOneShot() {
            return true;
        }

        @Override
        public void writeTo(@NonNull BufferedSink sink) throws IOException {
            long total = contentLength();
            long done = 0;
            int lastPercent = -1;
            try (Source source = Okio.source(file)) {
                okio.Buffer buffer = new okio.Buffer();
                long read;
                while ((read = source.read(buffer, 64 * 1024)) != -1) {
                    sink.write(buffer, read);
                    done += read;
                    int percent = VideoFormat.percent(done, total);
                    if (percent != lastPercent) {
                        lastPercent = percent;
                        listener.onPercent(percent);
                    }
                }
            }
        }
    }
}
