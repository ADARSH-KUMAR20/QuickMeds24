package com.quickmeds24.app.data.api

import com.google.gson.annotations.SerializedName
import retrofit2.http.GET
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
        @Query("maxRadiusKm") maxRadiusKm: Double = 10.0,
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
        @Query("maxRadiusKm") maxRadiusKm: Double = 10.0,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20
    ): MedicineSearchResponse
}
