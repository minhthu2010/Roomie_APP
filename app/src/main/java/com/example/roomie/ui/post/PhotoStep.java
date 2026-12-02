package com.example.roomie.ui.post;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContract;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.example.roomie.R;
import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.common.ImageLoader;
import com.example.roomie.data.posts.PostModels;
import com.example.roomie.data.posts.PostsApi;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiResponse;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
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
import retrofit2.Call;

/**
 * Bước 5 của PostFlowActivity: lưới ảnh phòng (tối đa 10), ảnh đầu tiên luôn là ảnh bìa.
 * <ul>
 *   <li>Ảnh mới: nén lần lượt trên MỘT luồng nền (cạnh dài ≤ 1600px, JPEG 80) rồi tải từng ảnh một
 *       (mỗi ảnh một request). Ảnh xong thì ô giữ chỗ đổi thành ảnh thật; ảnh lỗi hiện "Lỗi · Thử lại".</li>
 *   <li>Chạm ảnh: menu Đặt làm ảnh bìa (= chuyển lên đầu) / Xóa. Giữ lâu rồi kéo: đổi thứ tự.</li>
 *   <li>Mọi thay đổi gửi lên server ngay; bước này không đi qua cơ chế PATCH của PostForm.</li>
 * </ul>
 */
class PhotoStep {

    static final int MAX_PHOTOS = 10;
    private static final int MAX_EDGE = 1600;
    private static final int JPEG_QUALITY = 80;
    private static final String CACHE_DIR = "post_upload";
    private static final int SPAN = 3;
    private static final MediaType JPEG = MediaType.get("image/jpeg");

    private enum State { QUEUED, COMPRESSING, UPLOADING, FAILED }

    /** Một ô: ảnh đã lưu trên server (image != null) hoặc ảnh đang chờ / đang tải / lỗi. */
    private static final class Item {
        @Nullable final PostModels.PostImage image;
        @Nullable final Uri uri;
        @Nullable File file;      // ảnh đã nén, chờ gửi
        State state;

        Item(@NonNull PostModels.PostImage image) {
            this.image = image;
            this.uri = null;
        }

        Item(@NonNull Uri uri) {
            this.image = null;
            this.uri = uri;
            this.state = State.QUEUED;
        }

        boolean saved() {
            return image != null;
        }
    }

    private final AppCompatActivity activity;
    private final PostsApi api;
    private final Supplier<String> postId;
    /** Thêm/xóa ảnh làm bài đã duyệt phải duyệt lại. */
    private final Runnable onRequiresReapproval;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** Một luồng nền duy nhất: giải mã/nén lần lượt từng ảnh, tránh hết bộ nhớ. */
    private final ExecutorService compressor = Executors.newSingleThreadExecutor();

    private final TextView tvCount;
    private final PhotoAdapter adapter;
    private final ItemTouchHelper touchHelper;
    private final ActivityResultLauncher<Integer> pickLauncher;

    /** Ảnh đã lưu theo thứ tự, rồi tới ảnh chưa lưu (sẽ được nối vào cuối trên server). */
    private final List<Item> items = new ArrayList<>();
    @Nullable private Item working;        // ảnh đang nén / đang gửi
    @Nullable private Call<?> uploadCall;
    private boolean apiBusy;               // đang xóa / đổi thứ tự
    private boolean destroyed;
    @Nullable private List<Item> beforeDrag;

    PhotoStep(AppCompatActivity activity, PostsApi api, Supplier<String> postId, Runnable onRequiresReapproval) {
        this.activity = activity;
        this.api = api;
        this.postId = postId;
        this.onRequiresReapproval = onRequiresReapproval;
        tvCount = activity.findViewById(R.id.tv_photo_count);
        RecyclerView rv = activity.findViewById(R.id.rv_post_photos);

        adapter = new PhotoAdapter();
        rv.setLayoutManager(new GridLayoutManager(activity, SPAN));
        rv.setAdapter(adapter);
        touchHelper = new ItemTouchHelper(new DragCallback());
        touchHelper.attachToRecyclerView(rv);

        // Đăng ký trong onCreate; số ảnh tối đa truyền lúc mở bộ chọn (thay đổi theo số chỗ còn lại)
        pickLauncher = activity.registerForActivityResult(new PickPhotos(), this::onPicked);

        // File nén còn sót từ lần trước (app bị đóng giữa chừng)
        deleteDir(new File(activity.getCacheDir(), CACHE_DIR));
        updateCount();
    }

