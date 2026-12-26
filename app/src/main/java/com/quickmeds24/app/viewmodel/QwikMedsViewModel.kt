package com.quickmeds24.app.viewmodel

import android.app.Activity
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quickmeds24.app.data.api.ApiClient
import com.quickmeds24.app.data.api.ConfirmPaymentRequestDto
import com.quickmeds24.app.data.api.CreateOrderItemDto
import com.quickmeds24.app.data.api.CreateOrderRequestDto
import com.quickmeds24.app.data.api.CreateOrderResponseDto
import com.quickmeds24.app.data.api.EmailSendOtpRequestDto
import com.quickmeds24.app.data.api.EmailVerifyOtpRequestDto
import com.quickmeds24.app.data.api.FirebasePhoneLoginRequestDto
import com.quickmeds24.app.data.api.LogoutRequestDto
import com.quickmeds24.app.data.api.PlacePrediction
import com.quickmeds24.app.data.api.PlacesRepository
import com.quickmeds24.app.data.local.TokenManager
import com.quickmeds24.app.utils.FirebasePhoneAuthHelper
import com.quickmeds24.app.utils.UpiPaymentHelper
import com.quickmeds24.app.utils.DeviceLocationHelper
import kotlinx.coroutines.Job
import com.quickmeds24.app.data.local.UserPreferencesManager
import com.quickmeds24.app.data.model.*
import com.quickmeds24.app.data.repository.MedicineSearchResult
import com.quickmeds24.app.data.repository.PharmacyRepository
import com.quickmeds24.app.utils.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

@OptIn(FlowPreview::class)
class QwikMedsViewModel(application: Application) : AndroidViewModel(application) {
    private val pharmacyRepository = PharmacyRepository(application.applicationContext)
    private val placesRepository = PlacesRepository()
    val userPrefs = UserPreferencesManager(application.applicationContext)

    // Ensure EncryptedSharedPreferences is initialized BEFORE determining the start screen
    private val initialScreen: String = run {
        TokenManager.init(application.applicationContext)
        if (TokenManager.hasValidSession()) "home" else "splash"
    }

    // Current Screen Name and BackStack (skips Splash/Get Started completely when logged in!)
    private val navigationStack = mutableListOf(initialScreen)
    private val _currentScreen = MutableStateFlow(initialScreen)
    val currentScreen: StateFlow<String> = _currentScreen.asStateFlow()

    // Location (Restored from UserDefaults or default Alpha 1)
    private val _selectedLocation = MutableStateFlow(
        DeliveryLocation(
            id = userPrefs.locationId,
            area = userPrefs.locationArea,
            landmark = null,
            city = userPrefs.locationCity,
            state = userPrefs.locationState,
            pincode = userPrefs.locationPincode,
            fullAddress = userPrefs.locationAddress,
            coordinates = Coordinates(userPrefs.locationLat, userPrefs.locationLng)
        )
    )
    val selectedLocation: StateFlow<DeliveryLocation> = _selectedLocation.asStateFlow()

    private val _availableLocations = MutableStateFlow<List<DeliveryLocation>>(emptyList())
    val availableLocations: StateFlow<List<DeliveryLocation>> = _availableLocations.asStateFlow()

    private val _currentGpsLocation = MutableStateFlow<DeliveryLocation?>(null)
    val currentGpsLocation: StateFlow<DeliveryLocation?> = _currentGpsLocation.asStateFlow()

    private val _isFetchingCurrentLocation = MutableStateFlow(false)
    val isFetchingCurrentLocation: StateFlow<Boolean> = _isFetchingCurrentLocation.asStateFlow()

    private val _locationError = MutableStateFlow<String?>(null)
    val locationError: StateFlow<String?> = _locationError.asStateFlow()

    private val _placesPredictions = MutableStateFlow<List<PlacePrediction>>(emptyList())
    val placesPredictions: StateFlow<List<PlacePrediction>> = _placesPredictions.asStateFlow()

    private val _isSearchingPlaces = MutableStateFlow(false)
    val isSearchingPlaces: StateFlow<Boolean> = _isSearchingPlaces.asStateFlow()

    private val _isResolvingPlace = MutableStateFlow(false)
    val isResolvingPlace: StateFlow<Boolean> = _isResolvingPlace.asStateFlow()

    private val _placeSearchError = MutableStateFlow<String?>(null)
    val placeSearchError: StateFlow<String?> = _placeSearchError.asStateFlow()

    private var placeSearchJob: Job? = null
    private var activeSearchJob: Job? = null
    private var activeSearchVersion: Long = 0L

    // Pharmacies & Catalog (Live PostgreSQL + PostGIS, up to 50 km)
    private val _pharmacies = MutableStateFlow<List<Pharmacy>>(emptyList())
    val pharmacies: StateFlow<List<Pharmacy>> = _pharmacies.asStateFlow()

    private val _pharmacyStatusMessage = MutableStateFlow<String?>(null)
    val pharmacyStatusMessage: StateFlow<String?> = _pharmacyStatusMessage.asStateFlow()

    // Fast Paginated Search State (Showing 5 initially, then paginate +5 more)
    private val _searchResults = MutableStateFlow<List<MedicineSearchResult>>(emptyList())
    val searchResults: StateFlow<List<MedicineSearchResult>> = _searchResults.asStateFlow()

