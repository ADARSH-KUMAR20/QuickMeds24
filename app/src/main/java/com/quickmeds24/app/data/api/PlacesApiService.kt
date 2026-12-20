package com.quickmeds24.app.data.api

import android.content.Context
import android.location.Geocoder
import android.os.Build
import android.util.Log
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.quickmeds24.app.data.model.Coordinates
import com.quickmeds24.app.data.model.DeliveryLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

// UI-facing prediction model (kept stable for ViewModel & LocationScreen)
data class PlacePrediction(
    @SerializedName("description") val description: String,
    @SerializedName("place_id") val placeId: String,
    @SerializedName("structured_formatting") val structuredFormatting: StructuredFormatting?
)

data class StructuredFormatting(
    @SerializedName("main_text") val mainText: String,
    @SerializedName("secondary_text") val secondaryText: String?
)

data class PlaceSearchOutcome(
    val predictions: List<PlacePrediction> = emptyList(),
    val errorMessage: String? = null
)

// -------- Google Places API (New): https://places.googleapis.com/v1/ --------

data class NewPlacesLatLng(
    @SerializedName("latitude") val latitude: Double,
    @SerializedName("longitude") val longitude: Double
)

data class NewPlacesCircle(
    @SerializedName("center") val center: NewPlacesLatLng,
    @SerializedName("radius") val radius: Double
)

data class NewPlacesLocationBias(
    @SerializedName("circle") val circle: NewPlacesCircle
)

data class NewAutocompleteRequest(
    @SerializedName("input") val input: String,
    @SerializedName("includedRegionCodes") val includedRegionCodes: List<String> = listOf("in"),
    @SerializedName("locationBias") val locationBias: NewPlacesLocationBias? = null,
    @SerializedName("languageCode") val languageCode: String = "en"
)

data class NewLocalizedText(
    @SerializedName("text") val text: String?
)

data class NewStructuredFormat(
    @SerializedName("mainText") val mainText: NewLocalizedText?,
    @SerializedName("secondaryText") val secondaryText: NewLocalizedText?
)

data class NewPlacePredictionDto(
    @SerializedName("placeId") val placeId: String?,
    @SerializedName("text") val text: NewLocalizedText?,
    @SerializedName("structuredFormat") val structuredFormat: NewStructuredFormat?
)

data class NewSuggestionDto(
    @SerializedName("placePrediction") val placePrediction: NewPlacePredictionDto?
)

data class NewAutocompleteResponse(
    @SerializedName("suggestions") val suggestions: List<NewSuggestionDto>?
)

data class NewAddressComponent(
    @SerializedName("longText") val longText: String?,
    @SerializedName("shortText") val shortText: String?,
    @SerializedName("types") val types: List<String>?
)

data class NewPlaceDetailsResponse(
    @SerializedName("id") val id: String?,
    @SerializedName("displayName") val displayName: NewLocalizedText?,
    @SerializedName("formattedAddress") val formattedAddress: String?,
    @SerializedName("location") val location: NewPlacesLatLng?,
    @SerializedName("addressComponents") val addressComponents: List<NewAddressComponent>?
)

data class GoogleApiErrorBody(
    @SerializedName("error") val error: GoogleApiErrorDetail?
)

data class GoogleApiErrorDetail(
    @SerializedName("message") val message: String?,
    @SerializedName("status") val status: String?
)

// -------- Google Geocoding API (non-legacy reverse geocoding) --------

data class GeocodeAddressComponent(
    @SerializedName("long_name") val longName: String,
    @SerializedName("short_name") val shortName: String,
    @SerializedName("types") val types: List<String>
)

data class GeocodeLatLng(
    @SerializedName("lat") val lat: Double,
    @SerializedName("lng") val lng: Double
)

data class GeocodeGeometry(
    @SerializedName("location") val location: GeocodeLatLng
)

data class GeocodeResult(
    @SerializedName("place_id") val placeId: String?,
    @SerializedName("formatted_address") val formattedAddress: String?,
    @SerializedName("geometry") val geometry: GeocodeGeometry?,
    @SerializedName("address_components") val addressComponents: List<GeocodeAddressComponent>?
)

data class GeocodeResponse(
    @SerializedName("results") val results: List<GeocodeResult>?,
    @SerializedName("status") val status: String?,
    @SerializedName("error_message") val errorMessage: String?
)

interface PlacesNewApi {
    @POST("v1/places:autocomplete")
    suspend fun autocomplete(
        @Header("X-Goog-Api-Key") apiKey: String,
        @Header("X-Goog-FieldMask") fieldMask: String =
            "suggestions.placePrediction.placeId,suggestions.placePrediction.text,suggestions.placePrediction.structuredFormat",
        @Body body: NewAutocompleteRequest
    ): Response<NewAutocompleteResponse>

