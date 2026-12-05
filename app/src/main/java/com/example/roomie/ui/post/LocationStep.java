package com.example.roomie.ui.post;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ListPopupWindow;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.location.LocationManagerCompat;

import com.example.roomie.R;
import com.example.roomie.common.AppNotificationHelper;
import com.example.roomie.data.discovery.DiscoveryApi;
import com.example.roomie.data.discovery.PlaceModels;
import com.example.roomie.data.posts.PostModels;
import com.example.roomie.data.remote.ApiCallback;
import com.example.roomie.data.remote.ApiClient;
import com.example.roomie.data.remote.ApiResponse;
import com.example.roomie.ui.map.MapSupport;
import com.example.roomie.ui.search.ProvinceStore;

import org.osmdroid.api.IGeoPoint;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.CopyrightOverlay;
import org.osmdroid.views.overlay.Overlay;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import retrofit2.Call;

/**
 * Bước 4 của PostFlowActivity: chọn tỉnh/phường, nhập số nhà và ghim vị trí trên bản đồ (tâm bản đồ = vị trí ghim).
 * Dùng API tra cứu của C (DiscoveryApi) và MapSupport của C (chỉ gọi, không sửa).
 * <p>
 * Tọa độ chỉ được lưu khi người dùng đã thật sự chọn vị trí ({@link #pinChosen}): bản nháp đã có tọa độ,
 * chọn phường (lấy được tâm phường), chọn gợi ý địa chỉ, tự kéo bản đồ hoặc dùng vị trí hiện tại.
 * Tâm mặc định (tâm tỉnh, TP.HCM) chỉ để hiển thị, không bao giờ được lưu.
 */
class LocationStep {

    private static final double DEFAULT_LAT = 10.776889;   // TP.HCM
    private static final double DEFAULT_LNG = 106.700806;
    private static final double ZOOM_PIN = 17;
    private static final double ZOOM_WARD = 15;
    private static final double ZOOM_PROVINCE = 12;
    private static final int MIN_SUGGEST_CHARS = 3;
    private static final long SUGGEST_DELAY_MS = 300;
    private static final long LOCATION_TIMEOUT_MS = 10_000;
    private static final long LAST_KNOWN_MAX_AGE_MS = 2 * 60 * 1000;
    // Lãnh thổ Việt Nam (khớp kiểm tra của server)
    private static final double MIN_LAT = 7, MAX_LAT = 24, MIN_LNG = 102, MAX_LNG = 118;

    private final AppCompatActivity activity;
    private final DiscoveryApi api;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final TextView tvProvince;
    private final TextView tvWard;
    private final TextView tvAreaError;
    private final EditText etStreet;
    private final MapView map;
    private final TextView tvPinError;
    private final ProgressBar progressMyLocation;
    private final TextView tvAddressTitle;
    private final TextView tvAddressSubtitle;

    // Lựa chọn hiện tại
    @Nullable private String provinceCode;
    @Nullable private String provinceName;
    @Nullable private String wardCode;
    @Nullable private String wardName;
    @Nullable private Double wardLat;     // tâm phường (để nhảy bản đồ và cảnh báo ghim xa)
    @Nullable private Double wardLng;

    // Vị trí ghim
    private boolean pinChosen;
    private double pinLat;
    private double pinLng;
    /** Người dùng đã kéo bản đồ sau lần đặt tâm gần nhất: vị trí ghim lấy từ tâm bản đồ. */
    private boolean followMapCenter;

    // Đặt tâm bản đồ: chỉ làm khi bước 4 đang hiện và MapView đã có kích thước
    private boolean shown;
    private boolean everCentered;
    @Nullable private GeoPoint pendingCenter;
    private double pendingZoom;

    @Nullable private List<PlaceModels.Province> provinces; // tải một lần
    private boolean provincesLoading;
    private final List<Runnable> afterProvinces = new ArrayList<>();

