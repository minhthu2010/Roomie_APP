package com.example.roomie.ui.filter;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.roomie.R;
import com.example.roomie.common.BottomNavHelper;
import com.example.roomie.common.Occupations;
import com.example.roomie.ui.post.PostFormat;
import com.example.roomie.ui.search.RoomFormat;
import com.example.roomie.ui.search.SearchCriteria;
import com.google.android.material.slider.RangeSlider;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Bộ lọc phòng: ngân sách, loại chỗ ở, giới tính, tiện ích, ngày chuyển vào...
 * Không chọn địa chỉ ở đây (ô tìm kiếm lo phần "ở đâu"); chỉ có bán kính khi đang tìm quanh 1 điểm.
 * Nhận và trả SearchCriteria (SearchCriteria.EXTRA); "Xem phòng" áp dụng, "Xóa lọc" bỏ hết bộ lọc.
 */
public class BoLocActivity extends AppCompatActivity {

    private static final float BUDGET_MAX = 10_000_000f;
    /** Bước của thanh kéo (android:stepSize): giá trị đặt cho thanh phải là bội số của bước này */
    private static final float BUDGET_STEP = 500_000f;
    /** Ô nhập giá: tối đa 9 chữ số (999.999.999đ) */
    private static final int PRICE_MAX_DIGITS = 9;

    private SearchCriteria criteria;