    @GET("v1/places/{placeId}")
    suspend fun getPlaceDetails(
        @Path("placeId") placeId: String,
        @Header("X-Goog-Api-Key") apiKey: String,
        @Header("X-Goog-FieldMask") fieldMask: String =
            "id,displayName,formattedAddress,location,addressComponents"
    ): Response<NewPlaceDetailsResponse>
}

interface GeocodingApi {
    @GET("maps/api/geocode/json")
    suspend fun reverseGeocode(
        @Query("latlng") latLng: String,
        @Query("key") apiKey: String
    ): GeocodeResponse
}

class PlacesRepository(
    private val apiKey: String = "AIzaSyApzOlgm8f7BSWMoFfMft3hRs75o2V06do"
) {
    private val tag = "QuickMedsPlaces"
    private val gson = Gson()

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private val placesNewApi: PlacesNewApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://places.googleapis.com/")
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(PlacesNewApi::class.java)
    }

    private val geocodingApi: GeocodingApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://maps.googleapis.com/")
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(GeocodingApi::class.java)
    }

    private fun extractGoogleError(response: Response<*>): String {
        val raw = runCatching { response.errorBody()?.string() }.getOrNull()
        val parsed = raw?.let {
            runCatching { gson.fromJson(it, GoogleApiErrorBody::class.java)?.error?.message }.getOrNull()
        }
        return parsed ?: "Google Places HTTP ${response.code()}"
    }

    /**
     * Live Google Places API (New) Autocomplete.
     */
    suspend fun searchPlacePredictions(
        query: String,
        biasCoords: Coordinates? = null
    ): PlaceSearchOutcome = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) return@withContext PlaceSearchOutcome()

        try {
            val bias = biasCoords?.let {
                NewPlacesLocationBias(
                    circle = NewPlacesCircle(
                        center = NewPlacesLatLng(it.latitude, it.longitude),
                        radius = 50_000.0
                    )
                )
            }
            val response = placesNewApi.autocomplete(
                apiKey = apiKey,
                body = NewAutocompleteRequest(
                    input = clean,
                    locationBias = bias
                )
            )
            if (!response.isSuccessful) {
                val err = extractGoogleError(response)
                Log.w(tag, "Places (New) autocomplete failed: $err")
                return@withContext PlaceSearchOutcome(errorMessage = err)
            }

            val predictions = response.body()?.suggestions.orEmpty().mapNotNull { s ->
                val p = s.placePrediction ?: return@mapNotNull null
                val placeId = p.placeId ?: return@mapNotNull null
                val fullText = p.text?.text ?: return@mapNotNull null
                val mainText = p.structuredFormat?.mainText?.text ?: fullText.substringBefore(",")
                val secondaryText = p.structuredFormat?.secondaryText?.text
                    ?: fullText.substringAfter(",", "").trim().ifEmpty { null }
                PlacePrediction(
                    description = fullText,
                    placeId = placeId,
                    structuredFormatting = StructuredFormatting(
                        mainText = mainText,
                        secondaryText = secondaryText
                    )
                )
            }
            Log.d(tag, "Places (New) autocomplete OK -> ${predictions.size} results")
            PlaceSearchOutcome(predictions = predictions)
        } catch (e: Exception) {
            Log.w(tag, "Places (New) autocomplete error: ${e.message}")
            PlaceSearchOutcome(errorMessage = e.message ?: "Unable to reach Google Places API (New)")
        }
    }

    /**
     * Resolves a selected Google Place ID using Places API (New) Details.
     */
    suspend fun getPlaceDetails(placeId: String): Result<DeliveryLocation> = withContext(Dispatchers.IO) {
        try {
            val response = placesNewApi.getPlaceDetails(
                placeId = placeId,
                apiKey = apiKey
            )
            if (!response.isSuccessful) {
                val err = extractGoogleError(response)
                Log.w(tag, "Places (New) details failed for $placeId: $err")
                return@withContext Result.failure(IllegalStateException(err))
            }
            val result = response.body()
            val loc = result?.location
            if (result == null || loc == null) {
                return@withContext Result.failure(IllegalStateException("Selected place has no coordinates."))
            }

            val components = result.addressComponents.orEmpty()
            fun find(type: String): String? =
                components.firstOrNull { it.types?.contains(type) == true }?.longText

            val subLocality = find("sublocality_level_1")
                ?: find("sublocality")
                ?: find("neighborhood")
                ?: find("route")
            val city = find("locality") ?: find("administrative_area_level_2") ?: ""
            val state = find("administrative_area_level_1") ?: ""
            val pincode = find("postal_code") ?: ""
            val area = result.displayName?.text?.takeIf { it.isNotBlank() }
                ?: subLocality
                ?: city.takeIf { it.isNotBlank() }
                ?: result.formattedAddress?.substringBefore(",")?.trim()
                ?: "Selected Location"
            val full = result.formattedAddress
                ?: listOf(area, city, state, pincode).filter { it.isNotBlank() }.joinToString(", ")

            Log.d(tag, "Places (New) details OK -> $full (${loc.latitude}, ${loc.longitude})")
            Result.success(
                DeliveryLocation(
                    id = result.id ?: placeId,
                    area = area,
                    landmark = subLocality ?: result.displayName?.text,
                    city = city,
                    state = state,
                    pincode = pincode,
                    fullAddress = full,
                    coordinates = Coordinates(loc.latitude, loc.longitude)
                )
            )
        } catch (e: Exception) {
            Log.w(tag, "Places (New) details error: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * Reverse-geocodes device GPS coordinates using Google Geocoding API (with Android Geocoder fallback).
     */
    suspend fun reverseGeocode(
        coords: Coordinates,
        context: Context? = null
    ): Result<DeliveryLocation> = withContext(Dispatchers.IO) {
        // 1. Google Geocoding API
        try {
            val latLng = "${coords.latitude},${coords.longitude}"
            val response = geocodingApi.reverseGeocode(latLng = latLng, apiKey = apiKey)
            val first = response.results?.firstOrNull()
            if (response.status == "OK" && first != null) {
                val components = first.addressComponents.orEmpty()
                fun find(type: String): String? =
                    components.firstOrNull { it.types.contains(type) }?.longName

                val subLocality = find("sublocality_level_1")
                    ?: find("sublocality")
                    ?: find("neighborhood")
                    ?: find("route")
                val city = find("locality") ?: find("administrative_area_level_2") ?: ""
                val state = find("administrative_area_level_1") ?: ""
                val pincode = find("postal_code") ?: ""
                val area = subLocality
                    ?: city.takeIf { it.isNotBlank() }
                    ?: first.formattedAddress?.substringBefore(",")?.trim()
                    ?: "Current Location"
                val full = first.formattedAddress
                    ?: listOf(area, city, state, pincode).filter { it.isNotBlank() }.joinToString(", ")

                Log.d(tag, "Google Geocode OK -> $full")
                return@withContext Result.success(
                    DeliveryLocation(
                        id = first.placeId ?: "gps-${coords.latitude},${coords.longitude}",
                        area = area,
                        landmark = subLocality,
                        city = city,
                        state = state,
                        pincode = pincode,
                        fullAddress = full,
                        coordinates = coords
                    )
                )
            }
            Log.w(tag, "Google Geocode status=${response.status} msg=${response.errorMessage}")
        } catch (e: Exception) {
            Log.w(tag, "Google Geocode failed: ${e.message}")
        }

        // 2. Fallback to Android built-in Geocoder (real on-device reverse geocoding, never mock)
        if (context != null && Geocoder.isPresent()) {
            try {
                val geocoder = Geocoder(context, Locale.getDefault())
                val address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    suspendCancellableCoroutine { cont ->
                        geocoder.getFromLocation(coords.latitude, coords.longitude, 1) { list ->
                            cont.resume(list.firstOrNull())
                        }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(coords.latitude, coords.longitude, 1)?.firstOrNull()
                }

                if (address != null) {
                    val area = address.subLocality
                        ?: address.thoroughfare
                        ?: address.featureName
                        ?: address.locality
                        ?: "Current Location"
                    val city = address.locality ?: address.subAdminArea ?: ""
                    val state = address.adminArea ?: ""
                    val pincode = address.postalCode ?: ""
                    val full = address.getAddressLine(0)
                        ?: listOfNotNull(area, city, state, pincode).joinToString(", ")
                    Log.d(tag, "Android Geocoder OK -> $full")
                    return@withContext Result.success(
                        DeliveryLocation(
                            id = "gps-${coords.latitude},${coords.longitude}",
                            area = area,
                            landmark = address.subThoroughfare ?: address.thoroughfare,
                            city = city,
                            state = state,
                            pincode = pincode,
                            fullAddress = full,
                            coordinates = coords
                        )
                    )
                }
            } catch (e: Exception) {
                Log.w(tag, "Android Geocoder failed: ${e.message}")
            }
        }

        // 3. Final coordinates-only fallback
        Result.success(
            DeliveryLocation(
                id = "gps-${coords.latitude},${coords.longitude}",
                area = "Current Location",
                landmark = "GPS coordinates detected",
                city = "",
                state = "",
                pincode = "",
                fullAddress = String.format(Locale.US, "Lat %.5f, Lng %.5f", coords.latitude, coords.longitude),
                coordinates = coords
            )
        )
    }
}