    // ---------- PostFlowActivity gọi ----------

    void fill(@Nullable List<PostModels.PostImage> images) {
        List<Item> pending = new ArrayList<>();
        for (Item it : items) if (!it.saved()) pending.add(it);
        items.clear();
        if (images != null) for (PostModels.PostImage img : images) items.add(new Item(img));
        items.addAll(pending);
        adapter.notifyDataSetChanged();
        updateCount();
    }

    private void applyResult(PostModels.ImagesResult data) {
        if (Boolean.TRUE.equals(data.requiresReapproval)) onRequiresReapproval.run();
        fill(data.images);
    }

    /** Còn ảnh đang chờ / đang nén / đang gửi. */
    boolean isUploading() {
        for (Item it : items) if (!it.saved() && it.state != State.FAILED) return true;
        return false;
    }

    /** Còn ảnh chưa lưu được (đang tải hoặc lỗi): thoát thì có thể mất. */
    boolean hasUnsaved() {
        for (Item it : items) if (!it.saved()) return true;
        return false;
    }

    /** Kiểm tra trước khi "Tiếp tục"; sai thì báo và trả false. */
    boolean validateForNext() {
        Integer error = null;
        if (apiBusy) error = R.string.post_photo_busy;
        else if (isUploading()) error = R.string.post_photo_uploading;
        else if (hasUnsaved()) error = R.string.post_photo_failed_pending;
        else if (items.isEmpty()) error = R.string.post_photo_required;
        if (error != null) AppNotificationHelper.showError(activity, activity.getString(error));
        return error == null;
    }

    void onDestroy() {
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        compressor.shutdownNow();
        if (uploadCall != null) uploadCall.cancel();
        deleteDir(new File(activity.getCacheDir(), CACHE_DIR));
    }

    // ---------- Chọn ảnh ----------

    private void openPicker() {
        int remaining = MAX_PHOTOS - items.size();
        if (remaining <= 0) {
            AppNotificationHelper.showInfo(activity, activity.getString(R.string.post_photo_full, MAX_PHOTOS));
            return;
        }
        pickLauncher.launch(remaining);
    }

    private void onPicked(@Nullable List<Uri> uris) {
        if (uris == null || uris.isEmpty()) return;
        int remaining = MAX_PHOTOS - items.size();
        // Bộ chọn dự phòng trên máy cũ không giới hạn được số ảnh: tự cắt bớt
        if (uris.size() > remaining) {
            AppNotificationHelper.showInfo(activity, activity.getString(R.string.post_photo_trimmed, Math.max(remaining, 0)));
            uris = uris.subList(0, Math.max(remaining, 0));
        }
        for (Uri uri : uris) items.add(new Item(uri));
        adapter.notifyDataSetChanged();
        updateCount();
        pump();
    }

    /** Bộ chọn ảnh hệ thống với số ảnh tối đa truyền lúc mở (PickMultipleVisualMedia cần tối đa ≥ 2). */
    private static final class PickPhotos extends ActivityResultContract<Integer, List<Uri>> {
        private static final PickVisualMediaRequest IMAGES = new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build();

        @NonNull
        @Override
        public Intent createIntent(@NonNull Context context, Integer maxItems) {
            if (maxItems != null && maxItems >= 2) {
                return new ActivityResultContracts.PickMultipleVisualMedia(maxItems).createIntent(context, IMAGES);
            }
            return new ActivityResultContracts.PickVisualMedia().createIntent(context, IMAGES);
        }

        @NonNull
        @Override
        public List<Uri> parseResult(int resultCode, @Nullable Intent intent) {
            // Đọc được cả kết quả chọn 1 ảnh (intent.data) lẫn nhiều ảnh (clipData)
            return new ActivityResultContracts.PickMultipleVisualMedia(2).parseResult(resultCode, intent);
        }
    }

    // ---------- Hàng đợi: nén rồi gửi từng ảnh một ----------

