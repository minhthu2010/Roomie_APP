package com.example.roomie.common;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.example.roomie.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Đối tượng người thuê của bài đăng (B3, chọn nhiều). Dùng chung cho form đăng bài, xem trước,
 * chi tiết bài của tôi và các màn tìm phòng / chi tiết phòng.
 * Danh sách rỗng = "Không yêu cầu". Thứ tự trong {@link #CODES} trùng với backend.
 */
public final class Occupations {

    public static final List<String> CODES = Collections.unmodifiableList(Arrays.asList(
            "student", "worker", "freelancer", "couple", "family", "elderly"));

    private Occupations() {}

    /** Tên hiển thị của một mã; 0 nếu mã lạ. */
    @StringRes
    public static int labelRes(String code) {
        if (code == null) return 0;
        switch (code) {
            case "student": return R.string.post_occupation_student;
            case "worker": return R.string.post_occupation_worker;
            case "freelancer": return R.string.post_occupation_freelancer;
            case "couple": return R.string.post_occupation_couple;
            case "family": return R.string.post_occupation_family;
            case "elderly": return R.string.post_occupation_elderly;
            default: return 0;
        }
    }

    /** Bỏ trùng, bỏ mã lạ, sắp theo thứ tự cố định. null -> rỗng. */
    public static List<String> normalize(@Nullable Collection<String> codes) {
        List<String> result = new ArrayList<>();
        if (codes == null) return result;
        Set<String> set = new HashSet<>(codes);
        for (String code : CODES) {
            if (set.contains(code)) result.add(code);
        }
        return result;
    }

    /** Giá trị cũ preferredOccupation ('any' | 'student' | 'worker') -> danh sách. */
    public static List<String> fromLegacy(@Nullable String legacy) {
        return normalize(legacy == null ? null : Collections.singletonList(legacy));
    }

    /**
     * Danh sách đối tượng của một bài từ API: có preferredOccupations (kể cả rỗng) thì dùng nó;
     * chỉ khi backend chưa trả trường này (null) mới đọc giá trị cũ.
     */
    public static List<String> fromApi(@Nullable List<String> occupations, @Nullable String legacy) {
        return occupations != null ? normalize(occupations) : fromLegacy(legacy);
    }

    /**
     * Bấm một chip. code = null là chip "Không yêu cầu".
     * Chọn "Không yêu cầu" -> rỗng; chọn mã khác -> thêm; bỏ một mã -> xóa.
     * Chip "Không yêu cầu" được chọn khi và chỉ khi kết quả rỗng (bỏ hết thì tự chọn lại nó).
     */
    public static List<String> applyChip(@Nullable Collection<String> selected, @Nullable String code, boolean checked) {
        if (code == null) {
            // Bỏ chọn "Không yêu cầu" khi chưa chọn gì khác: vẫn giữ rỗng (chip tự chọn lại)
            return checked ? new ArrayList<>() : normalize(selected);
        }
        Set<String> set = new HashSet<>(normalize(selected));
        if (checked) set.add(code);
        else set.remove(code);
        return normalize(set);
    }

    /** "Sinh viên · Người đi làm"; rỗng -> "". */
    public static String join(Context context, @Nullable Collection<String> codes) {
        List<String> labels = new ArrayList<>();
        for (String code : normalize(codes)) {
            labels.add(context.getString(labelRes(code)));
        }
        return android.text.TextUtils.join(" · ", labels);
    }
}
