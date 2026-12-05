package com.example.roomie.ui.post;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.content.DialogInterface;
import android.text.InputFilter;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.example.roomie.R;
import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.common.Occupations;
import com.example.roomie.data.posts.PostModels;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.materialswitch.MaterialSwitch;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Form bước 1–4 của PostFlowActivity (bước 4 nằm ở {@link LocationStep}): đổ dữ liệu từ GET /me/room-posts/:postId vào các ô,
 * đọc lại thành body PATCH và kiểm tra nhẹ phía app. Server vẫn kiểm tra lại toàn bộ.
 */
class PostForm {

    private static final long MAX_MONEY = 1_000_000_000L;
    private static final int MAX_TITLE = 80;
    /** Các bước có form (đọc/ghi qua PATCH) */
    static final int FIRST_FORM_STEP = 1;
    static final int LAST_FORM_STEP = 4;

    private static final String[] ROOM_TYPES =
            {"shared_room", "private_room", "apartment", "whole_house", "studio"};
    private static final int[] ROOM_TYPE_CHIPS = {R.id.chip_room_shared, R.id.chip_room_private,
            R.id.chip_room_apartment, R.id.chip_room_house, R.id.chip_room_studio};

    private final Activity activity;

    /** Lựa chọn số người: 0 = chưa chọn, 1–3 = nút, CHOICE_OTHER = nút "Khác" (nhập số) */
    private static final int CHOICE_OTHER = 4;
    private static final int[] ROOMMATE_LABELS =
            {R.string.post_roommates_1, R.string.post_roommates_2, R.string.post_roommates_3};
    private static final int[] SLOT_LABELS = {R.string.post_slots_1, R.string.post_slots_2, R.string.post_slots_3};

    // bước 1
    private final TextView cardKindRoommate;
    private final TextView cardKindLandlord;
    private final TextView tvKindLocked;
    private final EditText etTitle;
    private final EditText etDescription;
    private final ChipGroup chipGroupRoomType;
    private final TextView tvLabelRoommates;
    private final TextView[] roommateButtons;   // 1, 2, 3, "Khác"
    private final EditText etRoommatesOther;
    private final View layoutCurrentOccupants;
    private final EditText etCurrentOccupants;
    private final EditText etMoveInDate;
    private String postKind = PostFormat.KIND_ROOMMATE;
    private boolean kindLocked;            // bài đã gửi duyệt: không đổi loại bài
    private int seekingChoice;             // 0 = chưa chọn
    @Nullable private String availableFrom; // yyyy-MM-dd
    @Nullable private Runnable onKindChanged;

    // bước 2
    private final EditText etRent;
    private final EditText etArea;
    private final EditText etDeposit;
    private final EditText etUtility;
    private final ChipGroup chipGroupAmenities;
    private final Set<String> selectedAmenities = new HashSet<>();
    private boolean amenitiesShown;

    // bước 3
    private final ChipGroup chipGroupGender;
    private final ChipGroup chipGroupOccupation;
    private List<String> selectedOccupations = new ArrayList<>(); // đã sắp thứ tự; rỗng = "Không yêu cầu"
    private boolean renderingOccupations; // đang tô lại chip: bỏ qua listener
    private final Chip chipNoSmoking;
    private final EditText etExpectations;
    private final EditText etPhone;
    private final MaterialSwitch switchZalo;
    private final MaterialSwitch switchCall;

    private final TextView tvStep3Title;

    // bước 4
    private final LocationStep location;