    private TextView tvBudget;
    private RangeSlider rangeBudget;
    private EditText etPriceMin;
    private EditText etPriceMax;
    private TextView tvPriceError;
    /** Đang cập nhật thanh kéo / ô nhập bằng code: không xử lý lại như người dùng thay đổi */
    private boolean syncingPrice;
    // chip -> giá trị gửi API
    private final Map<Integer, String> roomTypeChips = new LinkedHashMap<>();
    private final Map<Integer, String> genderChips = new LinkedHashMap<>();
    private final Map<Integer, String> amenityChips = new LinkedHashMap<>();
    /** Tô lại các nhóm chip chọn 1 (bán kính, ngày chuyển vào...) theo criteria */
    private final List<Runnable> choiceBinders = new ArrayList<>();
    private TextView tvRadiusNote;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_bo_loc);
        BottomNavHelper.bind(this);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_root), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        SearchCriteria given = (SearchCriteria) getIntent().getSerializableExtra(SearchCriteria.EXTRA);
        criteria = given != null ? given.copy() : new SearchCriteria();

        roomTypeChips.put(R.id.chip_type_shared, "shared_room");
        roomTypeChips.put(R.id.chip_type_private, "private_room");
        roomTypeChips.put(R.id.chip_type_apartment, "apartment");
        roomTypeChips.put(R.id.chip_type_house, "whole_house");
        roomTypeChips.put(R.id.chip_type_studio, "studio");
        genderChips.put(R.id.chip_gender_female, "female");
        genderChips.put(R.id.chip_gender_male, "male");
        genderChips.put(R.id.chip_gender_any, null);
        amenityChips.put(R.id.img_amenity_ac, "air_conditioning");
        amenityChips.put(R.id.img_amenity_washer, "washing_machine");
        amenityChips.put(R.id.img_amenity_kitchen, "kitchen");
        amenityChips.put(R.id.img_amenity_parking, "parking");

        tvBudget = findViewById(R.id.tv_budget_range);
        rangeBudget = findViewById(R.id.range_budget);
        tvRadiusNote = findViewById(R.id.tv_radius_note);
        rangeBudget.setTickVisible(false);   // bước 500.000đ tạo 20 dấu chấm trên thanh
        etPriceMin = findViewById(R.id.et_price_min);
        etPriceMax = findViewById(R.id.et_price_max);
        tvPriceError = findViewById(R.id.tv_price_error);

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());

        // "Xóa lọc": bỏ bộ lọc; vị trí đang tìm (ô tìm kiếm) giữ nguyên
        findViewById(R.id.btn_clear_filter).setOnClickListener(v -> {
            criteria.clearFilters();
            bindAll();
        });

        findViewById(R.id.btn_apply_filter).setOnClickListener(v -> {
            if (!priceRangeValid()) {
                tvPriceError.setVisibility(View.VISIBLE);
                etPriceMax.requestFocus();
                return;
            }
            setResult(RESULT_OK, new Intent().putExtra(SearchCriteria.EXTRA, criteria));
            finish();
        });

        rangeBudget.addOnChangeListener((slider, value, fromUser) -> {
            if (!fromUser) return;
            List<Float> values = slider.getValues();
            float min = values.get(0);
            float max = values.get(1);
            criteria.minRent = min <= 0 ? null : (long) min;
            criteria.maxRent = max >= BUDGET_MAX ? null : (long) max;
            tvBudget.setText(RoomFormat.budgetLabel(this, criteria.minRent, criteria.maxRent));
            // Kéo thanh -> cập nhật ô nhập
            bindPriceInputs();
            tvPriceError.setVisibility(View.GONE);
        });
        // Nhập giá -> cập nhật thanh kéo
        etPriceMin.addTextChangedListener(new MoneyWatcher(etPriceMin, value -> {
            criteria.minRent = value == null || value == 0 ? null : value;
            onPriceTyped();
        }));
        etPriceMax.addTextChangedListener(new MoneyWatcher(etPriceMax, value -> {
            criteria.maxRent = value == null || value == 0 ? null : value;
            onPriceTyped();
        }));

        for (Map.Entry<Integer, String> e : roomTypeChips.entrySet()) {
            findViewById(e.getKey()).setOnClickListener(v -> {
                if (!criteria.roomTypes.remove(e.getValue())) criteria.roomTypes.add(e.getValue());
                bindChips();
            });
        }
        for (Map.Entry<Integer, String> e : genderChips.entrySet()) {
            findViewById(e.getKey()).setOnClickListener(v -> {
                criteria.gender = e.getValue();
                bindChips();
            });
        }
        for (Map.Entry<Integer, String> e : amenityChips.entrySet()) {
            ((View) findViewById(e.getKey()).getParent()).setOnClickListener(v -> {
                if (!criteria.amenities.remove(e.getValue())) criteria.amenities.add(e.getValue());
                bindChips();
            });
        }

        setupChoiceGroups();
        bindAll();
    }

    /** Các nhóm chip chọn 1 giá trị (null = "Bất kỳ" / mặc định) */
    private void setupChoiceGroups() {
        // 3 km là mặc định của server nên chọn 3 km = để trống
        setupChoice(R.id.group_radius,
                new String[]{km(1), km(2), km(3), km(5), km(10)},
                Arrays.asList(1, 2, null, 5, 10),
                () -> criteria.radiusKm, v -> criteria.radiusKm = v);
        setupChoice(R.id.group_post_kind,
                new String[]{getString(R.string.filter_any), getString(R.string.filter_post_kind_roommate),
                        getString(R.string.filter_post_kind_landlord)},
                Arrays.asList(null, "roommate", "landlord"),
                () -> criteria.postKind, v -> criteria.postKind = v);
        // Đối tượng: "Bất kỳ" + 6 mã (Occupations.CODES); phòng không giới hạn đối tượng luôn khớp
        List<String> occupationValues = new ArrayList<>();
        occupationValues.add(null);
        occupationValues.addAll(Occupations.CODES);
        String[] occupationLabels = new String[occupationValues.size()];
        occupationLabels[0] = getString(R.string.filter_any);
        for (int i = 1; i < occupationLabels.length; i++) {
            occupationLabels[i] = getString(Occupations.labelRes(occupationValues.get(i)));
        }
        setupChoice(R.id.group_occupation, occupationLabels, occupationValues,
                () -> criteria.occupation, v -> criteria.occupation = v);
        setupChoice(R.id.group_move_in,
                new String[]{getString(R.string.filter_any), getString(R.string.filter_move_in_now),
                        getString(R.string.filter_move_in_2w), getString(R.string.filter_move_in_1m)},
                Arrays.asList(null, 0, 14, 30),
                () -> criteria.moveInDays, v -> criteria.moveInDays = v);
        setupChoice(R.id.group_slots,
                new String[]{getString(R.string.filter_slots_1), getString(R.string.filter_slots_n, 2),
                        getString(R.string.filter_slots_n, 3)},
                Arrays.asList(null, 2, 3),
                () -> criteria.minSlots, v -> criteria.minSlots = v);
        setupChoice(R.id.group_area_min,
                new String[]{getString(R.string.filter_any), getString(R.string.filter_area_m2, 15),
                        getString(R.string.filter_area_m2, 20), getString(R.string.filter_area_m2, 30)},
                Arrays.asList(null, 15, 20, 30),
                () -> criteria.minArea, v -> criteria.minArea = v);
        setupChoice(R.id.group_deposit,
                new String[]{getString(R.string.filter_any), getString(R.string.filter_deposit_max, "1"),
                        getString(R.string.filter_deposit_max, "2"), getString(R.string.filter_deposit_max, "3")},
                Arrays.asList(null, 1_000_000L, 2_000_000L, 3_000_000L),
                () -> criteria.maxDeposit, v -> criteria.maxDeposit = v);
    }

    private String km(int value) {
        return getString(R.string.filter_radius_km, value);
    }

    private <T> void setupChoice(int groupId, String[] labels, List<T> values, Supplier<T> getter, Consumer<T> setter) {
        LinearLayout group = findViewById(groupId);
        List<TextView> chips = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            TextView chip = new TextView(this);
            chip.setText(labels[i]);
            chip.setTextSize(14);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.setMarginStart(dp(10));
            T value = values.get(i);
            chip.setOnClickListener(v -> {
                setter.accept(value);
                bindChoices();
            });
            group.addView(chip, lp);
            chips.add(chip);
        }
        choiceBinders.add(() -> {
            T current = getter.get();
            for (int i = 0; i < chips.size(); i++) styleChip(chips.get(i), null, Objects.equals(values.get(i), current));
        });
    }

    private void bindChoices() {
        for (Runnable r : choiceBinders) r.run();
        // Bán kính chỉ có nghĩa khi đang tìm quanh trường / địa chỉ / vị trí của bạn
        int radius = criteria.hasDistanceOrigin() ? View.VISIBLE : View.GONE;
        findViewById(R.id.tv_radius_title).setVisibility(radius);
        findViewById(R.id.scroll_radius).setVisibility(radius);
        tvRadiusNote.setVisibility(radius);
        if (criteria.hasDistanceOrigin()) {
            tvRadiusNote.setText(getString(R.string.filter_radius_note_on, criteria.locationLabel()));
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // ---------- Giá: thanh kéo và ô nhập đồng bộ 2 chiều ----------

    /** Đặt thanh kéo theo criteria. Giá nhập lẻ (vd 2.300.000) thì thanh về bước gần nhất, criteria giữ đúng số đã nhập. */
    private void bindPriceSlider() {
        float min = snap(criteria.minRent != null ? criteria.minRent : 0f);
        float max = snap(criteria.maxRent != null ? criteria.maxRent : BUDGET_MAX);
        syncingPrice = true;
        rangeBudget.setValues(Math.min(min, max), Math.max(min, max));
        syncingPrice = false;
        tvBudget.setText(RoomFormat.budgetLabel(this, criteria.minRent, criteria.maxRent));
    }

    /** Ô nhập theo criteria; không giới hạn thì để trống (hiện gợi ý). */
    private void bindPriceInputs() {
        syncingPrice = true;
        setMoneyText(etPriceMin, criteria.minRent);
        setMoneyText(etPriceMax, criteria.maxRent);
        syncingPrice = false;
    }

    private void onPriceTyped() {
        bindPriceSlider();
        // Đang sửa thì chỉ ẩn lỗi khi đã hợp lệ; lỗi hiện khi bấm "Xem phòng"
        if (priceRangeValid()) tvPriceError.setVisibility(View.GONE);
    }

    private boolean priceRangeValid() {
        return criteria.minRent == null || criteria.maxRent == null || criteria.minRent <= criteria.maxRent;
    }

    private static float snap(float value) {
        float clamped = Math.max(0f, Math.min(BUDGET_MAX, value));
        return Math.round(clamped / BUDGET_STEP) * BUDGET_STEP;
    }

    private static void setMoneyText(EditText et, Long value) {
        String text = value == null ? "" : PostFormat.groupThousands(value);
        if (!text.equals(et.getText().toString())) {
            et.setText(text);
            if (et.hasFocus()) et.setSelection(text.length());
        }
    }

    /** Ô nhập tiền: chỉ giữ chữ số, tự thêm dấu chấm hàng nghìn (1.500.000), báo giá trị (null khi trống). */
    private class MoneyWatcher implements TextWatcher {
        private final EditText et;
        private final Consumer<Long> onValue;

        MoneyWatcher(EditText et, Consumer<Long> onValue) {
            this.et = et;
            this.onValue = onValue;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {}

        @Override
        public void afterTextChanged(Editable s) {
            if (syncingPrice) return;
            String digits = s.toString().replaceAll("\\D", "").replaceFirst("^0+(?=\\d)", "");
            if (digits.length() > PRICE_MAX_DIGITS) digits = digits.substring(0, PRICE_MAX_DIGITS);
            Long value = digits.isEmpty() ? null : Long.parseLong(digits);
            String formatted = value == null ? "" : PostFormat.groupThousands(value);
            if (!formatted.equals(s.toString())) {
                syncingPrice = true;
                et.setText(formatted);
                et.setSelection(formatted.length());
                syncingPrice = false;
            }
            onValue.accept(value);
        }
    }

    private void bindAll() {
        bindPriceSlider();
        bindPriceInputs();
        tvPriceError.setVisibility(View.GONE);
        bindChips();
        bindChoices();
    }

    private void bindChips() {
        for (Map.Entry<Integer, String> e : roomTypeChips.entrySet()) {
            styleChip(findViewById(e.getKey()), null, criteria.roomTypes.contains(e.getValue()));
        }
        for (Map.Entry<Integer, String> e : genderChips.entrySet()) {
            boolean selected = e.getValue() == null ? criteria.gender == null : e.getValue().equals(criteria.gender);
            styleChip(findViewById(e.getKey()), null, selected);
        }
        for (Map.Entry<Integer, String> e : amenityChips.entrySet()) {
            ImageView icon = findViewById(e.getKey());
            View chip = (View) icon.getParent();
            TextView label = (TextView) ((ViewGroup) chip).getChildAt(1);
            boolean selected = criteria.amenities.contains(e.getValue());
            chip.setBackgroundResource(selected ? R.drawable.bg_chip_selected : R.drawable.bg_chip_unselected);
            styleChip(label, icon, selected);
            restorePadding(chip, 14);
        }
    }

    private void styleChip(TextView chip, ImageView icon, boolean selected) {
        int color = getColor(selected ? R.color.white : R.color.text_primary);
        chip.setTextColor(color);
        chip.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        if (icon != null) {
            icon.setImageTintList(ColorStateList.valueOf(color));
            return;
        }
        chip.setBackgroundResource(selected ? R.drawable.bg_chip_selected : R.drawable.bg_chip_unselected);
        restorePadding(chip, 16);
    }

    // setBackgroundResource xóa padding đặt trong XML
    private void restorePadding(View v, int horizontalDp) {
        float d = getResources().getDisplayMetrics().density;
        v.setPadding((int) (horizontalDp * d), (int) (10 * d), (int) (horizontalDp * d), (int) (10 * d));
    }

}
