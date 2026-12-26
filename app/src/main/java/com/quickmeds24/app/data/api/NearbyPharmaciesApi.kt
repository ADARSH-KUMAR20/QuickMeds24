package com.quickmeds24.app.data.api

import com.google.gson.annotations.SerializedName
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

data class HealthResponse(
    @SerializedName("status") val status: String,
    @SerializedName("service") val service: String,
    @SerializedName("requiredExtensionsPresent") val requiredExtensionsPresent: Boolean
)

data class GeoCoordsDto(
    @SerializedName("lat") val lat: Double,
    @SerializedName("lng") val lng: Double
)

data class PharmacyDto(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("branch") val branch: String,
    @SerializedName("address") val address: String,
    @SerializedName("rating") val rating: Double,
    @SerializedName("reviews_count") val reviewsCount: Int,
    @SerializedName("distance_meters") val distanceMeters: Int,
    @SerializedName("distance_km") val distanceKm: Double,
    @SerializedName("estimated_delivery_minutes") val estimatedDeliveryMinutes: Int,
    @SerializedName("is_open") val isOpen: Boolean,
    @SerializedName("license_no") val licenseNo: String,
    @SerializedName("coordinates") val coordinates: GeoCoordsDto
)

data class NearbyPharmaciesResponse(
    @SerializedName("items") val items: List<PharmacyDto>,
    @SerializedName("availabilityStatus") val availabilityStatus: String? = null,
    @SerializedName("message") val message: String? = null,
    @SerializedName("appliedRadiusKm") val appliedRadiusKm: Double,
    @SerializedName("nextRadiusKm") val nextRadiusKm: Double?,
    @SerializedName("maxRadiusKm") val maxRadiusKm: Double,
    @SerializedName("page") val page: Int,
    @SerializedName("limit") val limit: Int,
    @SerializedName("hasMore") val hasMore: Boolean
)

data class MedicineSearchItemDto(
    @SerializedName("medicine_id") val medicineId: String,
    @SerializedName("brand_name") val brandName: String,
    @SerializedName("generic_name") val genericName: String,
    @SerializedName("composition") val composition: String,
    @SerializedName("strength") val strength: String?,
    @SerializedName("dosage_form") val dosageForm: String,
    @SerializedName("pack_size") val packSize: String,
    @SerializedName("manufacturer") val manufacturer: String,
    @SerializedName("category") val category: String,
    @SerializedName("prescription_required") val prescriptionRequired: Boolean,
    @SerializedName("description") val description: String,
    @SerializedName("image_url") val imageUrl: String?,
    @SerializedName("tags") val tags: List<String>,
    @SerializedName("mrp") val mrp: Double,
    @SerializedName("selling_price") val sellingPrice: Double,
    @SerializedName("quantity_available") val quantityAvailable: Int,
    @SerializedName("expiry_date") val expiryDate: String,
    @SerializedName("pharmacy") val pharmacy: PharmacyDto
)

data class MedicineSearchResponse(
    @SerializedName("items") val items: List<MedicineSearchItemDto>,
    @SerializedName("availabilityStatus") val availabilityStatus: String,
    @SerializedName("message") val message: String? = null,
    @SerializedName("appliedRadiusKm") val appliedRadiusKm: Double,
    @SerializedName("nextRadiusKm") val nextRadiusKm: Double?,
    @SerializedName("maxRadiusKm") val maxRadiusKm: Double,
    @SerializedName("page") val page: Int,
    @SerializedName("limit") val limit: Int,
    @SerializedName("hasMore") val hasMore: Boolean
)

interface NearbyPharmaciesApi {

    @GET("api/v1/health")
    suspend fun checkHealth(): HealthResponse

    @GET("api/v1/pharmacies/nearby")
    suspend fun getNearbyPharmacies(
        @Query("lat") latitude: Double = 28.4735,
        @Query("lng") longitude: Double = 77.5098,
        @Query("radiusKm") radiusKm: Double = 2.0,
        @Query("maxRadiusKm") maxRadiusKm: Double = 50.0,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20
    ): NearbyPharmaciesResponse

    @GET("api/v1/medicines/search")
    suspend fun searchMedicines(
        @Query("lat") latitude: Double = 28.4735,
        @Query("lng") longitude: Double = 77.5098,
        @Query("q") query: String? = null,
        @Query("pharmacyId") pharmacyId: String? = null,
        @Query("category") category: String? = null,
        @Query("radiusKm") radiusKm: Double = 2.0,
        @Query("maxRadiusKm") maxRadiusKm: Double = 50.0,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20
    ): MedicineSearchResponse

