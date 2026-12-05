package com.example.roomie.data.posts;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import okhttp3.MediaType;
import okhttp3.RequestBody;

/** Model JSON của API đăng bài (khớp posts.service.js) */
public final class PostModels {

    private PostModels() {}

    /**
     * B4: GET .../price-history trả { data: [...], meta: { changePercent, direction } }.
     * Không dùng ApiResponse vì meta ở đây khác meta phân trang.
     */
    public static class PriceHistory {
        public List<PricePoint> data;
        public PriceMeta meta;
    }

    public static class PricePoint {
        public long monthlyRent;
        public String effectiveFrom; // ISO UTC; hiển thị theo giờ Việt Nam (PostFormat.vnDay)
    }

    public static class PriceMeta {
        public Double changePercent; // null khi chưa có mốc hoặc giá đầu = 0
        public String direction;     // up | down | same
    }

    // ---------- B5: đánh giá ----------

    /**
     * GET /room-posts/:postId/reviews trả { data: [...], meta: { page, limit, total, averageRating, ratingCount,
     * distribution } }. Không dùng ApiResponse vì meta có thêm phần tóm tắt sao.
     */
    public static class ReviewList {
        public List<Review> data;
        public ReviewMeta meta;
    }

    public static class ReviewMeta {
        public int page;
        public int limit;
        public int total;
        public Double averageRating;               // null khi chưa có đánh giá
        public int ratingCount;
        public Map<String, Integer> distribution;  // khóa "1".."5"
    }

    public static class Review {
        public String reviewId;
        public int rating;                          // 1..5
        public String comment;                      // có thể null
        public Reviewer reviewer;
        public String createdAt;                    // ISO UTC; hiển thị theo giờ Việt Nam
        public String updatedAt;
        public boolean isMine;
        /** Chỉ có ở GET /reviews/me và kết quả PUT: đánh giá đã bị admin ẩn. */
        public boolean isHidden;
    }

    public static class Reviewer {
        public String displayName;
        public String avatarUrl;
    }

    /** Body PUT /room-posts/:postId/reviews/me. comment = null thì Gson không gửi (server hiểu là không có nhận xét). */
    public static class ReviewRequest {
        public final int rating;
        public final String comment;

        public ReviewRequest(int rating, String comment) {
            this.rating = rating;
            this.comment = comment;
        }
    }

    public static class Amenity {
        public int amenityId;
        public String code;
        public String name;
        public String iconKey;
    }

    /** B6: video của bài (theo thứ tự tải lên). URL tương đối /uploads/..., mở bằng ImageLoader.resolveUrl. */
    public static class PostVideo {
        public String videoId;
        public String videoUrl;
        public String thumbnailUrl;
        public int durationSec;
        public int displayOrder;
    }

    /** B6: kết quả các API video: danh sách mới nhất + trạng thái duyệt (thêm/xóa video bài đã duyệt => pending) */
    public static class VideosResult {
        public List<PostVideo> videos;
        public String moderationStatus;
        public Boolean requiresReapproval;
    }

    /** B6: body PUT /me/room-posts/:postId/videos/order */
    public static class ReorderVideosRequest {
        public final List<String> videoIds;

        public ReorderVideosRequest(List<String> videoIds) {
            this.videoIds = videoIds;
        }
    }

    public static class PostImage {
        public String imageId;
        public String imageUrl;
        public int displayOrder;
        public boolean isCover;
        public String caption;
    }

    /** GET /me/room-posts/:postId: đủ trường bước 1–5 và trạng thái */
    public static class MyPost {
        public String postId;
        public String postKind;           // roommate | landlord
        // bước 1
        public String title;
        public String description;
        public String roomType;
        public Integer seekingRoommates;
        public String availableFrom;      // "yyyy-MM-dd"
        // bước 2
        public Long monthlyRent;
        public Long depositAmount;
        public Double areaM2;
        public String utilityCostNote;
        public Integer currentOccupants;
        public List<String> amenityCodes;
        // bước 3
        public String preferredGender;     // any | female | male
        public List<String> preferredOccupations; // B3; null = backend cũ chưa trả (đọc qua Occupations.fromApi)
        public String preferredOccupation; // cũ: any | student | worker
        public Boolean smokingAllowed;
        public Boolean petsAllowed;
        public String roommateExpectations;
        public String contactPhone;
        public Boolean allowZalo;
        public Boolean allowCall;
        // bước 4
        public String provinceCode;
        public String provinceName;
        public String wardCode;
        public String wardName;
        public String streetAddress;
        public String addressText;
        public Double latitude;
        public Double longitude;
        public Integer landmarkId;          // chỉ đọc
        // bước 5
        public List<PostImage> images;
        public List<PostVideo> videos;      // B6; null = backend cũ chưa trả
        // trạng thái
        public Integer draftStep;
        public String moderationStatus;
        public String listingStatus;
        public String rejectionReason;
        public String createdAt;
        public String updatedAt;
        public String firstPublishedAt;
        public String expiresAt;
        public boolean isExpired;           // tính theo expiresAt, không chờ listingStatus đổi sang expired
        public boolean canRenew;
        public int interestedCount;
        public int savedCount;
        // B5: điểm đánh giá (không tính đánh giá đã xóa / bị ẩn)
        public Double averageRating;        // null khi chưa có đánh giá
        public int ratingCount;
        /** Chỉ có ở kết quả PATCH: lần sửa này làm bài đã duyệt phải duyệt lại. */
        public Boolean requiresReapproval;
    }