    PostForm(Activity activity, LocationStep location) {
        this.activity = activity;
        this.location = location;
        cardKindRoommate = activity.findViewById(R.id.card_kind_roommate);
        cardKindLandlord = activity.findViewById(R.id.card_kind_landlord);
        tvKindLocked = activity.findViewById(R.id.tv_kind_locked);
        etTitle = activity.findViewById(R.id.et_post_title);
        etDescription = activity.findViewById(R.id.et_post_description);
        chipGroupRoomType = activity.findViewById(R.id.chip_group_room_type);
        tvLabelRoommates = activity.findViewById(R.id.tv_label_roommates);
        roommateButtons = new TextView[]{activity.findViewById(R.id.btn_roommate_1),
                activity.findViewById(R.id.btn_roommate_2), activity.findViewById(R.id.btn_roommate_3),
                activity.findViewById(R.id.btn_roommate_other)};
        etRoommatesOther = activity.findViewById(R.id.et_roommates_other);
        layoutCurrentOccupants = activity.findViewById(R.id.layout_current_occupants);
        etCurrentOccupants = activity.findViewById(R.id.et_current_occupants);
        etCurrentOccupants.setHint(activity.getString(R.string.post_hint_current_occupants,
                PostFormat.MAX_CURRENT_OCCUPANTS));
        etMoveInDate = activity.findViewById(R.id.et_move_in_date);
        tvStep3Title = activity.findViewById(R.id.tv_title_roommate_step);

        etRent = activity.findViewById(R.id.et_rent_price);
        etArea = activity.findViewById(R.id.et_room_area);
        etDeposit = activity.findViewById(R.id.et_deposit_amount);
        etUtility = activity.findViewById(R.id.et_utility_bills);
        chipGroupAmenities = activity.findViewById(R.id.chip_group_amenities);

        chipGroupGender = activity.findViewById(R.id.chip_group_gender);
        chipGroupOccupation = activity.findViewById(R.id.chip_group_occupation);
        chipNoSmoking = activity.findViewById(R.id.chip_no_smoking);
        etExpectations = activity.findViewById(R.id.et_expectations);
        etPhone = activity.findViewById(R.id.et_phone);
        switchZalo = activity.findViewById(R.id.switch_zalo);
        switchCall = activity.findViewById(R.id.switch_call);

        setupListeners();
        applyPostKind(PostFormat.KIND_ROOMMATE, false);
        selectRoommates(0);
        chipGroupGender.check(R.id.chip_no_pref);
        renderOccupations();
    }

    /** PostFlowActivity cập nhật thanh tiến độ (5 hay 6 bước) khi người dùng đổi loại bài. */
    void setOnKindChanged(@Nullable Runnable listener) {
        onKindChanged = listener;
    }

    boolean isLandlord() {
        return PostFormat.isLandlord(postKind);
    }

    private void setupListeners() {
        cardKindRoommate.setOnClickListener(v -> onKindClicked(PostFormat.KIND_ROOMMATE));
        cardKindLandlord.setOnClickListener(v -> onKindClicked(PostFormat.KIND_LANDLORD));
        // Đối tượng: mỗi chip giữ mã trong tag, chip "Không yêu cầu" không có tag (= null)
        for (int i = 0; i < chipGroupOccupation.getChildCount(); i++) {
            Chip chip = (Chip) chipGroupOccupation.getChildAt(i);
            final String code = chip.getId() == R.id.chip_occupation_any ? null : (String) chip.getTag();
            chip.setOnCheckedChangeListener((button, checked) -> {
                if (renderingOccupations) return;
                selectedOccupations = Occupations.applyChip(selectedOccupations, code, checked);
                renderOccupations();
            });
        }
        for (int i = 0; i < roommateButtons.length; i++) {
            final int choice = i + 1; // nút thứ 4 là CHOICE_OTHER
            roommateButtons[i].setOnClickListener(v -> selectRoommates(choice));
        }

        // Ô ngày chỉ để hiển thị: EditText phủ gần hết khung nên phải gắn listener cho cả hai
        View.OnClickListener openPicker = v -> showDatePicker();
        activity.findViewById(R.id.layout_move_in_date).setOnClickListener(openPicker);
        etMoveInDate.setOnClickListener(openPicker);
        etMoveInDate.setShowSoftInputOnFocus(false);

        setupMoneyField(etRent);
        setupMoneyField(etDeposit);
        setupAreaField();
    }

    // ---------- Đổ dữ liệu ----------