    @GET("api/v1/medicines/{id}")
    suspend fun getMedicineDetail(
        @Path("id") medicineId: String,
        @Query("pharmacyId") pharmacyId: String? = null
    ): MedicineDetailResponseDto

    @POST("api/v1/orders/create")
    suspend fun createOrder(@Body request: CreateOrderRequestDto): CreateOrderResponseDto

    @POST("api/v1/orders/{orderId}/confirm-payment")
    suspend fun confirmPayment(
        @Path("orderId") orderId: String,
        @Body request: ConfirmPaymentRequestDto
    ): OrderTrackingResponseDto

    @GET("api/v1/orders/my-history")
    suspend fun getMyOrderHistory(): UserOrderHistoryResponseDto

    @GET("api/v1/orders/{orderId}/tracking")
    suspend fun getOrderTracking(
        @Path("orderId") orderId: String
    ): OrderTrackingResponseDto

    @POST("api/v1/orders/{orderId}/expand-wave")
    suspend fun expandOrderWave(
        @Path("orderId") orderId: String,
        @Body request: ExpandWaveRequestDto
    ): OrderTrackingResponseDto

    @POST("api/v1/orders/{orderId}/cancel")
    suspend fun cancelOrder(
        @Path("orderId") orderId: String
    ): OrderTrackingResponseDto

    @POST("api/v1/auth/firebase-phone")
    suspend fun loginWithFirebasePhone(
        @Body request: FirebasePhoneLoginRequestDto
    ): AuthTokensResponseDto

    @POST("api/v1/auth/email/send-otp")
    suspend fun sendEmailOtp(
        @Body request: EmailSendOtpRequestDto
    ): EmailSendOtpResponseDto

    @POST("api/v1/auth/email/verify-otp")
    suspend fun verifyEmailOtp(
        @Body request: EmailVerifyOtpRequestDto
    ): AuthTokensResponseDto

    @POST("api/v1/auth/refresh")
    suspend fun refreshSession(
        @Body request: RefreshTokenRequestDto
    ): AuthTokensResponseDto

    @POST("api/v1/auth/logout")
    suspend fun logout(
        @Body request: LogoutRequestDto
    )

    @GET("api/v1/auth/me")
    suspend fun getMe(): AuthUserDto
}

data class FirebasePhoneLoginRequestDto(
    @SerializedName("firebaseIdToken") val firebaseIdToken: String,
    @SerializedName("devicePlatform") val devicePlatform: String = "ANDROID_USER",
    @SerializedName("fullName") val fullName: String? = null
)

data class EmailSendOtpRequestDto(
    @SerializedName("email") val email: String,
    @SerializedName("mode") val mode: String = "LOGIN",
    @SerializedName("fullName") val fullName: String? = null
)

data class EmailSendOtpResponseDto(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("email") val email: String,
    @SerializedName("mode") val mode: String,
    @SerializedName("expiresInSeconds") val expiresInSeconds: Int,
    @SerializedName("message") val message: String
)

data class EmailVerifyOtpRequestDto(
    @SerializedName("email") val email: String,
    @SerializedName("otp") val otp: String,
    @SerializedName("mode") val mode: String = "LOGIN",
    @SerializedName("fullName") val fullName: String? = null,
    @SerializedName("phone") val phone: String? = null,
    @SerializedName("firebasePhoneIdToken") val firebasePhoneIdToken: String? = null,
    @SerializedName("devicePlatform") val devicePlatform: String = "ANDROID_USER"
)

data class RefreshTokenRequestDto(
    @SerializedName("refreshToken") val refreshToken: String,
    @SerializedName("devicePlatform") val devicePlatform: String = "ANDROID_USER"
)

data class LogoutRequestDto(
    @SerializedName("refreshToken") val refreshToken: String?
)

data class AuthUserDto(
    @SerializedName("id") val id: String,
    @SerializedName("role") val role: String,
    @SerializedName("fullName") val fullName: String,
    @SerializedName("phone") val phone: String?,
    @SerializedName("email") val email: String?,
    @SerializedName("isPhoneVerified") val isPhoneVerified: Boolean
)