    private val _searchStatusMessage = MutableStateFlow<String?>(null)
    val searchStatusMessage: StateFlow<String?> = _searchStatusMessage.asStateFlow()

    // Selected Pharmacy Filter (When user clicks a specific pharmacy like Wellness Forever to see its medicines)
    private val _selectedPharmacyFilter = MutableStateFlow<Pharmacy?>(null)
    val selectedPharmacyFilter: StateFlow<Pharmacy?> = _selectedPharmacyFilter.asStateFlow()

    // Clean Start: No prefilled search query
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _currentPage = MutableStateFlow(1)
    val currentPage: StateFlow<Int> = _currentPage.asStateFlow()

    private val _hasMorePages = MutableStateFlow(true)
    val hasMorePages: StateFlow<Boolean> = _hasMorePages.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    // Selected Medicine Detail
    private val _selectedMedicineResult = MutableStateFlow<MedicineSearchResult?>(null)
    val selectedMedicineResult: StateFlow<MedicineSearchResult?> = _selectedMedicineResult.asStateFlow()

    // Cart Items: CLEAN START - NO PREFILLED ITEMS
    private val _cartItems = MutableStateFlow<List<CartItem>>(emptyList())
    val cartItems: StateFlow<List<CartItem>> = _cartItems.asStateFlow()

    // Targeted Pharmacy for current order
    private val _targetedPharmacy = MutableStateFlow<Pharmacy?>(null)
    val targetedPharmacy: StateFlow<Pharmacy?> = _targetedPharmacy.asStateFlow()

    // Candidate Pharmacies for Zomato-style broadcasting request animation
    private val _candidatePharmacies = MutableStateFlow<List<Pharmacy>>(emptyList())
    val candidatePharmacies: StateFlow<List<Pharmacy>> = _candidatePharmacies.asStateFlow()

    // Payment and Order
    private val _selectedPaymentMethod = MutableStateFlow(PaymentMethod.UPI_GPAY)
    val selectedPaymentMethod: StateFlow<PaymentMethod> = _selectedPaymentMethod.asStateFlow()

    // Active Order Tracking & State
    private val _activeOrderId = MutableStateFlow(userPrefs.activeOrderId.ifEmpty { "QM-8847" })
    val activeOrderId: StateFlow<String> = _activeOrderId.asStateFlow()

    private val _isProcessingOrder = MutableStateFlow(false)
    val isProcessingOrder: StateFlow<Boolean> = _isProcessingOrder.asStateFlow()

    private val _orderError = MutableStateFlow<String?>(null)
    val orderError: StateFlow<String?> = _orderError.asStateFlow()

    private val _pendingBackendOrder = MutableStateFlow<CreateOrderResponseDto?>(null)
    val pendingBackendOrder: StateFlow<CreateOrderResponseDto?> = _pendingBackendOrder.asStateFlow()

    private val _hasActiveOrder = MutableStateFlow(userPrefs.hasActiveOrder)
    val hasActiveOrder: StateFlow<Boolean> = _hasActiveOrder.asStateFlow()

    private val _showBlinkitConfirmation = MutableStateFlow(false)
    val showBlinkitConfirmation: StateFlow<Boolean> = _showBlinkitConfirmation.asStateFlow()

    // Delivered / Previous Orders list stored locally in UserDefaults
    private val _deliveredOrders = MutableStateFlow<List<DeliveredOrder>>(userPrefs.getDeliveredOrders())
    val deliveredOrders: StateFlow<List<DeliveredOrder>> = _deliveredOrders.asStateFlow()

    // Temporary snapshot for active order so it can be cleanly archived upon delivery
    private var pendingOrderSummary: String = ""
    private var pendingOrderItemCount: Int = 0
    private var pendingOrderTotal: Double = 0.0
    private var pendingPharmacyName: String = ""
    private var pendingPharmacySector: String = ""
    private var pendingPharmacyAddress: String = ""

    // Delivery Partner Fee / Rider Pay fixed at ₹30.00
    val riderPay: Double = 30.0

    // Auth: Live Email OTP (Brevo) + Live Firebase Phone OTP + Backend JWT Access/Refresh Session
    val userPhone = MutableStateFlow(TokenManager.userPhone ?: userPrefs.userPhone)
    val userEmail = MutableStateFlow("")
    val regFullName = MutableStateFlow("")
    val authMode = MutableStateFlow("LOGIN")
    val verifiedPhoneE164 = MutableStateFlow<String?>(null)
    val firebasePhoneIdToken = MutableStateFlow<String?>(null)
    val otpDigits = MutableStateFlow(listOf("", "", "", "", "", ""))
    private val _isSendingOtp = MutableStateFlow(false)
    val isSendingOtp: StateFlow<Boolean> = _isSendingOtp.asStateFlow()
    private val _isVerifyingOtp = MutableStateFlow(false)
    val isVerifyingOtp: StateFlow<Boolean> = _isVerifyingOtp.asStateFlow()
    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()
    private val _autoFilledOtp = MutableStateFlow("")
    val autoFilledOtp: StateFlow<String> = _autoFilledOtp.asStateFlow()

    // Pull-to-refresh reload state
    val isRefreshing = MutableStateFlow(false)

    init {
        TokenManager.init(application.applicationContext)
        loadInitialData()
        setupDebouncedSearch()
        observeSessionExpiry()
        if (TokenManager.hasValidSession()) {
            refreshUserOrderHistory()
            syncActiveOrderWithServer()
        }
    }