    private void pump() {
        if (destroyed || working != null) return;
        Item next = null;
        for (Item it : items) {
            if (!it.saved() && it.state == State.QUEUED) {
                next = it;
                break;
            }
        }
        if (next == null) return;
        final Item item = next;
        working = item;
        if (item.file != null) {      // thử lại: đã nén rồi
            upload(item);
            return;
        }
        item.state = State.COMPRESSING;
        refresh(item);
        compressor.execute(() -> {
            File file = compress(item.uri);
            main.post(() -> {
                if (destroyed) return;
                if (file == null) {
                    // HEIC trên Android < 9, file hỏng...: bỏ ảnh này, gửi tiếp ảnh khác
                    working = null;
                    remove(item);
                    AppNotificationHelper.showError(activity, activity.getString(R.string.post_photo_unreadable));
                    pump();
                    return;
                }
                item.file = file;
                if (!items.contains(item)) {          // đã bị bỏ trong lúc nén
                    deleteQuietly(file);
                    working = null;
                    pump();
                    return;
                }
                upload(item);
            });
        });
    }

    private void upload(Item item) {
        String id = postId.get();
        if (id == null || item.file == null) {
            failed(item, null);
            return;
        }
        item.state = State.UPLOADING;
        refresh(item);
        MultipartBody.Part part = MultipartBody.Part.createFormData(
                "images", item.file.getName(), RequestBody.create(item.file, JPEG));
        Call<ApiResponse<PostModels.ImagesResult>> call = api.uploadImages(id, Collections.singletonList(part));
        uploadCall = call;
        call.enqueue(new ApiCallback<PostModels.ImagesResult>(activity) {
            @Override
            public void onSuccess(PostModels.ImagesResult data) {
                uploadCall = null;
                working = null;
                deleteQuietly(item.file);
                items.remove(item);
                if (data != null) applyResult(data);   // ảnh vừa xong thành ảnh thật, các ô chờ giữ nguyên
                else adapter.notifyDataSetChanged();
                updateCount();
                pump();
            }

            @Override
            public void onError(String message) {
                uploadCall = null;
                failed(item, message);
            }
        });
    }

    private void failed(Item item, @Nullable String message) {
        working = null;
        item.state = State.FAILED;
        refresh(item);
        if (message != null) AppNotificationHelper.showError(activity, message);
        pump(); // một ảnh lỗi không chặn các ảnh còn lại
    }

    private void retry(Item item) {
        item.state = State.QUEUED;
        refresh(item);
        pump();
    }

    /** Bỏ ảnh chưa lưu (đang chờ hoặc lỗi). */
    private void remove(Item item) {
        int index = items.indexOf(item);
        if (index < 0) return;
        items.remove(index);
        if (item != working) deleteQuietly(item.file);
        adapter.notifyDataSetChanged();
        updateCount();
    }

