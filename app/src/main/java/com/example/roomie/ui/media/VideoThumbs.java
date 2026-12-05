package com.example.roomie.ui.media;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.example.roomie.R;
import com.example.roomie.common.ImageLoader;
import com.example.roomie.data.posts.PostModels;

import java.util.List;

/** B6: hàng thumbnail video (▶ + thời lượng), bấm mở {@link VideoPlayerActivity}. Dùng ở xem trước, Bài của tôi. */
public final class VideoThumbs {

    private VideoThumbs() {}

    /** Đổ video vào row (xóa nội dung cũ). section: khối chứa cả tiêu đề, ẩn khi không có video (có thể null). */
    public static void bind(Activity activity, LinearLayout row, @Nullable View section,
                            @Nullable List<PostModels.PostVideo> videos) {
        row.removeAllViews();
        boolean empty = videos == null || videos.isEmpty();
        if (section != null) section.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) return;
        LayoutInflater inflater = LayoutInflater.from(activity);
        for (PostModels.PostVideo video : videos) {
            View item = inflater.inflate(R.layout.item_video_thumb, row, false);
            ImageLoader.load((ImageView) item.findViewById(R.id.iv_video_thumb), video.thumbnailUrl,
                    R.drawable.bg_card_rounded);
            ((TextView) item.findViewById(R.id.tv_video_duration)).setText(VideoFormat.duration(video.durationSec));
            item.setContentDescription(activity.getString(R.string.cd_play_video, VideoFormat.duration(video.durationSec)));
            item.setOnClickListener(v -> activity.startActivity(VideoPlayerActivity.intent(activity, video.videoUrl)));
            row.addView(item);
        }
    }
}
