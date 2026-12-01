package com.example.roomie.data.posts;

import com.example.roomie.data.remote.ApiResponse;

import java.util.List;

import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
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

    @GET("me/room-posts/{postId}")
    Call<ApiResponse<PostModels.MyPost>> getMyPost(@Path("postId") String postId);

    /**
     * Body tạo bằng {@link PostModels.UpdatePostRequest#toBody()} để gửi được null thật
     * (Gson mặc định của ApiClient bỏ mọi giá trị null).
     */
    @PATCH("me/room-posts/{postId}")
    Call<ApiResponse<PostModels.MyPost>> updatePost(@Path("postId") String postId, @Body RequestBody body);

    /** Trả 204 không có body nên không dùng được ApiCallback. */
    @DELETE("me/room-posts/{postId}")
    Call<Void> deletePost(@Path("postId") String postId);
}
