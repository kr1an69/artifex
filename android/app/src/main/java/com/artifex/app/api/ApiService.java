package com.artifex.app.api;

import com.artifex.app.data.model.ProductRatingSummary;
import com.artifex.app.data.model.ReviewRequest;
import com.artifex.app.data.model.ReviewResponse;
import okhttp3.MultipartBody;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.Multipart;
import retrofit2.http.POST;
import retrofit2.http.Part;
import retrofit2.http.Path;
import java.util.List;
import java.util.Map;

public interface ApiService {

    @GET("api/health")
    Call<ResponseBody> checkHealth();

    // ==================== AUTH & USER APIS (Khoa) ====================
    @retrofit2.http.POST("api/auth/register/send-otp")
    retrofit2.Call<java.util.Map<String, Object>> sendRegisterOtp(@retrofit2.http.Body java.util.Map<String, Object> body);

    @retrofit2.http.POST("api/auth/register")
    retrofit2.Call<java.util.Map<String, Object>> register(@retrofit2.http.Body java.util.Map<String, Object> body);

    @retrofit2.http.POST("api/auth/login")
    retrofit2.Call<java.util.Map<String, Object>> login(@retrofit2.http.Body java.util.Map<String, Object> body);

    @retrofit2.http.POST("api/auth/firebase")
    retrofit2.Call<java.util.Map<String, Object>> firebaseLogin(@retrofit2.http.Body java.util.Map<String, Object> body);

    @retrofit2.http.POST("api/auth/logout")
    retrofit2.Call<java.util.Map<String, Object>> logout();

    @retrofit2.http.POST("api/auth/logout")
    retrofit2.Call<java.util.Map<String, Object>> logout(@retrofit2.http.Header("Authorization") String authHeader);

    @retrofit2.http.POST("api/auth/forgot-password/send-otp")
    retrofit2.Call<java.util.Map<String, Object>> requestForgotPasswordOtp(@retrofit2.http.Body java.util.Map<String, Object> body);

    @retrofit2.http.POST("api/auth/forgot-password/verify-otp")
    retrofit2.Call<java.util.Map<String, Object>> verifyForgotPasswordOtp(@retrofit2.http.Body java.util.Map<String, Object> body);

    @retrofit2.http.POST("api/auth/forgot-password")
    retrofit2.Call<java.util.Map<String, Object>> forgotPassword(@retrofit2.http.Body java.util.Map<String, Object> body);

    @retrofit2.http.GET("api/users/{id}")
    retrofit2.Call<java.util.Map<String, Object>> getUserProfile(@retrofit2.http.Path("id") Long id);

    @retrofit2.http.PUT("api/users/{id}")
    retrofit2.Call<java.util.Map<String, Object>> updateProfile(@retrofit2.http.Path("id") Long id, @retrofit2.http.Body java.util.Map<String, Object> body);

    @retrofit2.http.PUT("api/users/{id}/avatar")
    retrofit2.Call<java.util.Map<String, Object>> updateAvatar(@retrofit2.http.Path("id") Long id, @retrofit2.http.Body java.util.Map<String, Object> body);

    @retrofit2.http.Multipart
    @retrofit2.http.POST("api/users/{id}/avatar/upload")
    retrofit2.Call<java.util.Map<String, Object>> uploadAvatarFile(
            @retrofit2.http.Path("id") Long id,
            @retrofit2.http.Part okhttp3.MultipartBody.Part file
    );

    @retrofit2.http.PUT("api/users/{id}/password")
    retrofit2.Call<java.util.Map<String, Object>> changePassword(@retrofit2.http.Path("id") Long id, @retrofit2.http.Body java.util.Map<String, Object> body);

    @retrofit2.http.GET("api/users/{id}/addresses")
    retrofit2.Call<java.util.Map<String, Object>> getUserAddresses(@retrofit2.http.Path("id") Long id);

    @retrofit2.http.POST("api/users/{id}/addresses")
    retrofit2.Call<java.util.Map<String, Object>> addUserAddress(@retrofit2.http.Path("id") Long id, @retrofit2.http.Body java.util.Map<String, Object> body);

    @retrofit2.http.PUT("api/users/{id}/addresses/{addressId}")
    retrofit2.Call<java.util.Map<String, Object>> updateUserAddress(
            @retrofit2.http.Path("id") Long id,
            @retrofit2.http.Path("addressId") Long addressId,
            @retrofit2.http.Body java.util.Map<String, Object> body
    );

