package com.example.roomie.data.posts;

import com.example.roomie.data.remote.ApiResponse;

import java.util.List;

import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.Multipart;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import retrofit2.http.PUT;
import retrofit2.http.Part;
import retrofit2.http.Path;
import retrofit2.http.Query;

/** API mảng Đăng bài (người B): Roomie_backend/src/modules/posts */
public interface PostsApi {

    String STATUS_DRAFT = "draft";

    @GET("amenities")
    Call<ApiResponse<List<PostModels.Amenity>>> getAmenities();

    /** Tạo bản nháp rỗng. Quá 10 nháp thì 409 TOO_MANY_DRAFTS. */
    @POST("me/room-posts")
    Call<ApiResponse<PostModels.MyPost>> createDraft();

    /** moderationStatus = null để lấy tất cả; meta.total là tổng số bài. */
    @GET("me/room-posts")
    Call<ApiResponse<List<PostModels.MyPostItem>>> listMyPosts(@Query("moderationStatus") String moderationStatus,
                                                               @Query("page") Integer page,
                                                               @Query("limit") Integer limit);

    /** Bài của tôi: mọi bài không phải bản nháp (group=active). */
    @GET("me/room-posts?group=active")
    Call<ApiResponse<List<PostModels.MyPostItem>>> listActivePosts(@Query("page") int page, @Query("limit") int limit);

    @GET("me/room-posts/stats")
    Call<ApiResponse<PostModels.MyStats>> getMyStats();

    /** Chỉ với bài đã duyệt; bài hết hạn muốn về searching thì 409 POST_EXPIRED. */
    @PATCH("me/room-posts/{postId}/listing-status")
    Call<ApiResponse<PostModels.MyPost>> setListingStatus(@Path("postId") String postId,
                                                          @Body PostModels.ListingStatusRequest body);

    /** Gia hạn thêm 30 ngày; chỉ khi đã hết hạn hoặc còn từ 7 ngày trở xuống (canRenew). */
    @POST("me/room-posts/{postId}/renew")
    Call<ApiResponse<PostModels.MyPost>> renewPost(@Path("postId") String postId);

    @GET("me/room-posts/{postId}")
    Call<ApiResponse<PostModels.MyPost>> getMyPost(@Path("postId") String postId);

    /** B4: lịch sử giá của bài mình (mốc cũ -> mới, cộng mốc đang áp dụng lúc đầu khoảng). */
    @GET("me/room-posts/{postId}/price-history")
    Call<PostModels.PriceHistory> getMyPriceHistory(@Path("postId") String postId, @Query("months") int months);

    /**
     * Body tạo bằng {@link PostModels.UpdatePostRequest#toBody()} để gửi được null thật
     * (Gson mặc định của ApiClient bỏ mọi giá trị null).
     */
    @PATCH("me/room-posts/{postId}")
    Call<ApiResponse<PostModels.MyPost>> updatePost(@Path("postId") String postId, @Body RequestBody body);

    /** Trả 204 không có body nên không dùng được ApiCallback. */
    @DELETE("me/room-posts/{postId}")
    Call<Void> deletePost(@Path("postId") String postId);

    /**
     * Gửi duyệt. Thiếu thông tin thì 422 POST_INCOMPLETE với error.details = [{ field, message, step }]:
     * ApiCallback chỉ đọc mục đầu nên phía app dùng SubmitCallback để đọc đủ danh sách.
     */
    @POST("me/room-posts/{postId}/submit")
    Call<ApiResponse<PostModels.MyPost>> submitPost(@Path("postId") String postId);

    // ---------- Bước 5: ảnh ----------

    /** Thêm ảnh (field "images"). App gửi từng ảnh một để một ảnh lỗi không làm mất ảnh khác. */
    @Multipart
    @POST("me/room-posts/{postId}/images")
    Call<ApiResponse<PostModels.ImagesResult>> uploadImages(@Path("postId") String postId,
                                                            @Part List<MultipartBody.Part> images);