    /** Kết quả các API ảnh: danh sách ảnh mới nhất + trạng thái duyệt (thêm/xóa ảnh bài đã duyệt => pending) */
    public static class ImagesResult {
        public List<PostImage> images;
        public String moderationStatus;
        public Boolean requiresReapproval;
    }

    /** GET /me/room-posts/stats (không tính bản nháp) */
    public static class MyStats {
        public int totalPosts;
        public int interestedTotal;
        public int activeCount;             // đã duyệt, đang tìm, chưa hết hạn
    }

    /** PATCH /me/room-posts/:postId/listing-status */
    public static class ListingStatusRequest {
        public String listingStatus;        // searching | filled | hidden

        public ListingStatusRequest(String listingStatus) {
            this.listingStatus = listingStatus;
        }
    }

    /** PUT /me/room-posts/:postId/images/order */
    public static class ReorderImagesRequest {
        public List<String> imageIds;
        public String coverImageId;

        public ReorderImagesRequest(List<String> imageIds, String coverImageId) {
            this.imageIds = imageIds;
            this.coverImageId = coverImageId;
        }
    }

    /** Một dòng của GET /me/room-posts */
    public static class MyPostItem {
        public String postId;
        public String postKind;            // landlord => nhãn "Chủ nhà cho thuê", luồng đăng bài 5 bước
        public String title;
        public Long monthlyRent;
        public String addressText;
        public String coverImageUrl;
        public Integer draftStep;
        public String moderationStatus;
        public String listingStatus;
        public String updatedAt;           // ISO 8601 UTC
        public String firstPublishedAt;
        public String expiresAt;
        public boolean isExpired;
        public boolean canRenew;
        public String rejectionReason;
        public int interestedCount;
        public int savedCount;
    }

    /** Kết quả POST /reports */
    public static class Report {
        public String reportId;
        public String postId;
        public String reasonCode;          // false_information | scam | inappropriate_content | duplicate | other
        public String status;              // submitted | under_review | resolved | rejected
        public String createdAt;           // ISO 8601 UTC
    }

    /**
     * Body của PATCH /me/room-posts/:postId. Trường để null thì không gửi (giữ giá trị cũ);
     * muốn xóa giá trị đã lưu thì gọi {@link #clear(String)}; chuỗi "" cũng là xóa (với ô chữ).
     */
    public static class UpdatePostRequest {
        private static final Gson GSON = new Gson();
        private static final Gson GSON_WITH_NULLS = new GsonBuilder().serializeNulls().create();
        private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

        public String postKind;             // chỉ đổi được khi bài còn là nháp
        // bước 1
        public String title;
        public String description;
        public String roomType;
        public Integer seekingRoommates;
        public String availableFrom;
        // bước 2
        public Long monthlyRent;
        public Long depositAmount;
        public Double areaM2;
        public String utilityCostNote;
        public Integer currentOccupants;
        public List<String> amenityCodes;
        // bước 3
        public String preferredGender;
        public List<String> preferredOccupations; // rỗng = "Không yêu cầu"; backend tự ghi cột cũ
        public Boolean smokingAllowed;
        public Boolean petsAllowed;
        public String roommateExpectations;
        public String contactPhone;
        public Boolean allowZalo;
        public Boolean allowCall;
        // bước 4 (backend tự ghép addressText)
        public String provinceCode;
        public String wardCode;
        public String streetAddress;
        public Double latitude;             // gửi cùng longitude
        public Double longitude;

        public Integer draftStep;

        private final transient Set<String> cleared = new LinkedHashSet<>();

        /** Gửi null thật cho trường này (vd. "depositAmount") để xóa giá trị đang lưu. */
        public UpdatePostRequest clear(String field) {
            cleared.add(field);
            return this;
        }

        public RequestBody toBody() {
            return bodyOf(toJson());
        }

        /** JSON sẽ gửi đi: bỏ trường null, trường clear() thành JsonNull. Dùng để so với lần lưu trước. */
        public JsonObject toJson() {
            JsonObject json = GSON.toJsonTree(this).getAsJsonObject();
            for (String field : cleared) {
                if (!json.has(field)) json.add(field, JsonNull.INSTANCE);
            }
            return json;
        }

        /** Body PATCH từ JsonObject (giữ JsonNull). */
        public static RequestBody bodyOf(JsonObject json) {
            return RequestBody.create(GSON_WITH_NULLS.toJson(json), JSON);
        }
    }
}