data class AuthTokensResponseDto(
    @SerializedName("accessToken") val accessToken: String,
    @SerializedName("refreshToken") val refreshToken: String,
    @SerializedName("tokenType") val tokenType: String,
    @SerializedName("expiresInSeconds") val expiresInSeconds: Long,
    @SerializedName("user") val user: AuthUserDto
)

data class CreateOrderItemDto(
    @SerializedName("medicineId") val medicineId: String? = null,
    @SerializedName("medicineName") val medicineName: String,
    @SerializedName("composition") val composition: String? = null,
    @SerializedName("strength") val strength: String? = null,
    @SerializedName("quantity") val quantity: Int,
    @SerializedName("mrp") val mrp: Double? = null,
    @SerializedName("sellingPrice") val sellingPrice: Double
)

data class CreateOrderRequestDto(
    @SerializedName("pharmacyId") val pharmacyId: String? = null,
    @SerializedName("pharmacyName") val pharmacyName: String? = null,
    @SerializedName("customerName") val customerName: String = "QuickMeds Customer",
    @SerializedName("customerPhone") val customerPhone: String = "+919999999999",
    @SerializedName("deliveryArea") val deliveryArea: String,
    @SerializedName("deliveryAddressText") val deliveryAddressText: String,
    @SerializedName("deliveryLat") val deliveryLat: Double,
    @SerializedName("deliveryLng") val deliveryLng: Double,
    @SerializedName("paymentMethod") val paymentMethod: String = "UPI_GPAY",
    @SerializedName("paymentTiming") val paymentTiming: String = "PREPAID",
    @SerializedName("items") val items: List<CreateOrderItemDto>
)

data class CreateOrderPharmacyDto(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("address") val address: String,
    @SerializedName("latitude") val latitude: Double,
    @SerializedName("longitude") val longitude: Double
)

data class CreateOrderResponseDto(
    @SerializedName("orderId") val orderId: String,
    @SerializedName("orderCode") val orderCode: String,
    @SerializedName("paymentId") val paymentId: String?,
    @SerializedName("orderStatus") val orderStatus: String,
    @SerializedName("paymentStatus") val paymentStatus: String,
    @SerializedName("itemsSubtotal") val itemsSubtotal: Double,
    @SerializedName("displayDeliveryFee") val displayDeliveryFee: Double,
    @SerializedName("deliveryFeeCharged") val deliveryFeeCharged: Double,
    @SerializedName("totalAmount") val totalAmount: Double,
    @SerializedName("testPaymentAmount") val testPaymentAmount: Double,
    @SerializedName("payeeVpa") val payeeVpa: String,
    @SerializedName("payeeName") val payeeName: String,
    @SerializedName("deliveryOtp") val deliveryOtp: String,
    @SerializedName("mode") val mode: String,
    @SerializedName("estimatedDistanceKm") val estimatedDistanceKm: Double,
    @SerializedName("pharmacy") val pharmacy: CreateOrderPharmacyDto
)

data class ConfirmPaymentRequestDto(
    @SerializedName("upiTxnRef") val upiTxnRef: String? = null,
    @SerializedName("paymentMethod") val paymentMethod: String = "UPI_GPAY",
    @SerializedName("paidAmount") val paidAmount: Double = 1.0,
    @SerializedName("gatewayStatus") val gatewayStatus: String = "SUCCESS"
)

data class TrackingPharmacyDto(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("address") val address: String,
    @SerializedName("lat") val lat: Double,
    @SerializedName("lng") val lng: Double
)

data class TrackingDeliveryDto(
    @SerializedName("area") val area: String,
    @SerializedName("address") val address: String,
    @SerializedName("lat") val lat: Double,
    @SerializedName("lng") val lng: Double
)

data class TrackingShipmentDto(
    @SerializedName("id") val id: String,
    @SerializedName("channelOrderId") val channelOrderId: String,
    @SerializedName("shiprocketOrderId") val shiprocketOrderId: Long,
    @SerializedName("shiprocketShipmentId") val shiprocketShipmentId: Long,
    @SerializedName("awbCode") val awbCode: String?,
    @SerializedName("courierCompanyId") val courierCompanyId: Int?,
    @SerializedName("courierName") val courierName: String?,
    @SerializedName("modeOfTransport") val modeOfTransport: Int?,
    @SerializedName("statusName") val statusName: String,
    @SerializedName("statusId") val statusId: Int,
    @SerializedName("stage") val stage: String,
    @SerializedName("isPollingActive") val isPollingActive: Boolean,
    @SerializedName("serviceabilityDistanceKm") val serviceabilityDistanceKm: Double,
    @SerializedName("quotedRate") val quotedRate: Double,
    @SerializedName("pickupOtp") val pickupOtp: String?,
    @SerializedName("dropOtp") val dropOtp: String?,
    @SerializedName("pollCount") val pollCount: Int
)