    void fill(PostModels.MyPost p) {
        fillStep1(p);
        fillStep2(p);
        fillStep3(p);
        location.fill(p);
    }

    void fillStep1(PostModels.MyPost p) {
        etTitle.setText(orEmpty(p.title));
        etDescription.setText(orEmpty(p.description));
        chipGroupRoomType.clearCheck();
        for (int i = 0; i < ROOM_TYPES.length; i++) {
            if (ROOM_TYPES[i].equals(p.roomType)) chipGroupRoomType.check(ROOM_TYPE_CHIPS[i]);
        }
        // Chỉ bản nháp đổi được loại bài (server chặn với bài đã gửi duyệt)
        kindLocked = p.moderationStatus != null && !"draft".equals(p.moderationStatus);
        applyPostKind(PostFormat.isLandlord(p.postKind) ? PostFormat.KIND_LANDLORD : PostFormat.KIND_ROOMMATE, false);
        Integer n = p.seekingRoommates;
        if (n != null && n > 3) {
            etRoommatesOther.setText(String.valueOf(n));
            selectRoommates(CHOICE_OTHER);
        } else {
            etRoommatesOther.setText("");
            selectRoommates(n == null ? 0 : Math.max(n, 0));
        }
        etRoommatesOther.setError(null);
        etCurrentOccupants.setText(p.currentOccupants == null ? "" : String.valueOf(p.currentOccupants));
        etCurrentOccupants.setError(null);
        setAvailableFrom(p.availableFrom);
    }

    void fillStep2(PostModels.MyPost p) {
        etRent.setText(p.monthlyRent == null ? "" : formatMoney(p.monthlyRent));
        etDeposit.setText(p.depositAmount == null ? "" : formatMoney(p.depositAmount));
        etArea.setError(null);
        etArea.setText(p.areaM2 == null ? "" : areaDisplay(PostFormat.formatArea(p.areaM2)));
        etUtility.setText(orEmpty(p.utilityCostNote));
        selectedAmenities.clear();
        if (p.amenityCodes != null) selectedAmenities.addAll(p.amenityCodes);
        for (int i = 0; i < chipGroupAmenities.getChildCount(); i++) {
            Chip chip = (Chip) chipGroupAmenities.getChildAt(i);
            chip.setChecked(selectedAmenities.contains((String) chip.getTag()));
        }
    }

    void fillStep3(PostModels.MyPost p) {
        chipGroupGender.check("female".equals(p.preferredGender) ? R.id.chip_female
                : "male".equals(p.preferredGender) ? R.id.chip_male : R.id.chip_no_pref);
        // Chỉ đọc giá trị cũ khi backend chưa trả preferredOccupations
        selectedOccupations = Occupations.fromApi(p.preferredOccupations, p.preferredOccupation);
        renderOccupations();
        chipNoSmoking.setChecked(Boolean.FALSE.equals(p.smokingAllowed));
        etExpectations.setText(orEmpty(p.roommateExpectations));
        setPhoneText(PostFormat.normalizePhone(p.contactPhone));
        switchZalo.setChecked(!Boolean.FALSE.equals(p.allowZalo));
        switchCall.setChecked(!Boolean.FALSE.equals(p.allowCall));
    }

    /** Tô chip đối tượng theo selectedOccupations; "Không yêu cầu" sáng khi danh sách rỗng. */
    private void renderOccupations() {
        renderingOccupations = true;
        for (int i = 0; i < chipGroupOccupation.getChildCount(); i++) {
            Chip chip = (Chip) chipGroupOccupation.getChildAt(i);
            chip.setChecked(chip.getId() == R.id.chip_occupation_any
                    ? selectedOccupations.isEmpty()
                    : selectedOccupations.contains((String) chip.getTag()));
        }
        renderingOccupations = false;
    }