    /**
     * Checks whether the locally cached activeOrderId still exists and is active on PostgreSQL.
     * Automatically removes the stale Home Screen "Track Live Order" card if the order was
     * deleted (404), cancelled, or already completed on the backend.
     */
    fun syncActiveOrderWithServer() {
        val orderId = userPrefs.activeOrderId.trim()
        if (!userPrefs.hasActiveOrder || orderId.isBlank()) return
        val uuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        if (!uuidRegex.matches(orderId)) return

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val res = ApiClient.nearbyPharmaciesApi.getOrderTracking(orderId)
                val st = res.orderStatus.uppercase()
                if (st == "CANCELLED" || st == "COMPLETED" || st == "UNAVAILABLE_WITHIN_10KM" || st == "UNAVAILABLE_WITHIN_50KM") {
                    _hasActiveOrder.value = false
                    userPrefs.clearActiveOrder()
                }
            } catch (e: retrofit2.HttpException) {
                if (e.code() == 404) {
                    _hasActiveOrder.value = false
                    userPrefs.clearActiveOrder()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun observeSessionExpiry() {
        viewModelScope.launch {
            TokenManager.sessionExpiredEvents.collect {
                _authError.value = "Session expired. Please sign in with your email again."
                userPrefs.isLoggedIn = false
                navigationStack.clear()
                navigationStack.add("get_started")
                _currentScreen.value = "get_started"
            }
        }
    }

    fun onSplashContinue() {
        if (TokenManager.hasValidSession()) {
            userPrefs.isLoggedIn = true
            userPhone.value = TokenManager.userPhone ?: userPrefs.userPhone
            navigateTo("home")
        } else {
            navigateTo("get_started")
        }
    }

    fun clearAuthError() {
        _authError.value = null
    }

    fun setVerifiedRegisterPhone(e164Phone: String, idToken: String) {
        verifiedPhoneE164.value = e164Phone
        firebasePhoneIdToken.value = idToken
        userPhone.value = e164Phone
        _authError.value = null
    }

    fun clearVerifiedRegisterPhone() {
        verifiedPhoneE164.value = null
        firebasePhoneIdToken.value = null
    }

    private fun extractApiErrorMessage(e: Throwable, fallback: String): String {
        if (e is retrofit2.HttpException) {
            val raw = try { e.response()?.errorBody()?.string() } catch (_: Exception) { null }
            if (!raw.isNullOrBlank()) {
                try {
                    val obj = org.json.JSONObject(raw)
                    val msg = obj.opt("message")
                    if (msg is org.json.JSONArray && msg.length() > 0) return msg.optString(0)
                    if (msg is String && msg.isNotBlank()) return msg
                } catch (_: Exception) {
                }
            }
        }
        return e.message?.takeIf { it.isNotBlank() } ?: fallback
    }

    fun sendEmailOtp(
        email: String,
        mode: String,
        fullName: String? = null,
        phone: String? = null,
        isResend: Boolean = false
    ) {
        val cleanEmail = email.trim().lowercase()
        val normalizedMode = if (mode.uppercase() == "REGISTER") "REGISTER" else "LOGIN"
        val cleanName = fullName?.trim().takeIf { !it.isNullOrBlank() }
        val cleanPhone = phone?.trim().takeIf { !it.isNullOrBlank() }

        userEmail.value = cleanEmail
        authMode.value = normalizedMode
        if (cleanName != null) regFullName.value = cleanName
        if (cleanPhone != null) userPhone.value = cleanPhone

        _isSendingOtp.value = true
        _authError.value = null

        viewModelScope.launch(Dispatchers.IO) {
            try {
                ApiClient.nearbyPharmaciesApi.sendEmailOtp(
                    EmailSendOtpRequestDto(
                        email = cleanEmail,
                        mode = normalizedMode,
                        fullName = cleanName
                    )
                )
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    _isSendingOtp.value = false
                    if (!isResend) {
                        navigateTo("otp")
                    }
                }
            } catch (e: Exception) {
                val message = extractApiErrorMessage(
                    e,
                    "Unable to send OTP to $cleanEmail. Please try again."
                )
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    _isSendingOtp.value = false
                    _authError.value = message
                }
            }
        }
    }