    /** Chạy trên luồng nền. Không đọc được ảnh thì trả null (không crash). */
    @Nullable
    private File compress(@Nullable Uri uri) {
        if (uri == null) return null;
        Bitmap bitmap = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
                if (in == null) return null;
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = PhotoSizing.sampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE);
            try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
                if (in == null) return null;
                bitmap = BitmapFactory.decodeStream(in, null, opts);
            }
            if (bitmap == null) return null;

            int[] size = PhotoSizing.targetSize(bitmap.getWidth(), bitmap.getHeight(), MAX_EDGE);
            Matrix matrix = new Matrix();
            matrix.postScale((float) size[0] / bitmap.getWidth(), (float) size[1] / bitmap.getHeight());
            int rotation = exifRotation(uri); // ảnh chụp bằng điện thoại hay lưu nằm ngang + thẻ EXIF
            if (rotation != 0) matrix.postRotate(rotation);
            if (!matrix.isIdentity()) {
                Bitmap out = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
                if (out != bitmap) bitmap.recycle();
                bitmap = out;
            }

            File dir = new File(activity.getCacheDir(), CACHE_DIR);
            if (!dir.isDirectory() && !dir.mkdirs()) return null;
            File file = new File(dir, UUID.randomUUID() + ".jpg");
            try (OutputStream out = new FileOutputStream(file)) {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                    deleteQuietly(file);
                    return null;
                }
            }
            return file;
        } catch (IOException | SecurityException | IllegalArgumentException | OutOfMemoryError e) {
            return null;
        } finally {
            if (bitmap != null) bitmap.recycle();
        }
    }

    private int exifRotation(Uri uri) {
        try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
            if (in == null) return 0;
            int o = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (o == ExifInterface.ORIENTATION_ROTATE_90) return 90;
            if (o == ExifInterface.ORIENTATION_ROTATE_180) return 180;
            if (o == ExifInterface.ORIENTATION_ROTATE_270) return 270;
        } catch (IOException | RuntimeException ignored) {
            // không đọc được EXIF thì giữ nguyên hướng
        }
        return 0;
    }

    // ---------- Ảnh đã lưu: ảnh bìa, xóa, đổi thứ tự ----------

    /** Xóa / đổi thứ tự chỉ khi không có ảnh đang tải (danh sách ảnh trên server phải đứng yên). */
    private boolean busy() {
        return apiBusy || isUploading();
    }

    private void showBusy() {
        AppNotificationHelper.showInfo(activity, activity.getString(R.string.post_photo_busy));
    }

    private void onSavedPhotoClicked(Item item) {
        if (busy()) {
            showBusy();
            return;
        }
        boolean first = items.indexOf(item) == 0;
        List<String> labels = new ArrayList<>();
        if (!first) labels.add(activity.getString(R.string.post_photo_menu_cover));
        labels.add(activity.getString(R.string.post_photo_menu_delete));
        new AlertDialog.Builder(activity)
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    if (!first && which == 0) makeCover(item);
                    else confirmDelete(item);
                })
                .show();
    }

    /** "Đặt làm ảnh bìa" = chuyển ảnh lên đầu (ảnh bìa luôn là ảnh đầu tiên). */
    private void makeCover(Item item) {
        List<Item> before = new ArrayList<>(items);
        items.remove(item);
        items.add(0, item);
        adapter.notifyDataSetChanged();
        saveOrder(before);
    }

    private void confirmDelete(Item item) {
        new AlertDialog.Builder(activity)
                .setTitle(R.string.post_photo_delete_title)
                .setMessage(R.string.post_photo_delete_message)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.post_photo_delete_confirm, (d, w) -> deleteSaved(item))
                .show();
    }

    private void deleteSaved(Item item) {
        String id = postId.get();
        if (id == null || item.image == null || busy()) return;
        apiBusy = true;
        api.deleteImage(id, item.image.imageId).enqueue(new ApiCallback<PostModels.ImagesResult>(activity) {
            @Override
            public void onSuccess(PostModels.ImagesResult data) {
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

    /** Gửi thứ tự hiện tại; ảnh bìa luôn là ảnh đầu. Lỗi thì trả về thứ tự trước đó. */
    private void saveOrder(List<Item> before) {
        String id = postId.get();
        List<String> ids = new ArrayList<>();
        for (Item it : items) if (it.image != null) ids.add(it.image.imageId);
        if (id == null || ids.isEmpty()) return;
        apiBusy = true;
        api.reorderImages(id, new PostModels.ReorderImagesRequest(ids, ids.get(0)))
                .enqueue(new ApiCallback<PostModels.ImagesResult>(activity) {
                    @Override
                    public void onSuccess(PostModels.ImagesResult data) {
                        apiBusy = false;
                        if (data != null) applyResult(data);
                    }

                    @Override
                    public void onError(String message) {
                        apiBusy = false;
                        items.clear();
                        items.addAll(before);
                        adapter.notifyDataSetChanged();
                        AppNotificationHelper.showError(activity, message);
                    }
                });
    }

    /** Kéo thả: chỉ ảnh đã lưu, và chỉ đổi chỗ với ảnh đã lưu (ảnh chờ / ô "Thêm ảnh" đứng yên). */
    private final class DragCallback extends ItemTouchHelper.Callback {
        @Override
        public boolean isLongPressDragEnabled() {
            return false; // tự gọi startDrag khi giữ lâu, để báo được "đang xử lý ảnh"
        }

        @Override
        public boolean isItemViewSwipeEnabled() {
            return false;
        }

        @Override
        public int getMovementFlags(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder holder) {
            int pos = holder.getBindingAdapterPosition();
            boolean draggable = pos >= 0 && pos < items.size() && items.get(pos).saved();
            int dirs = ItemTouchHelper.UP | ItemTouchHelper.DOWN | ItemTouchHelper.START | ItemTouchHelper.END;
            return makeMovementFlags(draggable ? dirs : 0, 0);
        }

        @Override
        public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder from,
                              @NonNull RecyclerView.ViewHolder to) {
            int a = from.getBindingAdapterPosition();
            int b = to.getBindingAdapterPosition();
            if (a < 0 || b < 0 || a >= items.size() || b >= items.size() || !items.get(b).saved()) return false;
            if (beforeDrag == null) beforeDrag = new ArrayList<>(items);
            items.add(b, items.remove(a));
            adapter.notifyItemMoved(a, b);
            return true;
        }

        @Override
        public void onSwiped(@NonNull RecyclerView.ViewHolder holder, int direction) {}

        @Override
        public void clearView(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder holder) {
            super.clearView(rv, holder);
            List<Item> before = beforeDrag;
            beforeDrag = null;
            if (before == null || before.equals(items)) return;
            // Thả tay: nhãn "Ảnh bìa" chuyển theo ô đầu, rồi lưu thứ tự
            rv.post(adapter::notifyDataSetChanged);
            saveOrder(before);
        }
    }

    // ---------- Hiển thị ----------

    private void updateCount() {
        tvCount.setText(activity.getString(R.string.post_photo_count, items.size(), MAX_PHOTOS));
    }

    private void refresh(Item item) {
        int index = items.indexOf(item);
        if (index >= 0) adapter.notifyItemChanged(index);
    }

    private static final int TYPE_PHOTO = 0;
    private static final int TYPE_ADD = 1;

    private final class PhotoAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override
        public int getItemCount() {
            return items.size() < MAX_PHOTOS ? items.size() + 1 : items.size();
        }

        @Override
        public int getItemViewType(int position) {
            return position < items.size() ? TYPE_PHOTO : TYPE_ADD;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == TYPE_ADD) {
                View v = inflater.inflate(R.layout.item_add_photo, parent, false);
                v.findViewById(R.id.card_add_photo).setOnClickListener(x -> openPicker());
                return new RecyclerView.ViewHolder(v) {};
            }
            return new PhotoHolder(inflater.inflate(R.layout.item_post_photo, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            if (holder instanceof PhotoHolder) ((PhotoHolder) holder).bind(items.get(position), position);
        }
    }

    private final class PhotoHolder extends RecyclerView.ViewHolder {
        final ImageView ivPhoto;
        final View overlay;
        final ProgressBar progress;
        final TextView tvError;
        final TextView tvCover;
        final ImageButton btnRemove;

        PhotoHolder(View v) {
            super(v);
            ivPhoto = v.findViewById(R.id.iv_photo);
            overlay = v.findViewById(R.id.layout_photo_overlay);
            progress = v.findViewById(R.id.progress_photo);
            tvError = v.findViewById(R.id.tv_photo_error);
            tvCover = v.findViewById(R.id.tv_cover_badge);
            btnRemove = v.findViewById(R.id.btn_remove_photo);
        }

        void bind(Item item, int position) {
            if (item.saved()) {
                ImageLoader.load(ivPhoto, item.image.imageUrl, R.drawable.bg_card_rounded);
                overlay.setVisibility(View.GONE);
                tvCover.setVisibility(position == 0 ? View.VISIBLE : View.GONE);
                btnRemove.setVisibility(View.VISIBLE);
                itemView.setOnClickListener(v -> onSavedPhotoClicked(item));
                btnRemove.setOnClickListener(v -> {
                    if (busy()) showBusy();
                    else confirmDelete(item);
                });
                itemView.setOnLongClickListener(v -> {
                    if (busy()) {
                        showBusy();
                    } else {
                        touchHelper.startDrag(this);
                    }
                    return true;
                });
                return;
            }

            // Ảnh chưa lưu: xem trước từ máy (Glide tự thu nhỏ, không giải mã ảnh gốc trên luồng giao diện)
            Glide.with(ivPhoto).load(item.uri).centerCrop().into(ivPhoto);
            tvCover.setVisibility(View.GONE);
            overlay.setVisibility(View.VISIBLE);
            boolean failed = item.state == State.FAILED;
            progress.setVisibility(failed ? View.GONE : View.VISIBLE);
            tvError.setVisibility(failed ? View.VISIBLE : View.GONE);
            // Đang nén / đang gửi thì không bỏ được; đang chờ hoặc lỗi thì bỏ được
            boolean removable = item != working;
            btnRemove.setVisibility(removable ? View.VISIBLE : View.GONE);
            btnRemove.setOnClickListener(v -> remove(item));
            itemView.setOnClickListener(failed ? v -> retry(item) : null);
            itemView.setOnLongClickListener(null);
        }
    }

    // ---------- File tạm ----------

    private static void deleteQuietly(@Nullable File file) {
        if (file != null && file.exists() && !file.delete()) file.deleteOnExit();
    }

    private static void deleteDir(File dir) {
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) deleteQuietly(f);
    }
}