    /** Dựng chip tiện ích từ GET /amenities; giữ lựa chọn đã đổ vào trước đó. */
    void showAmenities(List<PostModels.Amenity> amenities) {
        chipGroupAmenities.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(activity);
        for (PostModels.Amenity a : amenities) {
            Chip chip = (Chip) inflater.inflate(R.layout.item_amenity_chip, chipGroupAmenities, false);
            chip.setText(a.name);
            chip.setTag(a.code);
            chip.setChecked(selectedAmenities.contains(a.code));
            chip.setOnCheckedChangeListener((button, checked) -> {
                if (checked) selectedAmenities.add(a.code);
                else selectedAmenities.remove(a.code);
            });
            chipGroupAmenities.addView(chip);
        }
        amenitiesShown = true;
    }

    // ---------- Đọc form thành body PATCH (null = có lỗi, đã báo người dùng) ----------

    /** Có báo lỗi tại ô (dùng khi người dùng rời bước). */
    @Nullable
    PostModels.UpdatePostRequest buildStep(int step) {
        return buildStep(step, true);
    }

    /**
     * JSON các trường của một bước, để so với lần lưu thành công gần nhất.
     * Không báo lỗi; form đang sai thì trả null.
     */
    @Nullable
    JsonObject snapshot(int step) {
        PostModels.UpdatePostRequest req = buildStep(step, false);
        return req == null ? null : req.toJson();
    }

    private boolean reporting;

    @Nullable
    private PostModels.UpdatePostRequest buildStep(int step, boolean report) {
        reporting = report;
        switch (step) {
            case 1: return buildStep1();
            case 2: return buildStep2();
            case 3: return buildStep3();
            case 4: return location.build(); // kiểm tra bắt buộc riêng ở LocationStep.validateForNext()
            default: return new PostModels.UpdatePostRequest();
        }
    }

    private PostModels.UpdatePostRequest buildStep1() {
        PostModels.UpdatePostRequest req = new PostModels.UpdatePostRequest();
        String title = text(etTitle);
        if (title.length() > MAX_TITLE) return fail(etTitle, R.string.post_error_title_too_long);
        req.title = title;                 // "" = xóa tiêu đề
        req.description = text(etDescription);
        int checked = chipGroupRoomType.getCheckedChipId();
        for (int i = 0; i < ROOM_TYPE_CHIPS.length; i++) {
            if (ROOM_TYPE_CHIPS[i] == checked) req.roomType = ROOM_TYPES[i];
        }
        req.postKind = postKind;
        if (seekingChoice == CHOICE_OTHER) {
            // "Khác": 4–10 (ở ghép) hoặc 4–100 (chủ nhà); để trống cũng là lỗi vì đã chọn "Khác"
            Integer n = PostFormat.parseCount(text(etRoommatesOther), PostFormat.MIN_OTHER_SLOTS,
                    PostFormat.maxSlots(postKind));
            if (n == null || n == PostFormat.INVALID_COUNT) return fail(etRoommatesOther, otherRangeMessage());
            req.seekingRoommates = n;
        } else if (seekingChoice > 0) {
            req.seekingRoommates = seekingChoice;
        }
        // Số người đang ở: chỉ bài ở ghép; bài chủ nhà không gửi (server tự đặt null)
        if (!isLandlord()) {
            Integer m = PostFormat.parseCount(text(etCurrentOccupants), 0, PostFormat.MAX_CURRENT_OCCUPANTS);
            if (m == null) req.clear("currentOccupants");  // để trống; chỉ thành PATCH khi trước đó đã có số
            else if (m == PostFormat.INVALID_COUNT) {
                return fail(etCurrentOccupants, activity.getString(R.string.post_error_current_occupants,
                        PostFormat.MAX_CURRENT_OCCUPANTS));
            } else req.currentOccupants = m;
        }
        if (availableFrom != null) req.availableFrom = availableFrom;
        else req.clear("availableFrom");
        return req;
    }

