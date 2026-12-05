package com.example.roomie.ui.profile;

import android.app.Activity;
import android.net.Uri;

import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.data.accounts.AccountModels;
import com.example.roomie.data.accounts.AccountsApi;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiClient;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;

/** Chuyển giá trị hồ sơ giữa chữ hiển thị trên UI và giá trị API. */
final class ProfileUi {

    private ProfileUi() {}

    static final String[] OCCUPATION_LABELS = {"Sinh viên", "Người đi làm", "Khác"};
    static final String[] OCCUPATION_VALUES = {"student", "worker", "other"};

    static final String[] GENDER_LABELS = {"Nữ", "Nam", "Khác", "Không muốn nói"};
    static final String[] GENDER_VALUES = {"female", "male", "other", "prefer_not_to_say"};

    /** Khu vực muốn tìm phòng đã lưu; null nếu chưa chọn tỉnh/phường thật */
    static PlacePickers.Area areaOf(AccountModels.Profile p) {
        if (p.livingProvinceCode == null) return null;
        return new PlacePickers.Area(p.livingProvinceCode, p.livingProvinceName, p.livingWardCode, p.livingWardName);
    }

    static String label(String[] labels, String[] values, String value) {
        if (value == null) return null;
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(value)) return labels[i];
        }
        return null;
    }

    static String value(String[] labels, String[] values, String label) {
        if (label == null) return null;
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equalsIgnoreCase(label.trim())) return values[i];
        }
        return null;
    }

    /** Năm sinh hợp lệ theo DB: 1940–2015, mới nhất lên đầu. */
    static String[] birthYears() {
        int max = Math.min(2015, Calendar.getInstance().get(Calendar.YEAR) - 13);
        List<String> years = new ArrayList<>();
        for (int y = max; y >= 1940; y--) years.add(String.valueOf(y));
        return years.toArray(new String[0]);
    }

    /** "Sinh viên · Phường Bàn Cờ, TP. Hồ Chí Minh" cho thẻ hồ sơ */
    static String subtitle(AccountModels.Profile p) {
        List<String> parts = new ArrayList<>();
        String occ = label(OCCUPATION_LABELS, OCCUPATION_VALUES, p.occupation);
        if (occ != null) parts.add(occ);
        PlacePickers.Area area = areaOf(p);
        if (area != null) parts.add(area.label());
        else if (p.livingAreaText != null && !p.livingAreaText.isEmpty()) parts.add(p.livingAreaText);
        else if (p.schoolOrWorkplace != null && !p.schoolOrWorkplace.isEmpty()) parts.add(p.schoolOrWorkplace);
        if (parts.isEmpty()) return p.email;
        return android.text.TextUtils.join(" · ", parts);
    }

    // ---------- Ngân sách / tháng: một số tiền, nhập giống ô giá thuê ở màn đăng bài ----------

    private static final long MAX_BUDGET = 1_000_000_000L;

    /** Chỉ còn chữ số (bỏ dấu chấm, " đ"). */
    static String budgetDigits(String text) {
        return text == null ? "" : text.replaceAll("[^0-9]", "");
    }

    /** Số tiền từ chữ số; null nếu quá dài / vượt 1 tỷ. */
    static Long parseBudget(String digits) {
        if (digits == null || digits.isEmpty() || digits.length() > 10) return null;
        long value = Long.parseLong(digits);
        return value > MAX_BUDGET ? null : value;
    }

    /** "4.000.000 đ" (hồ sơ cũ lưu khoảng thì hiện mức tối đa). */
    static String formatBudget(Long max) {
        if (max == null) return null;
        return String.format(Locale.US, "%,d", max).replace(',', '.') + " đ";
    }

    /**
     * Gõ tới đâu thêm dấu chấm tới đó ("4.500.000"); rời ô thì thêm " đ".
     * Định dạng ngay khi gõ vì bấm ra vùng trống, Android không bỏ con trỏ khỏi ô.
     */
    static void setupBudgetField(android.widget.EditText field) {
        android.text.TextWatcher watcher = new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(android.text.Editable s) {
                String want = budgetText(s.toString(), field.hasFocus());
                if (want.equals(s.toString())) return;
                field.removeTextChangedListener(this);
                field.setText(want);
                field.setSelection(field.hasFocus() ? want.length() : 0);
                field.addTextChangedListener(this);
            }
        };
        field.addTextChangedListener(watcher);
        field.setOnFocusChangeListener((v, hasFocus) -> {
            field.removeTextChangedListener(watcher);
            String want = budgetText(field.getText().toString(), hasFocus);
            field.setText(want);
            if (hasFocus) field.setSelection(want.length());
            field.addTextChangedListener(watcher);
        });
    }

    /** "4500000" -> "4.500.000" khi đang gõ, "4.500.000 đ" khi không ở trong ô. */
    private static String budgetText(String text, boolean editing) {
        String digits = budgetDigits(text);
        if (digits.isEmpty()) return "";
        if (digits.length() > 15) digits = digits.substring(0, 15);
        String grouped = String.format(Locale.US, "%,d", Long.parseLong(digits)).replace(',', '.');
        return editing ? grouped : grouped + " đ";
    }

    // ---------- Ngày: dd/MM/yyyy (UI) <-> yyyy-MM-dd (API) ----------

    static String toApiDate(String uiDate) {
        if (uiDate == null) return null;
        String[] p = uiDate.trim().split("/");
        if (p.length != 3) return null;
        try {
            return String.format(Locale.US, "%04d-%02d-%02d",
                    Integer.parseInt(p[2]), Integer.parseInt(p[1]), Integer.parseInt(p[0]));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String toUiDate(String apiDate) {
        if (apiDate == null) return null;
        String[] p = apiDate.split("-");
        if (p.length != 3) return null;
        return p[2] + "/" + p[1] + "/" + p[0];
    }

    // ---------- Ảnh đại diện ----------

    interface ProfileListener {
        void onProfile(AccountModels.Profile profile);
    }

    /** Đọc ảnh vừa chọn rồi PUT /me/avatar. */
    static void uploadAvatar(Activity activity, Uri uri, ProfileListener listener) {
        String mime = activity.getContentResolver().getType(uri);
        if (mime == null || !(mime.equals("image/jpeg") || mime.equals("image/png") || mime.equals("image/webp"))) {
            AppNotificationHelper.showError(activity, "Vui lòng chọn ảnh JPG, PNG hoặc WEBP");
            return;
        }
        byte[] bytes;
        try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                if (out.size() > 5 * 1024 * 1024) {
                    AppNotificationHelper.showError(activity, "Ảnh đại diện tối đa 5MB");
                    return;
                }
            }
            bytes = out.toByteArray();
        } catch (IOException e) {
            AppNotificationHelper.showError(activity, "Không đọc được ảnh đã chọn");
            return;
        }

        RequestBody body = RequestBody.create(bytes, MediaType.parse(mime));
        MultipartBody.Part part = MultipartBody.Part.createFormData("avatar", "avatar", body);
        AppNotificationHelper.showInfo(activity, "Đang tải ảnh lên...");
        ApiClient.create(activity, AccountsApi.class).uploadAvatar(part)
                .enqueue(new ApiCallback<AccountModels.Profile>(activity) {
                    @Override
                    public void onSuccess(AccountModels.Profile profile) {
                        AppNotificationHelper.showSuccess(activity, "Đã cập nhật ảnh đại diện");
                        listener.onProfile(profile);
                    }

                    @Override
                    public void onError(String message) {
                        AppNotificationHelper.showError(activity, message);
                    }
                });
    }
}