    @DELETE("me/room-posts/{postId}/images/{imageId}")
    Call<ApiResponse<PostModels.ImagesResult>> deleteImage(@Path("postId") String postId,
                                                           @Path("imageId") String imageId);

    /** imageIds phải đúng bằng tập ảnh của bài; app luôn gửi coverImageId = imageIds[0]. */
    @PUT("me/room-posts/{postId}/images/order")
    Call<ApiResponse<PostModels.ImagesResult>> reorderImages(@Path("postId") String postId,
                                                             @Body PostModels.ReorderImagesRequest body);

    // ---------- B6: video (tối đa 3 / bài, ≤ 120 giây, ≤ 200MB, MP4) ----------

    /**
     * Multipart: video (video/mp4, tên .mp4), thumbnail (image/jpeg), durationSec (chỉ để server đối chiếu: server tự
     * đọc thời lượng từ file). 409 TOO_MANY_VIDEOS khi đã đủ 3; 422 INVALID_FILE khi file không hợp lệ / quá 120 giây.
     */
    @Multipart
    @POST("me/room-posts/{postId}/videos")
    Call<ApiResponse<PostModels.VideosResult>> uploadVideo(@Path("postId") String postId,
                                                           @Part MultipartBody.Part video,
                                                           @Part MultipartBody.Part thumbnail,
                                                           @Part("durationSec") RequestBody durationSec);

    @DELETE("me/room-posts/{postId}/videos/{videoId}")
    Call<ApiResponse<PostModels.VideosResult>> deleteVideo(@Path("postId") String postId,
                                                           @Path("videoId") String videoId);

    /** videoIds phải đúng bằng tập video của bài. Đổi thứ tự không bắt duyệt lại. (App chưa dùng.) */
    @PUT("me/room-posts/{postId}/videos/order")
    Call<ApiResponse<PostModels.VideosResult>> reorderVideos(@Path("postId") String postId,
                                                             @Body PostModels.ReorderVideosRequest body);

    // ---------- B5: đánh giá ----------

    /** Có token thì mỗi mục có isMine đúng; chủ bài xem được cả khi bài chưa duyệt. */
    @GET("room-posts/{postId}/reviews")
    Call<PostModels.ReviewList> listReviews(@Path("postId") String postId, @Query("page") int page,
                                            @Query("limit") int limit);

    /** Đánh giá của mình (kể cả khi bị ẩn, xem isHidden); chưa có thì 404. */
    @GET("room-posts/{postId}/reviews/me")
    Call<ApiResponse<PostModels.Review>> getMyReview(@Path("postId") String postId);

    /** Tạo (201) hoặc sửa (200). 403: bài của mình; 409 REVIEW_HIDDEN: đánh giá đã bị ẩn. */
    @PUT("room-posts/{postId}/reviews/me")
    Call<ApiResponse<PostModels.Review>> putMyReview(@Path("postId") String postId,
                                                     @Body PostModels.ReviewRequest body);

    /** Trả 204 không có body. 409 REVIEW_HIDDEN: đánh giá đã bị ẩn. */
    @DELETE("room-posts/{postId}/reviews/me")
    Call<Void> deleteMyReview(@Path("postId") String postId);

    // ---------- Báo cáo bài đăng ----------

    /**
     * Tối đa 3 ảnh (field "images", có thể rỗng); description = null thì không gửi, bắt buộc khi lý do là "other".
     * Đã có báo cáo đang mở cho bài này thì 409 ALREADY_REPORTED; bài của chính mình thì 422.
     * B5: reviewId khác null = báo cáo một đánh giá trong bài postId (đánh giá của chính mình thì 400).
     */
    @Multipart
    @POST("reports")
    Call<ApiResponse<PostModels.Report>> createReport(@Part("postId") RequestBody postId,
                                                      @Part("reviewId") RequestBody reviewId,
                                                      @Part("reasonCode") RequestBody reasonCode,
                                                      @Part("description") RequestBody description,
                                                      @Part List<MultipartBody.Part> images);
}