    private PostModels.UpdatePostRequest buildStep2() {
        PostModels.UpdatePostRequest req = new PostModels.UpdatePostRequest();
        String rent = digits(etRent);
        if (!rent.isEmpty()) {           // giá thuê không xóa được, chỉ bắt buộc khi gửi duyệt
            Long value = parseMoney(rent);
            if (value == null) return fail(etRent, R.string.post_error_rent_invalid);
            req.monthlyRent = value;
        }
        String deposit = digits(etDeposit);
        if (deposit.isEmpty()) {
            req.clear("depositAmount");
        } else {
            Long value = parseMoney(deposit);
            if (value == null) return fail(etDeposit, R.string.post_error_deposit_invalid);
            req.depositAmount = value;
        }
        Double area = PostFormat.parseArea(text(etArea));
        if (area == null) req.clear("areaM2");               // xóa trống ô = xóa diện tích
        else if (area.isNaN()) return fail(etArea, R.string.post_error_area_invalid);
        else req.areaM2 = area;
        req.utilityCostNote = text(etUtility);
        // Chưa tải được danh sách tiện ích thì không gửi, tránh xóa mất tiện ích đã lưu
        if (amenitiesShown) {
            List<String> codes = new ArrayList<>(selectedAmenities);
            Collections.sort(codes); // thứ tự cố định để so sánh với lần lưu trước
            req.amenityCodes = codes;
        }
        return req;
    }

    private PostModels.UpdatePostRequest buildStep3() {
        if (!switchZalo.isChecked() && !switchCall.isChecked()) {
            if (reporting) {
                AppNotificationHelper.showError(activity, activity.getString(R.string.post_error_contact_required));
            }
            return null;
        }
        PostModels.UpdatePostRequest req = new PostModels.UpdatePostRequest();
        int gender = chipGroupGender.getCheckedChipId();
        req.preferredGender = gender == R.id.chip_female ? "female" : gender == R.id.chip_male ? "male" : "any";
        // Luôn gửi (kể cả rỗng), đã sắp thứ tự cố định để so snapshot ổn định
        req.preferredOccupations = new ArrayList<>(selectedOccupations);
        if (chipNoSmoking.isChecked()) req.smokingAllowed = false;
        else req.clear("smokingAllowed");  // bỏ chọn = không yêu cầu
        req.roommateExpectations = text(etExpectations);
        // SĐT để trống chỉ bị nhắc (bắt buộc khi gửi duyệt); có nhập mà sai định dạng thì chặn
        String phone = PostFormat.normalizePhone(text(etPhone));
        if (!phone.isEmpty() && !PostFormat.isValidPhone(phone)) return fail(etPhone, R.string.post_error_phone_invalid);
        req.contactPhone = phone;
        req.allowZalo = switchZalo.isChecked();
        req.allowCall = switchCall.isChecked();
        return req;
    }

    // ---------- Còn thiếu (chỉ nhắc, không chặn) ----------

    /**
     * Các trường bắt buộc còn trống của bước 1–3 (tên ngắn để ghép vào câu nhắc). Không báo lỗi tại ô.
     * Khớp với điều kiện của submitPost trên server.
     */
    List<String> missing(int step) {
        List<String> out = new ArrayList<>();
        switch (step) {
            case 1:
                if (text(etTitle).isEmpty()) out.add(activity.getString(R.string.post_missing_title));
                if (text(etDescription).isEmpty()) out.add(activity.getString(R.string.post_missing_description));
                if (chipGroupRoomType.getCheckedChipId() == View.NO_ID) {
                    out.add(activity.getString(R.string.post_missing_room_type));
                }
                break;
            case 2:
                Long rent = parseMoney(digits(etRent));
                if (rent == null || rent <= 0) out.add(activity.getString(R.string.post_missing_rent));
                break;
            case 3:
                if (text(etPhone).isEmpty()) out.add(activity.getString(R.string.post_missing_phone));
                break;
            default:
                break;
        }
        return out;
    }

