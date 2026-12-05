package com.example.roomie.ui.room;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.roomie.R;
import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.common.ImageLoader;
import com.example.roomie.data.discovery.DiscoveryApi;
import com.example.roomie.data.discovery.RoomModels;
import com.example.roomie.data.posts.PostModels;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiClient;
import com.example.roomie.ui.media.VideoFormat;
import com.example.roomie.ui.media.VideoPlayerActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * Thư viện ảnh phòng: ảnh trước, video sau (C6). Video hiện ảnh thumbnail có ▶ và thời lượng,
 * chạm để mở {@link VideoPlayerActivity}. Extra: EXTRA_POST_ID (bắt buộc), EXTRA_START_INDEX (vị trí ảnh).
 */
public class ThuVienAnhPhongActivity extends AppCompatActivity {

    public static final String EXTRA_POST_ID = "POST_ID";
    public static final String EXTRA_START_INDEX = "START_INDEX";

    public static Intent intent(Context context, String postId, int startIndex) {
        return new Intent(context, ThuVienAnhPhongActivity.class)
                .putExtra(EXTRA_POST_ID, postId)
                .putExtra(EXTRA_START_INDEX, startIndex);
    }

    /** Một mục trong thư viện: ảnh hoặc video */
    private static final class Media {
        @Nullable final RoomModels.Image image;
        @Nullable final PostModels.PostVideo video;

        Media(@Nullable RoomModels.Image image,
              @Nullable PostModels.PostVideo video) {
            this.image = image;
            this.video = video;
        }

        boolean isVideo() {
            return video != null;
        }

        /** Ảnh để hiển thị: ảnh phòng hoặc thumbnail của video */
        String displayUrl() {
            return video != null ? video.thumbnailUrl : image != null ? image.url : null;
        }
    }

    private final List<Media> items = new ArrayList<>();
    private int current = 0;

    private ImageView mainPhoto;
    private TextView pageIndicator;
    private TextView photoCaption;
    private LinearLayout layoutThumbs;
    private View btnPlay;
    private TextView tvVideoDuration;