data class TrackingRiderDto(
    @SerializedName("name") val name: String?,
    @SerializedName("phone") val phone: String?,
    @SerializedName("vehicleNumber") val vehicleNumber: String?,
    @SerializedName("courierName") val courierName: String?,
    @SerializedName("courierId") val courierId: Int?,
    @SerializedName("lat") val lat: Double,
    @SerializedName("lng") val lng: Double,
    @SerializedName("distanceRemainingKm") val distanceRemainingKm: Double,
    @SerializedName("etaMinutes") val etaMinutes: Int,
    @SerializedName("snapshotSource") val snapshotSource: String?,
    @SerializedName("capturedAt") val capturedAt: String?
)

data class ExpandWaveRequestDto(
    @SerializedName("radiusKm") val radiusKm: Int,
    @SerializedName("waveNumber") val waveNumber: Int
)

data class UserOrderHistoryItemDto(
    @SerializedName("orderId") val orderId: String,
    @SerializedName("orderCode") val orderCode: String,
    @SerializedName("orderStatus") val orderStatus: String,
    @SerializedName("paymentStatus") val paymentStatus: String,
    @SerializedName("paymentMethod") val paymentMethod: String,
    @SerializedName("pharmacyName") val pharmacyName: String,
    @SerializedName("pharmacySector") val pharmacySector: String,
    @SerializedName("pharmacyAddress") val pharmacyAddress: String,
    @SerializedName("itemsSummary") val itemsSummary: String,
    @SerializedName("itemCount") val itemCount: Int,
    @SerializedName("totalAmount") val totalAmount: Double,
    @SerializedName("deliveryOtp") val deliveryOtp: String,
    @SerializedName("placedAt") val placedAt: String?,
    @SerializedName("deliveredAt") val deliveredAt: String?
)

data class UserOrderHistoryResponseDto(
    @SerializedName("orders") val orders: List<UserOrderHistoryItemDto> = emptyList()
)

data class PharmacyRequestHistoryDto(
    @SerializedName("requestId") val requestId: String,
    @SerializedName("pharmacyId") val pharmacyId: String,
    @SerializedName("pharmacyName") val pharmacyName: String,
    @SerializedName("branch") val branch: String,
    @SerializedName("address") val address: String,
    @SerializedName("waveNumber") val waveNumber: Int,
    @SerializedName("distanceKm") val distanceKm: Double,
    @SerializedName("status") val status: String,
    @SerializedName("rejectionReason") val rejectionReason: String?,
    @SerializedName("requestedAt") val requestedAt: String?,
    @SerializedName("respondedAt") val respondedAt: String?
)

data class OrderTrackingResponseDto(
    @SerializedName("mode") val mode: String,
    @SerializedName("orderId") val orderId: String,
    @SerializedName("orderCode") val orderCode: String,
    @SerializedName("orderStatus") val orderStatus: String,
    @SerializedName("paymentStatus") val paymentStatus: String,
    @SerializedName("itemsSubtotal") val itemsSubtotal: Double,
    @SerializedName("displayDeliveryFee") val displayDeliveryFee: Double,
    @SerializedName("deliveryFeeCharged") val deliveryFeeCharged: Double,
    @SerializedName("totalAmount") val totalAmount: Double,
    @SerializedName("deliveryOtp") val deliveryOtp: String,
    @SerializedName("pharmacy") val pharmacy: TrackingPharmacyDto,
    @SerializedName("delivery") val delivery: TrackingDeliveryDto,
    @SerializedName("shipment") val shipment: TrackingShipmentDto?,
    @SerializedName("rider") val rider: TrackingRiderDto?,
    @SerializedName("pharmacyRequests") val pharmacyRequests: List<PharmacyRequestHistoryDto> = emptyList(),
    @SerializedName("routingExpiresAt") val routingExpiresAt: String? = null,
    @SerializedName("routingElapsedSeconds") val routingElapsedSeconds: Int? = null,
    @SerializedName("autoCancelRemainingSeconds") val autoCancelRemainingSeconds: Int? = null
)