    /**
     * Ô SĐT có maxLength=10 và LengthFilter cắt cả chữ đặt bằng setText. SĐT cũ dài hơn (lưu trước khi đổi
     * quy tắc) phải hiện đủ để người dùng thấy lỗi và tự sửa, không bị cắt lặng lẽ thành số "đúng".
     */
    private void setPhoneText(String phone) {
        InputFilter[] filters = etPhone.getFilters();
        etPhone.setFilters(new InputFilter[0]);
        etPhone.setText(phone);
        etPhone.setFilters(filters);
        etPhone.setError(null);
    }

    private PostModels.UpdatePostRequest fail(EditText field, int messageRes) {
        return fail(field, activity.getString(messageRes));
    }

    private PostModels.UpdatePostRequest fail(EditText field, String message) {
        if (!reporting) return null;
        field.setError(message);
        field.requestFocus();
        AppNotificationHelper.showError(activity, message);
        return null;
    }

    // ---------- Bước 1: loại bài, số người, ngày chuyển vào ----------

    private void onKindClicked(String kind) {
        if (kindLocked || kind.equals(postKind)) return;
        applyPostKind(kind, true);
    }

    /**
     * Đổi giao diện theo loại bài: thẻ đang chọn, nhãn số người, ô "Số người đang ở", tiêu đề bước 3.
     * fromUser: người dùng vừa bấm thẻ => kiểm tra lại ô "Khác" (chủ nhà 50 người -> ở ghép thì báo lỗi tại ô).
     */
    private void applyPostKind(String kind, boolean fromUser) {
        postKind = kind;
        boolean landlord = isLandlord();
        bindKindCard(cardKindRoommate, !landlord);
        bindKindCard(cardKindLandlord, landlord);
        tvKindLocked.setVisibility(kindLocked ? View.VISIBLE : View.GONE);

        tvLabelRoommates.setText(landlord ? R.string.post_label_slots_landlord : R.string.post_label_roommates);
        int[] labels = landlord ? SLOT_LABELS : ROOMMATE_LABELS;
        for (int i = 0; i < labels.length; i++) roommateButtons[i].setText(labels[i]);
        etRoommatesOther.setHint(otherRangeMessage());
        layoutCurrentOccupants.setVisibility(landlord ? View.GONE : View.VISIBLE);
        if (landlord) etCurrentOccupants.setError(null);
        tvStep3Title.setText(landlord ? R.string.post_step3_title_landlord : R.string.post_step3_title_roommate);

        if (!fromUser) return;
        etRoommatesOther.setError(null);
        if (seekingChoice == CHOICE_OTHER) {
            Integer n = PostFormat.parseCount(text(etRoommatesOther), PostFormat.MIN_OTHER_SLOTS,
                    PostFormat.maxSlots(postKind));
            if (n != null && n == PostFormat.INVALID_COUNT) etRoommatesOther.setError(otherRangeMessage());
        }
        if (onKindChanged != null) onKindChanged.run();
    }

