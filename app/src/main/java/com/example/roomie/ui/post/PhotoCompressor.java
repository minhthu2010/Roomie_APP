package com.example.roomie.ui.post;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

import okhttp3.MediaType;

/**
 * Nén ảnh trước khi tải lên (cạnh dài ≤ 1600px, JPEG 80, xoay theo EXIF). Dùng cho ảnh bài đăng và ảnh báo cáo.
 * Mỗi màn dùng một thư mục tạm riêng trong cache và tự dọn bằng {@link #clear()}.
 */
public final class PhotoCompressor {

    public static final MediaType JPEG = MediaType.get("image/jpeg");
    private static final int MAX_EDGE = 1600;
    private static final int JPEG_QUALITY = 80;

    private final Context context;
    private final File dir;

    public PhotoCompressor(Context context, String cacheDirName) {
        this.context = context.getApplicationContext();
        this.dir = new File(context.getCacheDir(), cacheDirName);
    }

    /** Chạy trên luồng nền. Không đọc được ảnh thì trả null (không crash). */
    @Nullable
    public File compress(@Nullable Uri uri) {
        if (uri == null) return null;
        Bitmap bitmap = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                if (in == null) return null;
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = PhotoSizing.sampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE);
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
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
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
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

    /** Xóa mọi file tạm của màn này. */
    public void clear() {
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) deleteQuietly(f);
    }

    public static void deleteQuietly(@Nullable File file) {
        if (file != null && file.exists() && !file.delete()) file.deleteOnExit();
    }
}