    @retrofit2.http.DELETE("api/users/{id}/addresses/{addressId}")
    retrofit2.Call<java.util.Map<String, Object>> deleteUserAddress(
            @retrofit2.http.Path("id") Long id,
            @retrofit2.http.Path("addressId") Long addressId
    );

    @retrofit2.http.GET("api/products")
    retrofit2.Call<java.util.Map<String, Object>> getAuthRecommendedProducts(@retrofit2.http.Query("size") int size);

    // ==================== STORE & ORDER HISTORY APIS (Bạn 5) ====================
    @retrofit2.http.GET("api/stores")
    retrofit2.Call<java.util.List<com.artifex.app.ui.store.StoreModel>> getStores();

    @retrofit2.http.GET("api/orders/user/{userId}")
    retrofit2.Call<java.util.List<com.artifex.app.ui.store.OrderModel>> getOrderHistoryByUser(@retrofit2.http.Path("userId") Long userId);

    @retrofit2.http.PUT("api/orders/{orderId}/cancel")
    retrofit2.Call<java.util.Map<String, Object>> cancelOrder(@retrofit2.http.Path("orderId") Long orderId);

    // ==================== CATALOG & PRODUCT APIS (Đạt) ====================
    @retrofit2.http.GET("api/categories")
    retrofit2.Call<com.artifex.app.ui.catalog.model.CatalogApiResponse<java.util.List<com.artifex.app.ui.catalog.model.CategoryResponse>>> getCategories();

    @retrofit2.http.GET("api/products")
    retrofit2.Call<java.util.Map<String, Object>> getProducts(@retrofit2.http.Query("size") int size);

    @retrofit2.http.GET("api/products")
    retrofit2.Call<com.artifex.app.ui.catalog.model.CatalogApiResponse<com.artifex.app.ui.catalog.model.PageResponse<com.artifex.app.ui.catalog.model.ProductResponse>>> getProducts(
            @retrofit2.http.Query("page") Integer page,
            @retrofit2.http.Query("size") Integer size,
            @retrofit2.http.Query("sortBy") String sortBy,
            @retrofit2.http.Query("direction") String direction,
            @retrofit2.http.Query("categoryId") Long categoryId,
            @retrofit2.http.Query("keyword") String keyword
    );

    @retrofit2.http.GET("api/products/{id}")
    retrofit2.Call<java.util.Map<String, Object>> getProductById(@retrofit2.http.Path("id") Long id);

    @retrofit2.http.POST("api/products")
    retrofit2.Call<com.artifex.app.ui.catalog.model.CatalogApiResponse<com.artifex.app.ui.catalog.model.ProductResponse>> createProduct(@retrofit2.http.Body java.util.Map<String, Object> body);

    @retrofit2.http.Multipart
    @retrofit2.http.POST("api/products/{id}/image")
    retrofit2.Call<com.artifex.app.ui.catalog.model.CatalogApiResponse<String>> uploadProductImage(
            @retrofit2.http.Path("id") Long id,
            @retrofit2.http.Part okhttp3.MultipartBody.Part file
    );

    // ==================== REVIEW & RATING APIS (Đức) ====================
    @GET("api/reviews/product/{productId}")
    Call<List<ReviewResponse>> getReviewsByProduct(@Path("productId") Long productId);

    @GET("api/reviews/product/{productId}/summary")
    Call<ProductRatingSummary> getProductRatingSummary(@Path("productId") Long productId);

    @POST("api/reviews")
    Call<ReviewResponse> createReview(@Body ReviewRequest request);

    @Multipart
    @POST("api/reviews/upload-image")
    Call<Map<String, String>> uploadReviewImage(@Part MultipartBody.Part file);

    // ==================== CART & CHECKOUT APIS (Hieu) ====================
    @retrofit2.http.POST("api/orders")
    retrofit2.Call<java.util.Map<String, Object>> createOrder(@retrofit2.http.Body java.util.Map<String, Object> body);

    // ==================== GEMINI AI PC ADVISOR API (Anh) ====================
    @retrofit2.http.POST("api/ai/consult")
    retrofit2.Call<com.artifex.app.ui.ai.AiConsultResponse> consultPcBuild(
            @retrofit2.http.Body com.artifex.app.ui.ai.AiConsultRequest request
    );
}