data class SafetyAdviceDto(
    @SerializedName("severity") val severity: String? = null,
    @SerializedName("description") val description: String? = null
)

data class DrugFaqItemDto(
    @SerializedName("question") val question: String? = null,
    @SerializedName("answer") val answer: String? = null,
    @SerializedName("q") val q: String? = null,
    @SerializedName("a") val a: String? = null
)

data class MedicineClinicalDetailsDto(
    @SerializedName("product_id") val productId: String? = null,
    @SerializedName("product_name") val productName: String? = null,
    @SerializedName("product_type") val productType: String? = null,
    @SerializedName("composition") val composition: String? = null,
    @SerializedName("marketing_company") val marketingCompany: String? = null,
    @SerializedName("manufacturing_company") val manufacturingCompany: String? = null,
    @SerializedName("packaging") val packaging: String? = null,
    @SerializedName("package") val packageType: String? = null,
    @SerializedName("qty") val qty: String? = null,
    @SerializedName("product_form") val productForm: String? = null,
    @SerializedName("mrp") val mrp: Double? = null,
    @SerializedName("product_information") val productInformation: String? = null,
    @SerializedName("product_usage") val productUsage: String? = null,
    @SerializedName("benefits") val benefits: String? = null,
    @SerializedName("side_effects") val sideEffects: String? = null,
    @SerializedName("how_it_works") val howItWorks: String? = null,
    @SerializedName("alcohol_interaction") val alcoholInteraction: SafetyAdviceDto? = null,
    @SerializedName("pregnancy") val pregnancy: SafetyAdviceDto? = null,
    @SerializedName("breastfeeding") val breastfeeding: SafetyAdviceDto? = null,
    @SerializedName("driving") val driving: SafetyAdviceDto? = null,
    @SerializedName("kidney") val kidney: SafetyAdviceDto? = null,
    @SerializedName("liver") val liver: SafetyAdviceDto? = null,
    @SerializedName("missed_dose") val missedDose: String? = null,
    @SerializedName("faq") val faq: List<DrugFaqItemDto>? = null,
    @SerializedName("chemical_class") val chemicalClass: String? = null,
    @SerializedName("habit_forming") val habitForming: String? = null,
    @SerializedName("category_name") val categoryName: String? = null,
    @SerializedName("action_class") val actionClass: String? = null
)

data class MedicineSubstituteDto(
    @SerializedName("medicine_id") val medicineId: String,
    @SerializedName("name") val name: String,
    @SerializedName("manufacturer") val manufacturer: String,
    @SerializedName("price") val price: Double,
    @SerializedName("image_url") val imageUrl: String? = null
)

data class MedicineDetailResponseDto(
    @SerializedName("medicine_id") val medicineId: String,
    @SerializedName("brand_name") val brandName: String,
    @SerializedName("generic_name") val genericName: String,
    @SerializedName("composition") val composition: String,
    @SerializedName("strength") val strength: String? = null,
    @SerializedName("dosage_form") val dosageForm: String,
    @SerializedName("pack_size") val packSize: String,
    @SerializedName("manufacturer") val manufacturer: String,
    @SerializedName("category") val category: String,
    @SerializedName("prescription_required") val prescriptionRequired: Boolean,
    @SerializedName("description") val description: String = "",
    @SerializedName("image_url") val imageUrl: String? = null,
    @SerializedName("image_urls") val imageUrls: List<String> = emptyList(),
    @SerializedName("tags") val tags: List<String> = emptyList(),
    @SerializedName("standard_mrp") val standardMrp: Double = 0.0,
    @SerializedName("brand_catalog_id") val brandCatalogId: String? = null,
    @SerializedName("match_type") val matchType: String? = null,
    @SerializedName("external_product_id") val externalProductId: String? = null,
    @SerializedName("matched_product_name") val matchedProductName: String? = null,
    @SerializedName("matched_company") val matchedCompany: String? = null,
    @SerializedName("enrichment_status") val enrichmentStatus: String? = null,
    @SerializedName("clinical_details") val clinicalDetails: MedicineClinicalDetailsDto? = null,
    @SerializedName("substitutes") val substitutes: List<MedicineSubstituteDto> = emptyList()
)