    // Gợi ý địa chỉ
    private final ListPopupWindow suggestPopup;
    private final List<PlaceModels.Address> suggestions = new ArrayList<>();
    private final SuggestAdapter suggestAdapter;
    @Nullable private Call<ApiResponse<PlaceModels.Suggest>> suggestCall;
    private boolean ignoreStreetChange;
    private final Runnable suggestRunnable = this::runSuggest;

    // Vị trí hiện tại
    private final ActivityResultLauncher<String[]> permissionLauncher;
    @Nullable private CancellationSignal locationSignal;
    private final Runnable locationTimeout = () -> {
        cancelLocationRequest();
        showError(R.string.post_location_failed);
    };

    LocationStep(AppCompatActivity activity) {
        this.activity = activity;
        api = ApiClient.create(activity, DiscoveryApi.class);

        tvProvince = activity.findViewById(R.id.tv_pick_province);
        tvWard = activity.findViewById(R.id.tv_pick_ward);
        tvAreaError = activity.findViewById(R.id.tv_area_error);
        etStreet = activity.findViewById(R.id.et_street_address);
        map = activity.findViewById(R.id.map_pin_location);
        tvPinError = activity.findViewById(R.id.tv_pin_error);
        progressMyLocation = activity.findViewById(R.id.progress_my_location);
        tvAddressTitle = activity.findViewById(R.id.tv_address_title);
        tvAddressSubtitle = activity.findViewById(R.id.tv_address_subtitle);
        ImageButton btnMyLocation = activity.findViewById(R.id.btn_my_location);

        // Phải đăng ký trước khi activity STARTED (hàm này được gọi trong onCreate)
        permissionLauncher = activity.registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                    if (hasLocationPermission()) fetchCurrentLocation();
                    else showError(R.string.post_location_permission_denied);
                });

        MapSupport.setupMap(map);
        map.getController().setZoom(ZOOM_PROVINCE);
        map.getController().setCenter(new GeoPoint(DEFAULT_LAT, DEFAULT_LNG));
        setupMapTouch();

        tvProvince.setOnClickListener(v -> pickProvince());
        tvWard.setOnClickListener(v -> pickWard());
        btnMyLocation.setOnClickListener(v -> onMyLocationClicked());

        suggestAdapter = new SuggestAdapter(activity, suggestions);
        suggestPopup = new ListPopupWindow(activity);
        suggestPopup.setAnchorView(etStreet);
        suggestPopup.setAdapter(suggestAdapter);
        suggestPopup.setModal(false); // vẫn gõ tiếp được khi danh sách đang mở
        suggestPopup.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NEEDED); // không bị bàn phím che
        suggestPopup.setOnItemClickListener((parent, view, position, id) -> onSuggestionPicked(suggestions.get(position)));
        etStreet.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                if (ignoreStreetChange) return;
                etStreet.setError(null);
                updateAddressCard();
                handler.removeCallbacks(suggestRunnable);
                handler.postDelayed(suggestRunnable, SUGGEST_DELAY_MS);
            }
        });
        etStreet.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) {
                handler.removeCallbacks(suggestRunnable);
                cancelSuggest();
                suggestPopup.dismiss();
            }
        });
        updateAddressCard();
    }

    /**
     * Kéo/phóng bản đồ bằng tay = người dùng chọn vị trí (setCenter do code gọi không qua đây).
     * Dùng overlay vì MapView chuyển sự kiện chạm cho các overlay trước khi tự xử lý cử chỉ.
     */
    private void setupMapTouch() {
        map.getOverlays().add(new CopyrightOverlay(activity));
        map.getOverlays().add(new Overlay() {
            @Override
            public boolean onTouchEvent(MotionEvent event, MapView mapView) {
                if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    pinChosen = true;
                    followMapCenter = true;
                    pendingCenter = null; // người dùng đã tự đưa bản đồ đi, bỏ lần đặt tâm đang chờ
                    tvPinError.setVisibility(View.GONE);
                }
                return false; // để MapView tự xử lý cử chỉ
            }
        });
    }

    // ---------- Vòng đời (PostFlowActivity gọi) ----------

    void onResume() {
        map.onResume();
    }

    void onPause() {
        map.onPause();
        cancelLocationRequest();
    }

    void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        cancelSuggest();
        cancelLocationRequest();
        suggestPopup.dismiss();
        map.onDetach();
    }

    /** Bước 4 vừa hiện: lúc này MapView mới có kích thước để đặt tâm. */
    void onShown() {
        shown = true;
        if (!everCentered && pendingCenter == null) {
            if (pinChosen) {
                setPending(pinLat, pinLng, ZOOM_PIN);
            } else if (wardLat != null && wardLng != null) {
                setPending(wardLat, wardLng, ZOOM_WARD);
            } else {
                PlaceModels.Province p = findProvince(provinceCode);
                if (p != null && p.latitude != null && p.longitude != null) {
                    setPending(p.latitude, p.longitude, ZOOM_PROVINCE);
                } else {
                    setPending(DEFAULT_LAT, DEFAULT_LNG, ZOOM_PROVINCE);
                }
            }
        }
        applyPendingCenter();
    }

    /** Rời bước 4: chốt vị trí ghim theo tâm bản đồ hiện tại. */
    void onHidden() {
        if (!shown) return;
        currentPin();
        followMapCenter = false;
        shown = false;
        suggestPopup.dismiss();
    }

    // ---------- Đổ dữ liệu / đọc form ----------

    void fill(PostModels.MyPost p) {
        provinceCode = p.provinceCode;
        provinceName = p.provinceName;
        wardCode = p.wardCode;
        wardName = p.wardName;
        wardLat = null;
        wardLng = null;
        setStreetText(p.streetAddress == null ? "" : p.streetAddress);
        clearErrors();

        pendingCenter = null;
        everCentered = false;
        followMapCenter = false;
        if (p.latitude != null && p.longitude != null) {
            pinChosen = true;
            pinLat = p.latitude;
            pinLng = p.longitude;
            setPending(pinLat, pinLng, ZOOM_PIN);
        } else {
            pinChosen = false;
        }
        if (wardCode != null) {
            // Cần tâm phường để cảnh báo ghim xa; chưa có ghim thì bản đồ nhảy tới đó
            loadWardCenter(wardCode, !pinChosen, false);
        } else if (provinceCode != null && !pinChosen) {
            ensureProvinces(this::centerOnProvinceIfUnpinned);
        }
        updateProvinceWardViews();
        updateAddressCard();
        applyPendingCenter();
    }

    /**
     * Các trường bước 4 cho PATCH. Không kiểm tra bắt buộc (✕ / Quay lại vẫn lưu những gì đã điền).
     * Chưa chọn vị trí thì gửi null cho cả hai tọa độ: không lưu tâm mặc định.
     */
    PostModels.UpdatePostRequest build() {
        PostModels.UpdatePostRequest req = new PostModels.UpdatePostRequest();
        if (provinceCode != null) req.provinceCode = provinceCode;
        else req.clear("provinceCode");
        if (wardCode != null) req.wardCode = wardCode;
        else req.clear("wardCode");
        req.streetAddress = etStreet.getText().toString().trim(); // "" = xóa
        if (pinChosen) {
            currentPin();
            req.latitude = PostFormat.roundCoordinate(pinLat);
            req.longitude = PostFormat.roundCoordinate(pinLng);
        } else {
            req.clear("latitude");
            req.clear("longitude");
        }
        return req;
    }

    /**
     * "Tiếp tục": chỉ chặn lỗi định dạng (ghim nằm ngoài Việt Nam). Thiếu tỉnh/phường/số nhà/ghim
     * không chặn: PostFlowActivity nhắc qua {@link #missing()} rồi vẫn đi tiếp.
     */
    boolean validateForNext() {
        clearErrors();
        if (!pinChosen) return true;
        currentPin();
        if (inVietnam(pinLat, pinLng)) return true;
        tvPinError.setText(R.string.post_location_outside_vn);
        tvPinError.setVisibility(View.VISIBLE);
        showError(R.string.post_location_outside_vn);
        return false;
    }

    /**
     * Chế độ sửa bài đã gửi: vẫn bắt buộc đủ tỉnh, phường, số nhà và vị trí ghim (bài đang hiển thị không được
     * mất địa chỉ). Thiếu thì báo ngay tại chỗ.
     */
    boolean validateRequired() {
        clearErrors();
        Integer first = null;
        if (provinceCode == null) {
            first = R.string.post_location_error_province;
            showAreaError(first);
        } else if (wardCode == null) {
            first = R.string.post_location_error_ward;
            showAreaError(first);
        }
        if (etStreet.getText().toString().trim().isEmpty()) {
            etStreet.setError(activity.getString(R.string.post_location_error_street));
            if (first == null) {
                first = R.string.post_location_error_street;
                etStreet.requestFocus();
            }
        }
        if (!pinChosen) {
            tvPinError.setText(R.string.post_location_error_pin);
            tvPinError.setVisibility(View.VISIBLE);
            if (first == null) first = R.string.post_location_error_pin;
        }
        if (first != null) {
            showError(first);
            return false;
        }
        return validateForNext();
    }

    /** Các trường bắt buộc của bước 4 còn thiếu (tên ngắn để ghép vào câu nhắc). Không báo lỗi tại ô. */
    List<String> missing() {
        List<String> out = new ArrayList<>();
        if (provinceCode == null) out.add(activity.getString(R.string.post_missing_province));
        if (wardCode == null) out.add(activity.getString(R.string.post_missing_ward));
        if (etStreet.getText().toString().trim().isEmpty()) out.add(activity.getString(R.string.post_missing_street));
        if (!pinChosen) out.add(activity.getString(R.string.post_missing_pin));
        return out;
    }

    /** Khoảng cách (km) từ ghim tới tâm phường nếu xa hơn 20 km; không xa hoặc không biết tâm phường thì null. */
    @Nullable
    Double farFromWardKm() {
        if (!pinChosen || wardLat == null || wardLng == null) return null;
        currentPin();
        double km = PostFormat.distanceKm(pinLat, pinLng, wardLat, wardLng);
        return km > PostFormat.FAR_FROM_WARD_KM ? km : null;
    }

    @Nullable
    String wardName() {
        return wardName;
    }

    // ---------- Tỉnh / phường ----------

    private void pickProvince() {
        ensureProvinces(() -> {
            if (provinces == null || provinces.isEmpty()) return;
            String[] names = new String[provinces.size()];
            int checked = -1;
            for (int i = 0; i < provinces.size(); i++) {
                names[i] = provinces.get(i).name;
                if (provinces.get(i).code.equals(provinceCode)) checked = i;
            }
            new AlertDialog.Builder(activity)
                    .setTitle(R.string.post_location_province_title)
                    .setSingleChoiceItems(names, checked, (dialog, which) -> {
                        dialog.dismiss();
                        onProvincePicked(provinces.get(which));
                    })
                    .setNegativeButton(R.string.btn_cancel, null)
                    .show();
        });
    }

    private void onProvincePicked(PlaceModels.Province p) {
        tvAreaError.setVisibility(View.GONE);
        if (p.code.equals(provinceCode)) return;
        provinceCode = p.code;
        provinceName = p.name;
        // Phường và vị trí ghim cũ thuộc tỉnh khác: bỏ, đưa bản đồ về tâm tỉnh mới
        wardCode = null;
        wardName = null;
        wardLat = null;
        wardLng = null;
        pinChosen = false;
        followMapCenter = false;
        if (p.latitude != null && p.longitude != null) {
            setPending(p.latitude, p.longitude, ZOOM_PROVINCE);
            applyPendingCenter();
        }
        updateProvinceWardViews();
        updateAddressCard();
    }

    private void pickWard() {
        if (provinceCode == null) {
            showAreaError(R.string.post_location_error_ward_needs_province);
            return;
        }
        final String forProvince = provinceCode;
        View content = LayoutInflater.from(activity).inflate(R.layout.dialog_ward_picker, null, false);
        EditText edtFilter = content.findViewById(R.id.edt_ward_filter);
        TextView tvStatus = content.findViewById(R.id.tv_ward_status);
        ListView list = content.findViewById(R.id.list_wards);
        edtFilter.setHint(R.string.ward_search_hint);

        List<PlaceModels.Ward> all = new ArrayList<>();
        List<PlaceModels.Ward> shownWards = new ArrayList<>();
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_list_item_1, new ArrayList<>());
        list.setAdapter(adapter);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.post_location_ward_title, ProvinceStore.shortName(provinceName)))
                .setView(content)
                .setNegativeButton(R.string.btn_cancel, null)
                .create();

        boolean[] loaded = {false};
        Runnable refresh = () -> {
            String q = normalize(edtFilter.getText().toString());
            shownWards.clear();
            adapter.clear();
            for (PlaceModels.Ward w : all) {
                if (!q.isEmpty() && !normalize(w.name).contains(q)) continue;
                shownWards.add(w);
                adapter.add(w.name);
            }
            adapter.notifyDataSetChanged();
            if (loaded[0]) {
                tvStatus.setText(R.string.post_location_no_ward_result);
                tvStatus.setVisibility(shownWards.isEmpty() ? View.VISIBLE : View.GONE);
            }
        };
        edtFilter.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                refresh.run();
            }
        });
        list.setOnItemClickListener((parent, view, position, id) -> {
            dialog.dismiss();
            if (!forProvince.equals(provinceCode)) return; // đã đổi tỉnh trong lúc mở hộp
            onWardPicked(shownWards.get(position));
        });

        dialog.show();
        tvStatus.setText(R.string.filter_ward_loading);
        tvStatus.setVisibility(View.VISIBLE);
        api.getWards(forProvince, null, 400).enqueue(new ApiCallback<List<PlaceModels.Ward>>(activity) {
            @Override
            public void onSuccess(List<PlaceModels.Ward> wards) {
                if (wards != null) all.addAll(wards);
                loaded[0] = true;
                tvStatus.setVisibility(View.GONE);
                refresh.run();
            }

            @Override
            public void onError(String message) {
                tvStatus.setText(message);
            }
        });
    }

    private void onWardPicked(PlaceModels.Ward w) {
        tvAreaError.setVisibility(View.GONE);
        wardCode = w.code;
        wardName = w.name;
        wardLat = null;
        wardLng = null;
        updateProvinceWardViews();
        updateAddressCard();
        loadWardCenter(w.code, true, true);
    }

    /**
     * Tâm phường từ /admin-units/wards/:code/center (có thể không tra được).
     * moveMap: nhảy bản đồ tới đó; chosen: tính là người dùng đã chọn vị trí (vừa chọn phường).
     */
    private void loadWardCenter(String code, boolean moveMap, boolean chosen) {
        api.getWardCenter(code).enqueue(new ApiCallback<PlaceModels.WardCenter>(activity) {
            @Override
            public void onSuccess(PlaceModels.WardCenter c) {
                if (!code.equals(wardCode)) return; // đã chọn phường khác
                if (c == null || c.latitude == null || c.longitude == null) {
                    if (moveMap) ensureProvinces(() -> centerOnProvinceIfUnpinned());
                    return;
                }
                wardLat = c.latitude;
                wardLng = c.longitude;
                if (chosen) {
                    choosePin(c.latitude, c.longitude, ZOOM_WARD);
                } else if (moveMap && !pinChosen) {
                    setPending(c.latitude, c.longitude, ZOOM_WARD);
                    applyPendingCenter();
                }
            }

            @Override
            public void onError(String message) {
                // Không có tâm phường: người dùng tự kéo bản đồ; không chặn
                if (moveMap && code.equals(wardCode)) ensureProvinces(() -> centerOnProvinceIfUnpinned());
            }
        });
    }

    private void centerOnProvinceIfUnpinned() {
        if (pinChosen || (wardLat != null && wardLng != null)) return;
        PlaceModels.Province p = findProvince(provinceCode);
        if (p == null || p.latitude == null || p.longitude == null) return;
        setPending(p.latitude, p.longitude, ZOOM_PROVINCE);
        applyPendingCenter();
    }

    private void ensureProvinces(Runnable then) {
        if (provinces != null) {
            then.run();
            return;
        }
        afterProvinces.add(then);
        if (provincesLoading) return;
        provincesLoading = true;
        api.getProvinces().enqueue(new ApiCallback<List<PlaceModels.Province>>(activity) {
            @Override
            public void onSuccess(List<PlaceModels.Province> data) {
                provincesLoading = false;
                provinces = data != null ? data : new ArrayList<>();
                List<Runnable> callbacks = new ArrayList<>(afterProvinces);
                afterProvinces.clear();
                for (Runnable r : callbacks) r.run();
            }

            @Override
            public void onError(String message) {
                provincesLoading = false;
                afterProvinces.clear();
                AppNotificationHelper.showError(activity, message);
            }
        });
    }

    @Nullable
    private PlaceModels.Province findProvince(@Nullable String code) {
        if (code == null || provinces == null) return null;
        for (PlaceModels.Province p : provinces) {
            if (code.equals(p.code)) return p;
        }
        return null;
    }

    // ---------- Gợi ý địa chỉ ----------

    private void runSuggest() {
        String q = etStreet.getText().toString().trim();
        cancelSuggest();
        if (q.length() < MIN_SUGGEST_CHARS || !etStreet.hasFocus()) {
            suggestPopup.dismiss();
            return;
        }
        Call<ApiResponse<PlaceModels.Suggest>> call = api.suggestPlaces(q, provinceCode);
        suggestCall = call;
        call.enqueue(new ApiCallback<PlaceModels.Suggest>(activity) {
            @Override
            public void onSuccess(PlaceModels.Suggest data) {
                // Kết quả của request cũ (đã bị thay) thì bỏ, không đè kết quả mới
                if (call != suggestCall || call.isCanceled()) return;
                suggestCall = null;
                suggestions.clear();
                if (data != null && data.addresses != null) suggestions.addAll(data.addresses);
                suggestAdapter.notifyDataSetChanged();
                if (suggestions.isEmpty() || !etStreet.hasFocus()) suggestPopup.dismiss();
                else suggestPopup.show();
            }

            @Override
            public void onError(String message) {
                if (call == suggestCall) suggestCall = null;
                // Gợi ý chỉ là tiện ích: lỗi thì im lặng, người dùng vẫn gõ tay được
            }
        });
    }

    private void cancelSuggest() {
        if (suggestCall != null) {
            suggestCall.cancel();
            suggestCall = null;
        }
    }

    private void onSuggestionPicked(PlaceModels.Address a) {
        suggestPopup.dismiss();
        handler.removeCallbacks(suggestRunnable);
        cancelSuggest();
        String street = streetTextFor(a);
        if (street != null) {
            setStreetText(street);
            etStreet.setSelection(etStreet.length());
            updateAddressCard(); // setStreetText không kích hoạt TextWatcher
        }
        etStreet.setError(null);
        choosePin(a.latitude, a.longitude, zoomFor(a.kind));
    }

    /**
     * Chữ điền vào ô số nhà + tên đường khi chọn gợi ý; null = giữ chữ đang gõ.
     * Gợi ý là cả phường/quận/tỉnh thì không điền: addressText đã có phường và tỉnh, điền vào sẽ bị lặp.
     */
    @Nullable
    private String streetTextFor(PlaceModels.Address a) {
        String title = a.title == null ? "" : a.title.trim();
        if (title.isEmpty()) return null;
        String kind = a.kind == null ? "" : a.kind;
        switch (kind) {
            case "district":
            case "city":
            case "county":
            case "state":
            case "country":
                return null;
            case "street":
                // Gõ "14 Hai", chọn "Hai Bà Trưng" -> "14 Hai Bà Trưng" (không làm mất số nhà đã gõ)
                String first = etStreet.getText().toString().trim().split("\\s+")[0].replaceAll(",$", "");
                if (first.matches("\\d+\\p{L}?(/\\d+\\p{L}?)*") && !title.matches(".*\\d.*")) {
                    return first + " " + title;
                }
                return title;
            default:
                return title;
        }
    }

    private static double zoomFor(@Nullable String kind) {
        if ("house".equals(kind)) return 18;
        if ("street".equals(kind)) return ZOOM_PIN;
        return 16;
    }

    private void setStreetText(String text) {
        ignoreStreetChange = true;
        etStreet.setText(text);
        ignoreStreetChange = false;
    }

    /** Hai dòng: tiêu đề + mô tả (phường, thành phố · vị trí gần đúng...) */
    private static final class SuggestAdapter extends ArrayAdapter<PlaceModels.Address> {
        SuggestAdapter(Context context, List<PlaceModels.Address> items) {
            super(context, android.R.layout.simple_list_item_2, android.R.id.text1, items);
        }

        @NonNull
        @Override
        public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
            View row = super.getView(position, convertView, parent);
            PlaceModels.Address a = getItem(position);
            TextView title = row.findViewById(android.R.id.text1);
            TextView subtitle = row.findViewById(android.R.id.text2);
            title.setText(a != null ? a.title : "");
            subtitle.setText(a != null && a.subtitle != null ? a.subtitle : "");
            return row;
        }
    }

    // ---------- Vị trí hiện tại ----------

    private void onMyLocationClicked() {
        if (locationSignal != null) return; // đang lấy vị trí
        if (hasLocationPermission()) {
            fetchCurrentLocation();
        } else {
            permissionLauncher.launch(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION});
        }
    }

    private boolean hasLocationPermission() {
        return ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Vị trí gần đây (≤ 2 phút) thì dùng ngay; không có thì xin một vị trí mới, chờ tối đa 10 giây. */
    @SuppressLint("MissingPermission") // đã kiểm tra hasLocationPermission() trước khi gọi
    private void fetchCurrentLocation() {
        if (!hasLocationPermission()) return;
        LocationManager lm = (LocationManager) activity.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null || !LocationManagerCompat.isLocationEnabled(lm)) {
            showError(R.string.post_location_disabled);
            return;
        }
        try {
            Location best = null;
            for (String provider : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(provider);
                if (l != null && (best == null || l.getElapsedRealtimeNanos() > best.getElapsedRealtimeNanos())) best = l;
            }
            if (best != null && ageMs(best) <= LAST_KNOWN_MAX_AGE_MS) {
                useLocation(best);
                return;
            }
            String provider = pickProvider(lm);
            if (provider == null) {
                showError(R.string.post_location_disabled);
                return;
            }
            CancellationSignal signal = new CancellationSignal();
            locationSignal = signal;
            progressMyLocation.setVisibility(View.VISIBLE);
            handler.postDelayed(locationTimeout, LOCATION_TIMEOUT_MS);
            // API 30+: getCurrentLocation; thấp hơn: requestSingleUpdate (LocationManagerCompat tự chọn)
            LocationManagerCompat.getCurrentLocation(lm, provider, signal,
                    ContextCompat.getMainExecutor(activity), location -> {
                        if (signal != locationSignal || signal.isCanceled()) return; // đã hết giờ / đã hủy
                        finishLocationRequest();
                        if (location == null) showError(R.string.post_location_failed);
                        else useLocation(location);
                    });
        } catch (SecurityException | IllegalArgumentException e) {
            cancelLocationRequest();
            showError(R.string.post_location_failed);
        }
    }

    @Nullable
    private static String pickProvider(LocationManager lm) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && lm.isProviderEnabled(LocationManager.FUSED_PROVIDER)) {
            return LocationManager.FUSED_PROVIDER;
        }
        if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) return LocationManager.GPS_PROVIDER;
        if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) return LocationManager.NETWORK_PROVIDER;
        return null;
    }

    private static long ageMs(Location l) {
        return (SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1_000_000;
    }

    private void useLocation(Location l) {
        if (!inVietnam(l.getLatitude(), l.getLongitude())) {
            showError(R.string.post_location_outside_vn);
            return;
        }
        choosePin(l.getLatitude(), l.getLongitude(), ZOOM_PIN);
    }

    private void finishLocationRequest() {
        handler.removeCallbacks(locationTimeout);
        locationSignal = null;
        progressMyLocation.setVisibility(View.GONE);
    }

    private void cancelLocationRequest() {
        CancellationSignal signal = locationSignal;
        finishLocationRequest();
        if (signal != null) signal.cancel();
    }

    // ---------- Bản đồ ----------

    /** Người dùng vừa chọn vị trí (phường, gợi ý, vị trí hiện tại): ghim tại đó và đưa bản đồ tới. */
    private void choosePin(double lat, double lng, double zoom) {
        pinChosen = true;
        pinLat = lat;
        pinLng = lng;
        followMapCenter = false;
        tvPinError.setVisibility(View.GONE);
        setPending(lat, lng, zoom);
        applyPendingCenter();
    }

    private void setPending(double lat, double lng, double zoom) {
        pendingCenter = new GeoPoint(lat, lng);
        pendingZoom = zoom;
    }

    /** Đặt tâm khi bước 4 đang hiện và MapView đã đo xong; chưa thì giữ lại cho onShown(). */
    private void applyPendingCenter() {
        if (!shown || pendingCenter == null) return;
        map.post(() -> {
            if (!shown || pendingCenter == null || map.getWidth() == 0 || map.getHeight() == 0) return;
            map.getController().setZoom(pendingZoom);
            map.getController().setCenter(pendingCenter);
            pendingCenter = null;
            everCentered = true;
        });
    }

    /** Đã kéo bản đồ thì vị trí ghim là tâm bản đồ hiện tại. */
    private void currentPin() {
        if (followMapCenter && map.getWidth() > 0) {
            IGeoPoint c = map.getMapCenter();
            pinLat = c.getLatitude();
            pinLng = c.getLongitude();
        }
    }

    private static boolean inVietnam(double lat, double lng) {
        return lat >= MIN_LAT && lat <= MAX_LAT && lng >= MIN_LNG && lng <= MAX_LNG;
    }

    // ---------- Hiển thị ----------

    private void updateProvinceWardViews() {
        tvProvince.setText(provinceName == null ? "" : ProvinceStore.shortName(provinceName));
        tvWard.setText(wardName == null ? "" : wardName);
    }

    private void updateAddressCard() {
        String street = etStreet.getText().toString().trim();
        List<String> parts = new ArrayList<>();
        if (wardName != null) parts.add(wardName);
        if (provinceName != null) parts.add(ProvinceStore.shortName(provinceName));
        tvAddressTitle.setText(street.isEmpty() ? activity.getString(R.string.post_location_no_address) : street);
        tvAddressSubtitle.setText(parts.isEmpty()
                ? activity.getString(R.string.post_location_no_address_sub) : TextUtils.join(", ", parts));
    }

    private void clearErrors() {
        tvAreaError.setVisibility(View.GONE);
        tvPinError.setVisibility(View.GONE);
        etStreet.setError(null);
    }

    private void showAreaError(int messageRes) {
        tvAreaError.setText(messageRes);
        tvAreaError.setVisibility(View.VISIBLE);
    }

    private void showError(int messageRes) {
        AppNotificationHelper.showError(activity, activity.getString(messageRes));
    }

    /** "Phường Diên Hồng" -> "phuong dien hong" để lọc không dấu */
    private static String normalize(String s) {
        String noMarks = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return noMarks.replace('đ', 'd').replace('Đ', 'D').toLowerCase(Locale.ROOT).trim();
    }
}
