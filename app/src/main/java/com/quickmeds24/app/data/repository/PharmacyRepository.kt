package com.quickmeds24.app.data.repository

import android.content.Context
import android.util.Log
import androidx.collection.LruCache
import com.google.gson.annotations.SerializedName
import com.quickmeds24.app.data.api.ApiClient
import com.quickmeds24.app.data.api.ApiConfig
import com.quickmeds24.app.data.api.MedicineSearchItemDto
import com.quickmeds24.app.data.api.NearbyPharmaciesApi
import com.quickmeds24.app.data.api.PharmacyDto
import com.quickmeds24.app.data.model.Coordinates
import com.quickmeds24.app.data.model.DeliveryLocation
import com.quickmeds24.app.data.model.Medicine
import com.quickmeds24.app.data.model.Pharmacy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

const val SERVICE_UNAVAILABLE_MESSAGE = "Services are not present here"

data class PharmacyDataResponse(
    @SerializedName("selected_location") val selectedLocation: DeliveryLocation,
    @SerializedName("available_locations") val availableLocations: List<DeliveryLocation>,
    @SerializedName("pharmacies") val pharmacies: List<Pharmacy>,
    val statusMessage: String? = null,
    val appliedRadiusKm: Double? = null
)

data class MedicineSearchResult(
    val medicine: Medicine,
    val pharmacy: Pharmacy,
    val storeName: String = pharmacy.name,
    val storeAddress: String = pharmacy.address,
    val sectorTag: String = extractSectorTag(pharmacy),
    val distanceKm: Double = pharmacy.distanceKm,
    val deliveryMinutes: Int = pharmacy.estimatedDeliveryMinutes,
    val isNearestStoreFallback: Boolean = false,
    val fallbackReason: String? = null
)

fun extractSectorTag(pharmacy: Pharmacy): String {
    val addr = pharmacy.address
    return when {
        addr.contains("Alpha 1", ignoreCase = true) -> "Alpha 1"
        addr.contains("Alpha 2", ignoreCase = true) -> "Alpha 2"
        addr.contains("Knowledge Park 2", ignoreCase = true) -> "Knowledge Park 2"
        addr.contains("Knowledge Park 3", ignoreCase = true) -> "Knowledge Park 3"
        addr.contains("Sector 142", ignoreCase = true) -> "Sector 142"
        addr.contains("Sector 145", ignoreCase = true) -> "Sector 145"
        addr.contains("Sector 22", ignoreCase = true) -> "Sector 22"
        addr.contains("Sector 76", ignoreCase = true) -> "Sector 76"
        addr.contains("Sector 50", ignoreCase = true) -> "Sector 50"
        addr.contains("Sector 137", ignoreCase = true) -> "Sector 137"
        addr.contains("Beta 1", ignoreCase = true) -> "Beta 1"
        addr.contains("Beta 2", ignoreCase = true) -> "Beta 2"
        addr.contains("Gamma 1", ignoreCase = true) -> "Gamma 1"
        addr.contains("Gamma 2", ignoreCase = true) -> "Gamma 2"
        addr.contains("Delta 1", ignoreCase = true) -> "Delta 1"
        addr.contains("Delta 2", ignoreCase = true) -> "Delta 2"
        addr.contains("Pari Chowk", ignoreCase = true) -> "Pari Chowk"
        else -> pharmacy.branch
    }
}

data class PagedSearchResult(
    val items: List<MedicineSearchResult>,
    val totalCount: Int,
    val page: Int,
    val hasMore: Boolean,
    val statusMessage: String? = null,
    val appliedRadiusKm: Double? = null
)

