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
import com.quickmeds24.app.utils.GeoLocationUtils
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class PharmacyDataResponse(
    @SerializedName("selected_location") val selectedLocation: DeliveryLocation,
    @SerializedName("available_locations") val availableLocations: List<DeliveryLocation>,
    @SerializedName("pharmacies") val pharmacies: List<Pharmacy>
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
        addr.contains("Omega 1", ignoreCase = true) -> "Omega 1"
        addr.contains("Pi 1", ignoreCase = true) -> "Pi 1"
        addr.contains("Chi 2", ignoreCase = true) -> "Chi 2"
        addr.contains("Jagat Farm", ignoreCase = true) -> "Jagat Farm"
        addr.contains("Surajpur", ignoreCase = true) -> "Surajpur"
        addr.contains("Ecotech 3", ignoreCase = true) -> "Ecotech 3"
        else -> pharmacy.branch
    }
}

data class PagedSearchResult(
    val items: List<MedicineSearchResult>,
    val totalCount: Int,
    val page: Int,
    val hasMore: Boolean
)

class PharmacyRepository(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val api: NearbyPharmaciesApi = ApiClient.nearbyPharmaciesApi
) {
    private val tag = "QuickMedsApi"

    @Volatile
    private var cachedData: PharmacyDataResponse? = null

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

    suspend fun getPharmacyData(userLocation: DeliveryLocation? = null): PharmacyDataResponse = withContext(ioDispatcher) {
        val locations = PharmacyDataGenerator.LOCATIONS
        val selectedLocation = userLocation ?: locations.first()
        val coords = selectedLocation.coordinates

        // 1. Live backend fetch (PostgreSQL + PostGIS via Mac localStaging / staging / prod)
        try {
            val response = api.getNearbyPharmacies(
                latitude = coords.latitude,
                longitude = coords.longitude,
                radiusKm = 10.0,
                maxRadiusKm = 10.0,
                page = 1,
                limit = 20
            )
            if (response.items.isNotEmpty()) {
                Log.d(tag, "LIVE getNearbyPharmacies -> ${response.items.size} stores from ${ApiConfig.apiBaseUrl}")
                val livePharmacies = response.items.map { it.toDomain() }
                val result = PharmacyDataResponse(
                    selectedLocation = selectedLocation,
                    availableLocations = locations,
                    pharmacies = livePharmacies
                )
                cachedData = result
                return@withContext result
            }
        } catch (e: Exception) {
            Log.w(tag, "Backend unreachable (${ApiConfig.apiBaseUrl}), using fallback data: ${e.message}")
        }

        // 2. Fallback to local mock data if offline/unreachable
        val rawData = cachedData ?: run {
            val allPharmacies = PharmacyDataGenerator.generateAllPharmacies()
            val response = PharmacyDataResponse(
                selectedLocation = locations.first(),
                availableLocations = locations,
                pharmacies = allPharmacies
            )
            cachedData = response
            response
        }

        val userCoords = userLocation?.coordinates ?: rawData.selectedLocation.coordinates
        val updatedPharmacies = rawData.pharmacies.map { pharm ->
            val dist = GeoLocationUtils.calculateDistanceKm(userCoords, pharm.coordinates)
            val mins = GeoLocationUtils.calculateDeliveryMinutes(dist)
            pharm.copy(
                distanceKm = dist,
                estimatedDeliveryMinutes = mins
            )
        }.sortedBy { it.distanceKm }

        PharmacyDataResponse(
            selectedLocation = userLocation ?: rawData.selectedLocation,
            availableLocations = rawData.availableLocations,
            pharmacies = updatedPharmacies
        )
    }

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

        // 1. Live Approach 3 PostGIS search from backend
        try {
            val response = api.searchMedicines(
                latitude = userCoords.latitude,
                longitude = userCoords.longitude,
                query = cleanQuery.ifEmpty { null },
                pharmacyId = pharmacyId,
                category = categoryFilter,
                radiusKm = 2.0,
                maxRadiusKm = 10.0,
                page = 1,
                limit = 40
            )
            Log.d(
                tag,
                "LIVE searchMedicines(q='$cleanQuery') -> ${response.items.size} items, radius=${response.appliedRadiusKm}km, status=${response.availabilityStatus}"
            )
            val mapped = response.items.map { it.toSearchResult() }
            searchCache.put(cacheKey, mapped)
            return@withContext mapped
        } catch (e: Exception) {
            Log.w(tag, "Live search failed (${ApiConfig.apiBaseUrl}), falling back to local mock: ${e.message}")
        }

        // 2. Fallback to local mock search
        val data = getPharmacyData(userLocation)
        val sortedPharmacies = data.pharmacies
        val results = ArrayList<MedicineSearchResult>(200)

        fun matchesQuery(med: Medicine): Boolean {
            if (cleanQuery.isEmpty()) return true
            return med.name.lowercase().contains(cleanQuery) ||
                med.genericName.lowercase().contains(cleanQuery) ||
                med.brand.lowercase().contains(cleanQuery) ||
                med.tags.any { it.lowercase().contains(cleanQuery) }
        }

        if (!pharmacyId.isNullOrBlank()) {
            val targetedPharm = sortedPharmacies.find { it.id == pharmacyId }
            if (targetedPharm != null) {
                val sector = extractSectorTag(targetedPharm)
                for (med in targetedPharm.medicines) {
                    if (matchesQuery(med)) {
                        results.add(
                            MedicineSearchResult(
                                medicine = med,
                                pharmacy = targetedPharm,
                                storeName = targetedPharm.name,
                                storeAddress = targetedPharm.address,
                                sectorTag = sector,
                                distanceKm = targetedPharm.distanceKm,
                                deliveryMinutes = targetedPharm.estimatedDeliveryMinutes,
                                isNearestStoreFallback = false
                            )
                        )
                    }
                }
            }
            searchCache.put(cacheKey, results)
            return@withContext results
        }

        val pharmMatches = mutableListOf<Pair<Pharmacy, List<Medicine>>>()
        for (pharm in sortedPharmacies) {
            val matched = pharm.medicines.filter { matchesQuery(it) }
            if (matched.isNotEmpty()) {
                pharmMatches.add(pharm to matched)
            }
        }

        if (pharmMatches.isNotEmpty()) {
            val maxMeds = pharmMatches.maxOf { it.second.size }
            val seenMedNames = mutableSetOf<String>()
            val chunkSize = 2

            for (startIdx in 0 until maxMeds step chunkSize) {
                for ((pharm, medList) in pharmMatches) {
                    val endIdx = (startIdx + chunkSize).coerceAtMost(medList.size)
                    if (startIdx < medList.size) {
                        val sector = extractSectorTag(pharm)
                        val isFarStore = pharm.distanceKm > 2.5

                        for (i in startIdx until endIdx) {
                            val med = medList[i]
                            val key = "${med.name.lowercase()}|${pharm.id}"
                            if (!seenMedNames.contains(key)) {
                                seenMedNames.add(key)
                                results.add(
                                    MedicineSearchResult(
                                        medicine = med,
                                        pharmacy = pharm,
                                        storeName = pharm.name,
                                        storeAddress = pharm.address,
                                        sectorTag = sector,
                                        distanceKm = pharm.distanceKm,
                                        deliveryMinutes = pharm.estimatedDeliveryMinutes,
                                        isNearestStoreFallback = isFarStore,
                                        fallbackReason = if (isFarStore) {
                                            "Available at ${pharm.name} (${pharm.distanceKm} km • ${pharm.estimatedDeliveryMinutes} min)"
                                        } else null
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        searchCache.put(cacheKey, results)
        results
    }

    suspend fun searchMedicinesPaged(
        query: String,
        page: Int = 1,
        pageSize: Int = 5,
        userLocation: DeliveryLocation? = null,
        pharmacyId: String? = null
    ): PagedSearchResult = withContext(ioDispatcher) {
        val cleanQuery = query.trim().lowercase()
        val userCoords = userLocation?.coordinates ?: Coordinates(28.4735, 77.5098)

        // 1. Live paginated Approach 3 search
        try {
            val response = api.searchMedicines(
                latitude = userCoords.latitude,
                longitude = userCoords.longitude,
                query = cleanQuery.ifEmpty { null },
                pharmacyId = pharmacyId,
                radiusKm = 2.0,
                maxRadiusKm = 10.0,
                page = page,
                limit = pageSize
            )
            val mapped = response.items.map { it.toSearchResult() }
            return@withContext PagedSearchResult(
                items = mapped,
                totalCount = (page - 1) * pageSize + mapped.size + if (response.hasMore) pageSize else 0,
                page = page,
                hasMore = response.hasMore
            )
        } catch (e: Exception) {
            Log.w(tag, "Live paged search failed, using fallback: ${e.message}")
        }

        val allResults = searchMedicines(
            query = query,
            userLocation = userLocation,
            pharmacyId = pharmacyId
        )
        val fromIndex = (page - 1) * pageSize
        val toIndex = (fromIndex + pageSize).coerceAtMost(allResults.size)

        val pagedItems = if (fromIndex < allResults.size) {
            allResults.subList(fromIndex, toIndex)
        } else {
            emptyList()
        }

        PagedSearchResult(
            items = pagedItems,
            totalCount = allResults.size,
            page = page,
            hasMore = toIndex < allResults.size
        )
    }

    fun clearCache() {
        searchCache.evictAll()
    }
}
