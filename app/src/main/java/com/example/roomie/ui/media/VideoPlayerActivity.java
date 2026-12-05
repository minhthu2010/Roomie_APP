package com.example.roomie.ui.media;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import com.example.roomie.R;
import com.example.roomie.common.ImageLoader;

/**
 * B6: màn phát video dùng chung (B làm, C dùng lại ở chi tiết phòng). Mở bằng {@link #intent}.
 * Player tạo ở onStart, nhả ở onStop (không giữ bộ giải mã khi app chạy nền); nhớ vị trí phát.
 * Xoay màn hình không tạo lại activity (configChanges trong Manifest) nên video không bị ngắt.
 */
public class VideoPlayerActivity extends AppCompatActivity {

    /** Bắt buộc: URL video, tương đối ("/uploads/...") hoặc đầy đủ. */
    public static final String EXTRA_URL = "VIDEO_URL";

    private static final String STATE_POSITION = "position";
    private static final String STATE_PLAY_WHEN_READY = "play_when_ready";

    public static Intent intent(Context context, String videoUrl) {
        return new Intent(context, VideoPlayerActivity.class).putExtra(EXTRA_URL, videoUrl);
    }

    private PlayerView playerView;
    private View tvError;
    @Nullable private ExoPlayer player;
    @Nullable private String url;
    private long position;
    private boolean playWhenReady = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_video_player);
        playerView = findViewById(R.id.player_view);
        tvError = findViewById(R.id.tv_video_error);
        findViewById(R.id.btn_close_video).setOnClickListener(v -> finish());

        url = ImageLoader.resolveUrl(getIntent().getStringExtra(EXTRA_URL));
        if (savedInstanceState != null) {
            position = savedInstanceState.getLong(STATE_POSITION);
            playWhenReady = savedInstanceState.getBoolean(STATE_PLAY_WHEN_READY, true);
        }
        if (url == null) tvError.setVisibility(View.VISIBLE);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (url == null || player != null) return;
        ExoPlayer p = new ExoPlayer.Builder(this).build();
        player = p;
        playerView.setPlayer(p);
        p.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                tvError.setVisibility(View.VISIBLE);
            }
        });
        p.setMediaItem(MediaItem.fromUri(url));
        p.seekTo(position);
        p.setPlayWhenReady(playWhenReady);
        p.prepare();
    }

    @Override
    protected void onStop() {
        super.onStop();
        releasePlayer();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (player != null) {
            position = player.getCurrentPosition();
            playWhenReady = player.getPlayWhenReady();
        }
        outState.putLong(STATE_POSITION, position);
        outState.putBoolean(STATE_PLAY_WHEN_READY, playWhenReady);
    }

    private void releasePlayer() {
        if (player == null) return;
        position = player.getCurrentPosition();
        playWhenReady = player.getPlayWhenReady();
        playerView.setPlayer(null);
        player.release();
        player = null;
    }
}