    @SuppressLint("ClickableViewAccessibility")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_thu_vien_anh_phong);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_root), (view, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        findViewById(R.id.btn_back).setOnClickListener(view -> finish());

        mainPhoto = findViewById(R.id.img_main_photo);
        pageIndicator = findViewById(R.id.tv_page_indicator);
        photoCaption = findViewById(R.id.tv_photo_caption);
        layoutThumbs = findViewById(R.id.layout_thumbs);
        btnPlay = findViewById(R.id.btn_play_video);
        tvVideoDuration = findViewById(R.id.tv_main_video_duration);
        btnPlay.setOnClickListener(v -> playCurrent());

        findViewById(R.id.btn_prev_photo).setOnClickListener(view -> showPhoto(current - 1));
        findViewById(R.id.btn_next_photo).setOnClickListener(view -> showPhoto(current + 1));

        // Vuốt ngang trên ảnh lớn để chuyển ảnh
        GestureDetector swipe = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(@NonNull MotionEvent e) {
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, @NonNull MotionEvent e2, float velocityX, float velocityY) {
                if (e1 == null || Math.abs(velocityX) < Math.abs(velocityY)) return false;
                showPhoto(e2.getX() < e1.getX() ? current + 1 : current - 1);
                return true;
            }

            @Override
            public boolean onSingleTapUp(@NonNull MotionEvent e) {
                // Chạm vào khung lớn khi đang xem video -> phát
                return playCurrent();
            }
        });
        mainPhoto.setOnTouchListener((v, event) -> swipe.onTouchEvent(event));

        String postId = getIntent().getStringExtra(EXTRA_POST_ID);
        current = getIntent().getIntExtra(EXTRA_START_INDEX, 0);
        if (postId == null) {
            finish();
            return;
        }
        load(postId);
    }

    private void load(String postId) {
        ApiClient.create(this, DiscoveryApi.class).getRoomImages(postId)
                .enqueue(new ApiCallback<RoomModels.RoomImages>(this) {
                    @Override
                    public void onSuccess(RoomModels.RoomImages data) {
                        if (data == null) return;
                        ((TextView) findViewById(R.id.tv_gallery_title)).setText(data.title);
                        ((TextView) findViewById(R.id.tv_gallery_subtitle)).setText(
                                getString(R.string.gallery_subtitle, data.addressText, data.ownerName));
                        items.clear();
                        if (data.images != null) for (RoomModels.Image image : data.images) items.add(new Media(image, null));
                        if (data.videos != null) for (PostModels.PostVideo video : data.videos) items.add(new Media(null, video));
                        buildThumbs();
                        showPhoto(current);
                    }

                    @Override
                    public void onError(String message) {
                        AppNotificationHelper.showError(ThuVienAnhPhongActivity.this, message);
                    }
                });
    }

    /** Đang xem video thì mở màn phát; trả true nếu đã mở. */
    private boolean playCurrent() {
        if (current < 0 || current >= items.size() || !items.get(current).isVideo()) return false;
        startActivity(VideoPlayerActivity.intent(this, items.get(current).video.videoUrl));
        return true;
    }

    private void buildThumbs() {
        layoutThumbs.removeAllViews();
        for (int i = 0; i < items.size(); i++) {
            Media item = items.get(i);
            View thumb = LayoutInflater.from(this).inflate(R.layout.item_gallery_thumb, layoutThumbs, false);
            ImageLoader.load(thumb.findViewById(R.id.img_thumb), item.displayUrl(), R.drawable.img_room_placeholder);
            if (item.isVideo()) {
                String duration = VideoFormat.duration(item.video.durationSec);
                thumb.findViewById(R.id.img_thumb_play).setVisibility(View.VISIBLE);
                TextView tvDuration = thumb.findViewById(R.id.tv_thumb_duration);
                tvDuration.setVisibility(View.VISIBLE);
                tvDuration.setText(duration);
                thumb.setContentDescription(getString(R.string.cd_play_video, duration));
            }
            final int index = i;
            thumb.setOnClickListener(v -> showPhoto(index));
            layoutThumbs.addView(thumb);
        }
    }

    private void showPhoto(int index) {
        int total = items.size();
        if (total == 0) {
            pageIndicator.setText("");
            photoCaption.setText(R.string.gallery_empty);
            mainPhoto.setImageResource(R.drawable.img_detail_room);
            btnPlay.setVisibility(View.GONE);
            tvVideoDuration.setVisibility(View.GONE);
            return;
        }
        // Đi vòng: qua mục cuối thì về mục đầu
        current = ((index % total) + total) % total;
        Media item = items.get(current);
        ImageLoader.loadFit(mainPhoto, item.displayUrl(), R.drawable.img_detail_room);
        pageIndicator.setText(getString(R.string.gallery_page, current + 1, total));
        btnPlay.setVisibility(item.isVideo() ? View.VISIBLE : View.GONE);
        tvVideoDuration.setVisibility(item.isVideo() ? View.VISIBLE : View.GONE);
        if (item.isVideo()) {
            String duration = VideoFormat.duration(item.video.durationSec);
            tvVideoDuration.setText(duration);
            photoCaption.setText(getString(R.string.gallery_caption_video, duration, current + 1, total));
        } else {
            String caption = item.image.caption != null ? item.image.caption : getString(R.string.gallery_caption_default);
            photoCaption.setText(getString(R.string.gallery_caption, caption, current + 1, total));
        }
        for (int i = 0; i < layoutThumbs.getChildCount(); i++) {
            View thumb = layoutThumbs.getChildAt(i);
            if (i == current) thumb.setBackgroundResource(R.drawable.bg_card_outline);
            else thumb.setBackground(null);
            thumb.setAlpha(i == current ? 1f : 0.6f);
        }
    }
}