    fun verifyEmailOtp(otpCode: String) {
        val cleanEmail = userEmail.value.trim().lowercase()
        val normalizedMode = authMode.value
        val cleanName = regFullName.value.trim().takeIf { it.isNotBlank() }
        val cleanPhone = userPhone.value.trim().takeIf { it.isNotBlank() }
        val phoneToken = if (normalizedMode == "REGISTER") firebasePhoneIdToken.value else null

        _isVerifyingOtp.value = true
        _authError.value = null

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val res = ApiClient.nearbyPharmaciesApi.verifyEmailOtp(
                    EmailVerifyOtpRequestDto(
                        email = cleanEmail,
                        otp = otpCode.filter { it.isDigit() }.take(6),
                        mode = normalizedMode,
                        fullName = cleanName,
                        phone = cleanPhone,
                        firebasePhoneIdToken = phoneToken,
                        devicePlatform = "ANDROID_USER"
                    )
                )
                TokenManager.saveSession(
                    accessToken = res.accessToken,
                    refreshToken = res.refreshToken,
                    expiresInSeconds = res.expiresInSeconds,
                    userId = res.user.id,
                    userPhone = res.user.phone,
                    userName = res.user.fullName
                )
                userPrefs.isLoggedIn = true
                userPrefs.userPhone = res.user.phone ?: cleanPhone ?: userPrefs.userPhone
                userPrefs.userName = res.user.fullName
                userPhone.value = res.user.phone ?: cleanPhone ?: userPhone.value

                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    _isVerifyingOtp.value = false
                    verifiedPhoneE164.value = null
                    firebasePhoneIdToken.value = null
                    refreshUserOrderHistory()
                    navigationStack.clear()
                    navigationStack.add("location")
                    _currentScreen.value = "location"
                }
            } catch (e: Exception) {
                val message = extractApiErrorMessage(
                    e,
                    "Incorrect or expired OTP. Please try again."
                )
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    _isVerifyingOtp.value = false
                    _authError.value = message
                }
            }
        }
    }

    fun sendPhoneOtp(activity: Activity, e164Phone: String, isResend: Boolean = false) {
        _isSendingOtp.value = true
        _authError.value = null
        _autoFilledOtp.value = ""
        userPhone.value = e164Phone

        FirebasePhoneAuthHelper.sendOtp(
            activity = activity,
            e164Phone = e164Phone,
            isResend = isResend,
            onCodeSent = {
                _isSendingOtp.value = false
                if (!isResend) {
                    navigateTo("otp")
                }
            },
            onAutoVerified = { firebaseIdToken, smsCode ->
                _isSendingOtp.value = false
                if (!smsCode.isNullOrBlank()) {
                    _autoFilledOtp.value = smsCode
                }
                exchangeFirebaseTokenWithBackend(firebaseIdToken)
            },
            onError = { message ->
                _isSendingOtp.value = false
                _authError.value = message
            }
        )
    }

    fun verifyManualOtp(otpCode: String) {
        _isVerifyingOtp.value = true
        _authError.value = null

        FirebasePhoneAuthHelper.verifyCode(
            otpCode = otpCode,
            onSuccess = { firebaseIdToken ->
                exchangeFirebaseTokenWithBackend(firebaseIdToken)
            },
            onError = { message ->
                _isVerifyingOtp.value = false
                _authError.value = message
            }
        )
    }

    private fun exchangeFirebaseTokenWithBackend(firebaseIdToken: String) {
        _isVerifyingOtp.value = true
        _authError.value = null

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val res = ApiClient.nearbyPharmaciesApi.loginWithFirebasePhone(
                    FirebasePhoneLoginRequestDto(
                        firebaseIdToken = firebaseIdToken,
                        devicePlatform = "ANDROID_USER"
                    )
                )
                TokenManager.saveSession(
                    accessToken = res.accessToken,
                    refreshToken = res.refreshToken,
                    expiresInSeconds = res.expiresInSeconds,
                    userId = res.user.id,
                    userPhone = res.user.phone,
                    userName = res.user.fullName
                )
                userPrefs.isLoggedIn = true
                userPrefs.userPhone = res.user.phone ?: userPhone.value
                userPrefs.userName = res.user.fullName
                userPhone.value = res.user.phone ?: userPhone.value

                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    _isVerifyingOtp.value = false
                    verifiedPhoneE164.value = null
                    firebasePhoneIdToken.value = null
                    refreshUserOrderHistory()
                    navigationStack.clear()
                    navigationStack.add("location")
                    _currentScreen.value = "location"
                }
            } catch (e: Exception) {
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    _isVerifyingOtp.value = false
                    _authError.value = e.message ?: "Unable to verify session with server. Please retry."
                }
            }
        }
    }

    fun logout() {
        val currentRefresh = TokenManager.refreshToken
        viewModelScope.launch(Dispatchers.IO) {
            try {
                ApiClient.nearbyPharmaciesApi.logout(LogoutRequestDto(refreshToken = currentRefresh))
            } catch (_: Exception) {
            }
            FirebasePhoneAuthHelper.signOut()
            TokenManager.clearSession(notifyExpired = false)
            userPrefs.isLoggedIn = false
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                navigationStack.clear()
                navigationStack.add("get_started")
                _currentScreen.value = "get_started"
            }
        }
    }

    private fun loadInitialData() {
        viewModelScope.launch(Dispatchers.IO) {
            val data = pharmacyRepository.getPharmacyData(_selectedLocation.value)
            _pharmacies.value = data.pharmacies
            _pharmacyStatusMessage.value = data.statusMessage
            _availableLocations.value = data.availableLocations

            // Set default targeted pharmacy in Alpha 1 or Alpha 2
            val defaultStore = data.pharmacies.find { it.address.contains("Alpha 1") }
                ?: data.pharmacies.firstOrNull()
            _targetedPharmacy.value = defaultStore

            // Initial search load with page size = 5 (Starts with first 5 medicines)
            executeSearch("", page = 1)
        }
    }

    /**
     * Pull-to-refresh mechanism: re-queries nearest coordinates, updates inventory & pharmacies.
     */
    fun refreshData() {
        viewModelScope.launch(Dispatchers.IO) {
            isRefreshing.value = true
            pharmacyRepository.clearCache()
            val data = pharmacyRepository.getPharmacyData(_selectedLocation.value)
            _pharmacies.value = data.pharmacies
            _pharmacyStatusMessage.value = data.statusMessage
            executeSearch(_searchQuery.value, page = 1)
            syncActiveOrderWithServer()
            refreshUserOrderHistory()
            kotlinx.coroutines.delay(600)
            isRefreshing.value = false
        }
    }

    /**
     * Coroutine Flow Debouncer: triggers search only after 250ms of user typing idle.
     * Keeps Main Thread completely free for smooth UI rendering.
     */
    private fun setupDebouncedSearch() {
        viewModelScope.launch {
            _searchQuery
                .map { it.trim() }
                .debounce(350L)
                .distinctUntilChanged()
                .drop(1) // Initial "" is already fetched by loadInitialData()
                .flowOn(Dispatchers.Default)
                .collectLatest { query ->
                    cancelAndLaunchSearch(query, page = 1)
                }
        }
    }

    private fun cancelAndLaunchSearch(query: String, page: Int) {
        if (page == 1) {
            activeSearchJob?.cancel()
        }
        val version = if (page == 1) ++activeSearchVersion else activeSearchVersion
        activeSearchJob = viewModelScope.launch(Dispatchers.IO) {
            executeSearch(query, page = page, requestVersion = version)
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectPharmacy(pharmacy: Pharmacy) {
        _selectedPharmacyFilter.value = pharmacy
        _searchQuery.value = ""
        _searchResults.value = emptyList()
        _searchStatusMessage.value = null
        cancelAndLaunchSearch("", page = 1)
        navigateTo("search")
    }

    fun clearPharmacyFilter() {
        _selectedPharmacyFilter.value = null
        _searchQuery.value = ""
        _searchResults.value = emptyList()
        _searchStatusMessage.value = null
        cancelAndLaunchSearch("", page = 1)
    }

    /**
     * Executes paginated search (5 items/page) on Dispatchers.IO with stale-response protection.
     */
    private suspend fun executeSearch(
        query: String,
        page: Int,
        requestVersion: Long = ++activeSearchVersion
    ) {
        _isSearching.value = true
        _currentPage.value = page

        try {
            val paged = pharmacyRepository.searchMedicinesPaged(
                query = query,
                page = page,
                pageSize = 5,
                userLocation = _selectedLocation.value,
                pharmacyId = _selectedPharmacyFilter.value?.id
            )

            // Ignore stale responses if a newer search started while this request was in flight
            if (requestVersion != activeSearchVersion) return

            if (page == 1) {
                _searchResults.value = paged.items
                _searchStatusMessage.value = paged.statusMessage
            } else {
                val existingKeys = _searchResults.value
                    .map { "${it.pharmacy.id}|${it.medicine.id}" }
                    .toHashSet()
                val uniqueNew = paged.items.filter {
                    "${it.pharmacy.id}|${it.medicine.id}" !in existingKeys
                }
                _searchResults.value = _searchResults.value + uniqueNew
            }

            _hasMorePages.value = paged.hasMore
        } finally {
            if (requestVersion == activeSearchVersion) {
                _isSearching.value = false
            }
        }
    }

    /**
     * Loads next 5 items when user reaches bottom of the search screen list.
     */
    fun loadNextPage() {
        if (!_isSearching.value && _hasMorePages.value) {
            val nextPage = _currentPage.value + 1
            cancelAndLaunchSearch(_searchQuery.value.trim(), page = nextPage)
        }
    }

    fun fetchCurrentLocation() {
        viewModelScope.launch {
            _isFetchingCurrentLocation.value = true
            _locationError.value = null
            val coordsResult = DeviceLocationHelper.getCurrentCoordinates(getApplication())
            coordsResult.onSuccess { coords ->
                val resolvedResult = placesRepository.reverseGeocode(coords, getApplication())
                resolvedResult.onSuccess { resolved ->
                    _currentGpsLocation.value = resolved
                    setSelectedLocation(resolved)
                }.onFailure { err ->
                    _locationError.value = err.message ?: "Unable to resolve current address."
                }
            }.onFailure { err ->
                _locationError.value = err.message ?: "Unable to fetch current GPS location."
            }
            _isFetchingCurrentLocation.value = false
        }
    }

    fun searchLocationPlaces(query: String) {
        placeSearchJob?.cancel()
        val clean = query.trim()
        if (clean.length < 2) {
            _placesPredictions.value = emptyList()
            _placeSearchError.value = null
            _isSearchingPlaces.value = false
            return
        }
        placeSearchJob = viewModelScope.launch {
            _isSearchingPlaces.value = true
            _placeSearchError.value = null
            kotlinx.coroutines.delay(250)
            val bias = _currentGpsLocation.value?.coordinates ?: _selectedLocation.value.coordinates
            val outcome = placesRepository.searchPlacePredictions(clean, biasCoords = bias)
            _placesPredictions.value = outcome.predictions
            _placeSearchError.value = outcome.errorMessage
            _isSearchingPlaces.value = false
        }
    }

    fun selectPlacePrediction(prediction: PlacePrediction, onResolved: () -> Unit = {}) {
        viewModelScope.launch {
            _isResolvingPlace.value = true
            _placeSearchError.value = null
            val result = placesRepository.getPlaceDetails(prediction.placeId)
            result.onSuccess { resolved ->
                _placesPredictions.value = emptyList()
                setSelectedLocation(resolved)
                onResolved()
            }.onFailure { err ->
                _placeSearchError.value = err.message ?: "Could not fetch details for selected address."
            }
            _isResolvingPlace.value = false
        }
    }

    fun navigateTo(screen: String) {
        if (_currentScreen.value == screen) return

        // Push screen to navigation stack, avoiding duplicate adjacent screen entries
        if (navigationStack.isEmpty() || navigationStack.last() != screen) {
            navigationStack.add(screen)
        }
        _currentScreen.value = screen
    }

    fun handleBackPressed(onExitApp: (() -> Unit)? = null): Boolean {
        // 1. If Blinkit confirmation modal is open, back button dismisses it
        if (_showBlinkitConfirmation.value) {
            _showBlinkitConfirmation.value = false
            return true
        }

        // 2. If backstack has multiple screens, pop the top screen and show previous
        if (navigationStack.size > 1) {
            navigationStack.removeAt(navigationStack.lastIndex)
            val previousScreen = navigationStack.last()
            _currentScreen.value = previousScreen
            return true
        }

        // 3. Fallback screen-to-screen back navigation when stack has 1 screen
        return when (_currentScreen.value) {
            "tracking" -> {
                _currentScreen.value = "order_placed"
                navigationStack.clear()
                navigationStack.add("order_placed")
                true
            }
            "order_placed" -> {
                _currentScreen.value = "cart"
                navigationStack.clear()
                navigationStack.add("cart")
                true
            }
            "cart" -> {
                _currentScreen.value = "home"
                navigationStack.clear()
                navigationStack.add("home")
                true
            }
            "detail" -> {
                _currentScreen.value = "search"
                navigationStack.clear()
                navigationStack.add("search")
                true
            }
            "search" -> {
                _currentScreen.value = "home"
                navigationStack.clear()
                navigationStack.add("home")
                true
            }
            "home" -> {
                _currentScreen.value = "location"
                navigationStack.clear()
                navigationStack.add("location")
                true
            }
            "location" -> {
                _currentScreen.value = "otp"
                navigationStack.clear()
                navigationStack.add("otp")
                true
            }
            "otp" -> {
                _currentScreen.value = "get_started"
                navigationStack.clear()
                navigationStack.add("get_started")
                true
            }
            "get_started" -> {
                _currentScreen.value = "splash"
                navigationStack.clear()
                navigationStack.add("splash")
                true
            }
            "splash" -> {
                onExitApp?.invoke()
                false
            }
            else -> {
                _currentScreen.value = "home"
                navigationStack.clear()
                navigationStack.add("home")
                true
            }
        }
    }

    fun canGoBack(): Boolean = true

    fun setSelectedLocation(location: DeliveryLocation) {
        _selectedLocation.value = location
        userPrefs.locationId = location.id
        userPrefs.locationArea = location.area
        userPrefs.locationAddress = location.fullAddress
        userPrefs.locationCity = location.city
        userPrefs.locationState = location.state
        userPrefs.locationPincode = location.pincode
        userPrefs.locationLat = location.coordinates.latitude
        userPrefs.locationLng = location.coordinates.longitude

        // Recalculate dynamic distance from new coordinates for all 50+ registered pharmacies
        viewModelScope.launch(Dispatchers.IO) {
            pharmacyRepository.clearCache()
            val data = pharmacyRepository.getPharmacyData(location)
            _pharmacies.value = data.pharmacies
            _pharmacyStatusMessage.value = data.statusMessage
            executeSearch(_searchQuery.value, page = 1)
        }
    }

    fun saveUserPhone(phone: String) {
        userPhone.value = phone
        userPrefs.userPhone = phone
        userPrefs.isLoggedIn = true
    }

    fun selectMedicineForDetail(result: MedicineSearchResult) {
        _selectedMedicineResult.value = result
        navigateTo("detail")
    }

    fun addToCart(medicine: Medicine, pharmacy: Pharmacy, qty: Int = 1) {
        val current = _cartItems.value.toMutableList()
        val index = current.indexOfFirst { it.medicine.id == medicine.id }
        if (index >= 0) {
            val existing = current[index]
            current[index] = existing.copy(quantity = existing.quantity + qty)
        } else {
            current.add(CartItem(medicine, qty, pharmacy.id, pharmacy.name, pharmacy.distanceKm, pharmacy.estimatedDeliveryMinutes))
        }
        _cartItems.value = current
        _targetedPharmacy.value = pharmacy
    }

    fun updateCartQuantity(medicineId: String, delta: Int) {
        val current = _cartItems.value.toMutableList()
        val index = current.indexOfFirst { it.medicine.id == medicineId }
        if (index >= 0) {
            val newQty = current[index].quantity + delta
            if (newQty > 0) {
                current[index] = current[index].copy(quantity = newQty)
            } else {
                current.removeAt(index)
            }
            _cartItems.value = current
        }
    }

    fun selectPaymentMethod(method: PaymentMethod) {
        _selectedPaymentMethod.value = method
        userPrefs.paymentMethod = method.name
    }

    fun triggerBlinkitModal() {
        _showBlinkitConfirmation.value = true
    }

    fun dismissBlinkitModal() {
        _showBlinkitConfirmation.value = false
    }

    fun clearOrderError() {
        _orderError.value = null
    }

    fun createBackendOrder(
        onCreated: (CreateOrderResponseDto) -> Unit,
        onError: (String) -> Unit
    ) {
        val currentCart = _cartItems.value
        if (currentCart.isEmpty()) {
            val msg = "Your cart is empty."
            _orderError.value = msg
            onError(msg)
            return
        }

        val targetPharm = _targetedPharmacy.value
        val loc = _selectedLocation.value
        val apiMethod = when (_selectedPaymentMethod.value) {
            PaymentMethod.UPI_GPAY -> "UPI_GPAY"
            PaymentMethod.PHONEPE -> "UPI_PHONEPE"
            PaymentMethod.PAYTM -> "UPI_PAYTM"
            else -> "UPI_GPAY"
        }

        _isProcessingOrder.value = true
        _orderError.value = null

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val response = ApiClient.nearbyPharmaciesApi.createOrder(
                    CreateOrderRequestDto(
                        pharmacyId = targetPharm?.id,
                        pharmacyName = targetPharm?.name,
                        customerName = "QuickMeds Customer",
                        customerPhone = userPhone.value.ifBlank { "+919999999999" },
                        deliveryArea = loc.area,
                        deliveryAddressText = loc.fullAddress,
                        deliveryLat = loc.coordinates.latitude,
                        deliveryLng = loc.coordinates.longitude,
                        paymentMethod = apiMethod,
                        paymentTiming = "PREPAID",
                        items = currentCart.map { item ->
                            CreateOrderItemDto(
                                medicineId = item.medicine.id,
                                medicineName = item.medicine.name,
                                composition = item.medicine.composition.ifBlank { null },
                                quantity = item.quantity,
                                mrp = item.medicine.mrp,
                                sellingPrice = item.medicine.price
                            )
                        }
                    )
                )
                _pendingBackendOrder.value = response
                _isProcessingOrder.value = false
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    onCreated(response)
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Unable to reach server to create order."
                _isProcessingOrder.value = false
                _orderError.value = msg
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    onError(msg)
                }
            }
        }
    }

    fun confirmBackendPaymentAndStartRider(
        order: CreateOrderResponseDto,
        upiTxnRef: String?,
        gatewayStatus: String,
        onDispatched: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val currentCart = _cartItems.value
        val targetPharm = _targetedPharmacy.value
        val apiMethod = when (_selectedPaymentMethod.value) {
            PaymentMethod.UPI_GPAY -> "UPI_GPAY"
            PaymentMethod.PHONEPE -> "UPI_PHONEPE"
            PaymentMethod.PAYTM -> "UPI_PAYTM"
            else -> "UPI_GPAY"
        }

        _isProcessingOrder.value = true
        _orderError.value = null

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val tracking = ApiClient.nearbyPharmaciesApi.confirmPayment(
                    orderId = order.orderId,
                    request = ConfirmPaymentRequestDto(
                        upiTxnRef = upiTxnRef ?: "GPAY-${order.orderCode}-${System.currentTimeMillis()}",
                        paymentMethod = apiMethod,
                        paidAmount = order.testPaymentAmount,
                        gatewayStatus = gatewayStatus
                    )
                )

                // Archive snapshot details
                pendingPharmacyName = tracking.pharmacy.name
                pendingPharmacySector = tracking.delivery.area
                pendingPharmacyAddress = tracking.pharmacy.address
                pendingOrderItemCount = if (currentCart.isNotEmpty()) currentCart.sumOf { it.quantity } else 1
                pendingOrderTotal = tracking.totalAmount
                pendingOrderSummary = if (currentCart.isNotEmpty()) {
                    currentCart.joinToString(", ") { "${it.medicine.name} (${it.quantity}x)" }
                } else "Order ${tracking.orderCode}"

                _activeOrderId.value = tracking.orderId
                _hasActiveOrder.value = true
                _pendingBackendOrder.value = null

                userPrefs.activeOrderId = tracking.orderId
                userPrefs.hasActiveOrder = true
                userPrefs.orderPharmacyName = pendingPharmacyName
                userPrefs.orderPharmacySector = pendingPharmacySector
                userPrefs.deliveryOtp = tracking.shipment?.dropOtp ?: tracking.deliveryOtp

                val candidates = _pharmacies.value.filter { p ->
                    p.id == tracking.pharmacy.id || p.name.equals(tracking.pharmacy.name, ignoreCase = true)
                }.ifEmpty { _pharmacies.value.take(3) }
                _candidatePharmacies.value = candidates

                _cartItems.value = emptyList()
                _isProcessingOrder.value = false

                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    // MUST show expanding-radius notifying pharmacies screen until a pharmacy accepts!
                    navigateTo("order_placed")
                    onDispatched(tracking.orderId)
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Payment confirmation failed. Please retry."
                _isProcessingOrder.value = false
                _orderError.value = msg
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    onError(msg)
                }
            }
        }
    }

    fun confirmOrderAndTrack(): String {
        _showBlinkitConfirmation.value = false
        val newId = "QM-${(1000..9999).random()}"
        _activeOrderId.value = newId
        _hasActiveOrder.value = true

        val currentCart = _cartItems.value
        val targetPharm = _targetedPharmacy.value

        // Capture snapshot before cart is cleared
        pendingPharmacyName = targetPharm?.name ?: "Wellness Forever Alpha 2"
        pendingPharmacySector = if (targetPharm?.address?.contains("Alpha 2") == true) "Alpha 2" else "Alpha 1"
        pendingPharmacyAddress = targetPharm?.address ?: "Shop 8, Main Sector Market, Alpha 2, Greater Noida"
        pendingOrderItemCount = if (currentCart.isNotEmpty()) currentCart.sumOf { it.quantity } else 2
        val itemsTotal = currentCart.sumOf { it.medicine.price * it.quantity }
        pendingOrderTotal = if (itemsTotal > 0) itemsTotal + riderPay else 145.0
        pendingOrderSummary = if (currentCart.isNotEmpty()) {
            currentCart.joinToString(", ") { "${it.medicine.name} (${it.quantity}x)" }
        } else "Telma 40mg (1x), Dolo 650mg (1x)"

        // Persist order details locally in UserDefaults (SharedPreferences)
        userPrefs.activeOrderId = newId
        userPrefs.hasActiveOrder = true
        userPrefs.orderPharmacyName = pendingPharmacyName
        userPrefs.orderPharmacySector = pendingPharmacySector
        userPrefs.deliveryOtp = "4821"

        // Candidate pharmacies in Alpha 1 and Alpha 2 for broadcast
        val candidates = _pharmacies.value.filter { p ->
            p.address.contains("Alpha 1", ignoreCase = true) || p.address.contains("Alpha 2", ignoreCase = true)
        }.take(3)
        _candidatePharmacies.value = candidates.ifEmpty { _pharmacies.value.take(3) }

        // Clear cart now that order is placed
        _cartItems.value = emptyList()

        navigateTo("order_placed")
        return newId
    }

    /**
     * Fetches the authenticated user's REAL orders from PostgreSQL (mapped via JWT customer_id).
     * Automatically restores any active in-flight order after uninstall/reinstall or fresh login!
     */
    fun refreshUserOrderHistory() {
        if (!TokenManager.hasValidSession()) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val res = ApiClient.nearbyPharmaciesApi.getMyOrderHistory()
                val activeStatuses = setOf(
                    "ROUTING",
                    "ACCEPTED",
                    "PREPARING",
                    "RIDER_ASSIGNED",
                    "OUT_FOR_DELIVERY"
                )
                val activeOrder = res.orders.firstOrNull {
                    it.orderStatus.uppercase() in activeStatuses
                }
                if (activeOrder != null) {
                    _activeOrderId.value = activeOrder.orderId
                    _hasActiveOrder.value = true
                    userPrefs.activeOrderId = activeOrder.orderId
                    userPrefs.hasActiveOrder = true
                    pendingPharmacyName = activeOrder.pharmacyName
                    pendingPharmacySector = activeOrder.pharmacySector
                    pendingPharmacyAddress = activeOrder.pharmacyAddress
                    pendingOrderSummary = activeOrder.itemsSummary
                    pendingOrderItemCount = activeOrder.itemCount
                    pendingOrderTotal = activeOrder.totalAmount
                    userPrefs.orderPharmacyName = activeOrder.pharmacyName
                    userPrefs.orderPharmacySector = activeOrder.pharmacySector
                    userPrefs.deliveryOtp = activeOrder.deliveryOtp
                } else {
                    _hasActiveOrder.value = false
                    userPrefs.clearActiveOrder()
                }

                val mapped = res.orders
                    .filter { it.orderStatus.equals("COMPLETED", ignoreCase = true) || it.orderStatus.equals("DELIVERED_PAYMENT_PENDING", ignoreCase = true) }
                    .map { o ->
                        DeliveredOrder(
                            orderId = o.orderCode,
                            pharmacyName = o.pharmacyName,
                            pharmacySector = o.pharmacySector,
                            pharmacyAddress = o.pharmacyAddress,
                            itemsSummary = o.itemsSummary,
                            itemCount = o.itemCount,
                            totalAmount = o.totalAmount,
                            riderPay = 0.0,
                            deliveredTimeIst = if (!o.deliveredAt.isNullOrBlank()) "Delivered • ${o.orderCode}" else "Completed",
                            deliveryOtp = o.deliveryOtp,
                            paymentMethod = o.paymentMethod
                        )
                    }
                _deliveredOrders.value = mapped
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Completes and archives delivered order, refreshing real user history from DB and returning to Home.
     */
    fun completeOrderAndArchive() {
        val completedOrder = DeliveredOrder(
            orderId = _activeOrderId.value.ifEmpty { "QM-ORDER" },
            pharmacyName = pendingPharmacyName.ifEmpty { userPrefs.orderPharmacyName },
            pharmacySector = pendingPharmacySector.ifEmpty { userPrefs.orderPharmacySector },
            pharmacyAddress = pendingPharmacyAddress.ifEmpty { "Greater Noida" },
            itemsSummary = pendingOrderSummary.ifEmpty { "Medicines delivered successfully" },
            itemCount = if (pendingOrderItemCount > 0) pendingOrderItemCount else 1,
            totalAmount = pendingOrderTotal,
            riderPay = 0.0,
            deliveredTimeIst = "Delivered at ${TimeUtils.formatCurrentIstTime()} IST",
            deliveryOtp = userPrefs.deliveryOtp,
            paymentMethod = _selectedPaymentMethod.value.displayName
        )
        userPrefs.saveDeliveredOrder(completedOrder)
        _deliveredOrders.value = userPrefs.getDeliveredOrders()
        refreshUserOrderHistory()

        _hasActiveOrder.value = false
        userPrefs.hasActiveOrder = false
        userPrefs.clearActiveOrder()
        navigateTo("home")
    }

    fun clearDeliveredOrders() {
        userPrefs.clearDeliveredOrders()
        _deliveredOrders.value = emptyList()
    }
}