    private void bindKindCard(TextView card, boolean selected) {
        card.setBackgroundResource(selected ? R.drawable.bg_chip_highlight : R.drawable.bg_chip_outline);
        card.setTypeface(null, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        card.setEnabled(!kindLocked);
        card.setAlpha(kindLocked && !selected ? 0.5f : 1f);
    }

    /** "Nhập số từ 4 đến 10" / "... đến 100" theo loại bài */
    private String otherRangeMessage() {
        return activity.getString(R.string.post_count_range, PostFormat.MIN_OTHER_SLOTS, PostFormat.maxSlots(postKind));
    }

    private void selectRoommates(int choice) {
        seekingChoice = choice;
        for (int i = 0; i < roommateButtons.length; i++) {
            boolean selected = i + 1 == choice;
            roommateButtons[i].setBackgroundResource(selected ? R.drawable.bg_chip_highlight : R.drawable.bg_chip_outline);
            roommateButtons[i].setTypeface(null, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
        boolean other = choice == CHOICE_OTHER;
        etRoommatesOther.setVisibility(other ? View.VISIBLE : View.GONE);
        if (!other) etRoommatesOther.setError(null);
    }

    private void showDatePicker() {
        Calendar today = Calendar.getInstance();
        int[] saved = PostFormat.pickerDate(availableFrom);
        int year = saved != null ? saved[0] : today.get(Calendar.YEAR);
        int month0 = saved != null ? saved[1] : today.get(Calendar.MONTH);
        int day = saved != null ? saved[2] : today.get(Calendar.DAY_OF_MONTH);
        // DatePicker trả tháng đếm từ 0; PostFormat.isoDate tự +1
        DatePickerDialog dialog = new DatePickerDialog(activity,
                (picker, y, m, d) -> setAvailableFrom(PostFormat.isoDate(y, m, d)), year, month0, day);
        // Không cho chọn ngày đã qua (ngày đang lưu đã qua thì DatePicker tự nhảy về hôm nay)
        today.set(Calendar.HOUR_OF_DAY, 0);
        today.set(Calendar.MINUTE, 0);
        today.set(Calendar.SECOND, 0);
        today.set(Calendar.MILLISECOND, 0);
        dialog.getDatePicker().setMinDate(today.getTimeInMillis());
        dialog.setButton(DialogInterface.BUTTON_NEUTRAL, activity.getString(R.string.post_clear_date),
                (d, which) -> setAvailableFrom(null));
        dialog.show();
    }

    private void setAvailableFrom(@Nullable String isoDate) {
        availableFrom = isoDate;
        etMoveInDate.setText(isoDate == null ? "" : PostFormat.displayDate(isoDate));
    }

    // ---------- Bước 2: tiền ----------

    /** Đang sửa: chỉ còn chữ số; rời ô: hiện "3.800.000 đ". */
    private void setupMoneyField(EditText field) {
        field.setOnFocusChangeListener((v, hasFocus) -> {
            String raw = digits(field);
            if (hasFocus) {
                field.setText(raw);
                field.setSelection(raw.length());
            } else {
                Long value = parseMoney(raw);
                if (value != null) field.setText(formatMoney(value));
            }
        });
    }

    private String formatMoney(long value) {
        return activity.getString(R.string.post_money_format, PostFormat.groupThousands(value));
    }

    @Nullable
    private static Long parseMoney(String digits) {
        if (digits.isEmpty() || digits.length() > 10) return null;
        long value = Long.parseLong(digits);
        return value > MAX_MONEY ? null : value;
    }

    private static String digits(EditText field) {
        return field.getText().toString().replaceAll("[^0-9]", "");
    }

    // ---------- Bước 2: diện tích ----------

    /**
     * Gõ được cả "28,5" lẫn "28.5" (android:digits), chỉ một dấu thập phân và một chữ số sau dấu.
     * Đang sửa: chỉ còn số; rời ô: hiện "28,5 m²", hoặc báo lỗi ngay nếu ngoài (0, 1000].
     */
    private void setupAreaField() {
        etArea.setFilters(new InputFilter[]{(source, start, end, dest, dstart, dend) -> {
            String result = dest.subSequence(0, dstart) + source.subSequence(start, end).toString()
                    + dest.subSequence(dend, dest.length());
            return PostFormat.isAreaTyping(result) ? null : "";
        }});
        etArea.setOnFocusChangeListener((v, hasFocus) -> {
            String raw = PostFormat.stripArea(text(etArea));
            if (hasFocus) {
                etArea.setText(raw);
                etArea.setSelection(raw.length());
                return;
            }
            Double value = PostFormat.parseArea(raw);
            if (value == null) {
                etArea.setError(null);
            } else if (value.isNaN()) {
                etArea.setError(activity.getString(R.string.post_error_area_invalid));
            } else {
                etArea.setError(null);
                etArea.setText(areaDisplay(PostFormat.formatArea(value)));
            }
        });
    }

    private String areaDisplay(String number) {
        return activity.getString(R.string.post_area_format, number);
    }

    private static String text(EditText field) {
        return field.getText().toString().trim();
    }

    private static String orEmpty(@Nullable String s) {
        return s == null ? "" : s;
    }
}