class PharmacyRepository(
    @Suppress("UNUSED_PARAMETER") private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val api: NearbyPharmaciesApi = ApiClient.nearbyPharmaciesApi
) {
    private val tag = "QuickMedsApi"
    private val searchCache = LruCache<String, List<MedicineSearchResult>>(150)

    private fun PharmacyDto.toDomain(medicines: List<Medicine> = emptyList()): Pharmacy = Pharmacy(
        id = id,
        name = name,
        branch = branch,
        address = address,
        rating = rating,
        reviewsCount = reviewsCount,
        distanceKm = distanceKm,
        estimatedDeliveryMinutes = estimatedDeliveryMinutes,
        isOpen = isOpen,
        licenseNo = licenseNo,
        coordinates = Coordinates(latitude = coordinates.lat, longitude = coordinates.lng),
        medicines = medicines
    )

    private fun MedicineSearchItemDto.toDomainMedicine(): Medicine {
        val discount = if (mrp > 0 && mrp > sellingPrice) {
            (((mrp - sellingPrice) / mrp) * 100.0).roundToInt()
        } else 0

        return Medicine(
            id = medicineId,
            name = brandName,
            genericName = genericName,
            brand = manufacturer,
            category = category,
            dosageForm = dosageForm,
            price = sellingPrice,
            mrp = mrp,
            discountPercentage = discount,
            inStock = quantityAvailable > 0,
            stockCount = quantityAvailable,
            prescriptionRequired = prescriptionRequired,
            description = description,
            composition = composition,
            manufacturer = manufacturer,
            imageUrl = imageUrl,
            tags = tags
        )
    }

    private fun MedicineSearchItemDto.toSearchResult(): MedicineSearchResult {
        val domainPharmacy = pharmacy.toDomain()
        val domainMedicine = toDomainMedicine()
        val isFar = domainPharmacy.distanceKm > 2.5
        return MedicineSearchResult(
            medicine = domainMedicine,
            pharmacy = domainPharmacy,
            storeName = domainPharmacy.name,
            storeAddress = domainPharmacy.address,
            sectorTag = extractSectorTag(domainPharmacy),
            distanceKm = domainPharmacy.distanceKm,
            deliveryMinutes = domainPharmacy.estimatedDeliveryMinutes,
            isNearestStoreFallback = isFar,
            fallbackReason = if (isFar) {
                "Available at ${domainPharmacy.name} (${domainPharmacy.distanceKm} km • ${domainPharmacy.estimatedDeliveryMinutes} min)"
            } else null
        )
    }

    /**
     * Fetches live pharmacies from PostgreSQL + PostGIS only.
     * Backend expands radius progressively: 2 -> 5 -> 10 -> 20 -> 30 -> 40 -> 50 km max.
     * Zero mock/offline fallback: returns empty list with "Services are not present here" if none found.
     */
    suspend fun getPharmacyData(userLocation: DeliveryLocation? = null): PharmacyDataResponse = withContext(ioDispatcher) {
        val selectedLocation = userLocation ?: PharmacyDataGenerator.LOCATIONS.first()
        val coords = selectedLocation.coordinates

        try {
            val response = api.getNearbyPharmacies(
                latitude = coords.latitude,
                longitude = coords.longitude,
                radiusKm = 2.0,
                maxRadiusKm = 50.0,
                page = 1,
                limit = 20
            )
            Log.d(
                tag,
                "LIVE getNearbyPharmacies -> ${response.items.size} stores, radius=${response.appliedRadiusKm}km, status=${response.availabilityStatus}"
            )
            val livePharmacies = response.items.map { it.toDomain() }
            PharmacyDataResponse(
                selectedLocation = selectedLocation,
                availableLocations = emptyList(),
                pharmacies = livePharmacies,
                statusMessage = if (livePharmacies.isEmpty()) {
                    response.message ?: SERVICE_UNAVAILABLE_MESSAGE
                } else null,
                appliedRadiusKm = response.appliedRadiusKm
            )
        } catch (e: Exception) {
            Log.w(tag, "getNearbyPharmacies failed (${ApiConfig.apiBaseUrl}): ${e.message}")
            PharmacyDataResponse(
                selectedLocation = selectedLocation,
                availableLocations = emptyList(),
                pharmacies = emptyList(),
                statusMessage = SERVICE_UNAVAILABLE_MESSAGE,
                appliedRadiusKm = 50.0
            )
        }
    }

    /**
     * Searches live medicines from PostgreSQL + PostGIS only (2 -> 5 -> 10 -> 20 -> 30 -> 40 -> 50 km max).
     * Never falls back to mock data and never caches empty/failed results.
     */
    suspend fun searchMedicines(
        query: String,
        categoryFilter: String? = null,
        userLocation: DeliveryLocation? = null,
        pharmacyId: String? = null
    ): List<MedicineSearchResult> = withContext(ioDispatcher) {
        val cleanQuery = query.trim().lowercase()
        val userCoords = userLocation?.coordinates ?: Coordinates(28.4735, 77.5098)
        val cacheKey = "$cleanQuery|${categoryFilter ?: "ALL"}|${pharmacyId ?: "ALL"}|${userCoords.latitude},${userCoords.longitude}"

        searchCache.get(cacheKey)?.let { return@withContext it }

        try {
            val response = api.searchMedicines(
                latitude = userCoords.latitude,
                longitude = userCoords.longitude,
                query = cleanQuery.ifEmpty { null },
                pharmacyId = pharmacyId,
                category = categoryFilter,
                radiusKm = 2.0,
                maxRadiusKm = 50.0,
                page = 1,
                limit = 40
            )
            val mapped = response.items.map { it.toSearchResult() }
            if (mapped.isNotEmpty()) {
                searchCache.put(cacheKey, mapped)
            }
            mapped
        } catch (e: Exception) {
            Log.w(tag, "searchMedicines failed (${ApiConfig.apiBaseUrl}): ${e.message}")
            emptyList()
        }
    }

    /**
     * Paginated live search (2 -> 5 -> 10 -> 20 -> 30 -> 40 -> 50 km max).
     * Zero mock/fallback logic — returns empty list + "Services are not present here" when none found.
     */
    suspend fun searchMedicinesPaged(
        query: String,
        page: Int = 1,
        pageSize: Int = 5,
        userLocation: DeliveryLocation? = null,
        pharmacyId: String? = null
    ): PagedSearchResult = withContext(ioDispatcher) {
        val cleanQuery = query.trim().lowercase()
        val userCoords = userLocation?.coordinates ?: Coordinates(28.4735, 77.5098)

        try {
            val response = api.searchMedicines(
                latitude = userCoords.latitude,
                longitude = userCoords.longitude,
                query = cleanQuery.ifEmpty { null },
                pharmacyId = pharmacyId,
                radiusKm = 2.0,
                maxRadiusKm = 50.0,
                page = page,
                limit = pageSize
            )
            Log.d(
                tag,
                "LIVE searchMedicinesPaged(q='$cleanQuery', pharmacyId=$pharmacyId, page=$page) -> ${response.items.size} items, radius=${response.appliedRadiusKm}km"
            )
            val mapped = response.items.map { it.toSearchResult() }
            PagedSearchResult(
                items = mapped,
                totalCount = (page - 1) * pageSize + mapped.size + if (response.hasMore) pageSize else 0,
                page = page,
                hasMore = response.hasMore,
                statusMessage = if (mapped.isEmpty()) {
                    response.message ?: SERVICE_UNAVAILABLE_MESSAGE
                } else null,
                appliedRadiusKm = response.appliedRadiusKm
            )
        } catch (e: Exception) {
            Log.w(tag, "searchMedicinesPaged failed (${ApiConfig.apiBaseUrl}): ${e.message}")
            PagedSearchResult(
                items = emptyList(),
                totalCount = 0,
                page = page,
                hasMore = false,
                statusMessage = SERVICE_UNAVAILABLE_MESSAGE,
                appliedRadiusKm = 50.0
            )
        }
    }

    fun clearCache() {
        searchCache.evictAll()
    }
}
