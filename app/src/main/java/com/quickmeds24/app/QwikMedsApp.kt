package com.quickmeds24.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.quickmeds24.app.ui.components.BlinkitConfirmationDialog
import com.quickmeds24.app.ui.components.PushNotificationBanner
import com.quickmeds24.app.ui.screens.*
import com.quickmeds24.app.viewmodel.QwikMedsViewModel
import com.quickmeds24.app.viewmodel.RiderTrackingViewModel

@Composable
fun QwikMedsApp(
    appViewModel: QwikMedsViewModel,
    trackingViewModel: RiderTrackingViewModel
) {
    val currentScreen by appViewModel.currentScreen.collectAsState()
    val selectedLocation by appViewModel.selectedLocation.collectAsState()
    val availableLocations by appViewModel.availableLocations.collectAsState()
    val currentGpsLocation by appViewModel.currentGpsLocation.collectAsState()
    val isFetchingCurrentLocation by appViewModel.isFetchingCurrentLocation.collectAsState()
    val locationError by appViewModel.locationError.collectAsState()
    val placesPredictions by appViewModel.placesPredictions.collectAsState()
    val isSearchingPlaces by appViewModel.isSearchingPlaces.collectAsState()
    val isResolvingPlace by appViewModel.isResolvingPlace.collectAsState()
    val placeSearchError by appViewModel.placeSearchError.collectAsState()
    val pharmacies by appViewModel.pharmacies.collectAsState()
    val pharmacyStatusMessage by appViewModel.pharmacyStatusMessage.collectAsState()
    val candidatePharmacies by appViewModel.candidatePharmacies.collectAsState()
    val searchResults by appViewModel.searchResults.collectAsState()
    val searchStatusMessage by appViewModel.searchStatusMessage.collectAsState()
    val searchQuery by appViewModel.searchQuery.collectAsState()
    val isSearching by appViewModel.isSearching.collectAsState()
    val hasMorePages by appViewModel.hasMorePages.collectAsState()
    val selectedMedicineResult by appViewModel.selectedMedicineResult.collectAsState()
    val cartItems by appViewModel.cartItems.collectAsState()
    val targetedPharmacy by appViewModel.targetedPharmacy.collectAsState()
    val selectedPaymentMethod by appViewModel.selectedPaymentMethod.collectAsState()
    val activeOrderId by appViewModel.activeOrderId.collectAsState()
    val hasActiveOrder by appViewModel.hasActiveOrder.collectAsState()
    val isProcessingOrder by appViewModel.isProcessingOrder.collectAsState()
    val orderError by appViewModel.orderError.collectAsState()
    val showBlinkitConfirmation by appViewModel.showBlinkitConfirmation.collectAsState()
    val userPhone by appViewModel.userPhone.collectAsState()
    val userEmail by appViewModel.userEmail.collectAsState()
    val regFullName by appViewModel.regFullName.collectAsState()
    val authMode by appViewModel.authMode.collectAsState()
    val verifiedPhoneE164 by appViewModel.verifiedPhoneE164.collectAsState()
    val isSendingOtp by appViewModel.isSendingOtp.collectAsState()
    val isVerifyingOtp by appViewModel.isVerifyingOtp.collectAsState()
    val authError by appViewModel.authError.collectAsState()
    val deliveredOrders by appViewModel.deliveredOrders.collectAsState()
    val isRefreshing by appViewModel.isRefreshing.collectAsState()
    val selectedPharmacyFilter by appViewModel.selectedPharmacyFilter.collectAsState()

    val context = LocalContext.current
    val telemetry by trackingViewModel.telemetry.collectAsState()
    val pushNotification by trackingViewModel.pushNotification.collectAsState()

    // Auto-resume live tracking whenever an active backend order is restored after reinstall/login
    LaunchedEffect(hasActiveOrder, activeOrderId) {
        val uuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        if (hasActiveOrder && uuidRegex.matches(activeOrderId.trim()) && !trackingViewModel.isTrackingActive()) {
            trackingViewModel.startTracking(activeOrderId)
        }
    }

    // Single clean system notification per order milestone (prevents duplicate banner + system popup stacking)
    LaunchedEffect(pushNotification?.id) {
        pushNotification?.let {
            com.quickmeds24.app.utils.NotificationHelper.showSystemNotification(context, it)
            trackingViewModel.dismissPushNotification()
        }
    }

    // Handle Android system back button naturally across all screen flows (identical to in-app back)
    BackHandler(enabled = true) {
        appViewModel.handleBackPressed()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when (currentScreen) {
            "splash" -> SplashScreen(
                onGetStarted = { appViewModel.onSplashContinue() }
            )

            "get_started" -> GetStartedScreen(
                initialEmail = userEmail,
                initialFullName = regFullName,
                initialPhone = userPhone,
                initialMode = authMode,
                verifiedPhoneE164 = verifiedPhoneE164,
                isSendingOtp = isSendingOtp,
                authError = authError,
                onPhoneVerified = { e164Phone, idToken ->
                    appViewModel.setVerifiedRegisterPhone(e164Phone, idToken)
                },
                onClearVerifiedPhone = {
                    appViewModel.clearVerifiedRegisterPhone()
                },
                onSendEmailOtp = { email, mode, fullName, phone ->
                    appViewModel.sendEmailOtp(
                        email = email,
                        mode = mode,
                        fullName = fullName,
                        phone = phone,
                        isResend = false
                    )
                },
                onClearError = { appViewModel.clearAuthError() }
            )

            "otp" -> OtpScreen(
                emailAddress = userEmail,
                isVerifying = isVerifyingOtp,
                authError = authError,
                onVerifyOtp = { code -> appViewModel.verifyEmailOtp(code) },
                onResendOtp = {
                    if (userEmail.isNotBlank()) {
                        appViewModel.sendEmailOtp(
                            email = userEmail,
                            mode = authMode,
                            fullName = regFullName.takeIf { it.isNotBlank() },
                            phone = userPhone.takeIf { it.isNotBlank() },
                            isResend = true
                        )
                    }
                },
                onClearError = { appViewModel.clearAuthError() },
                onBack = { appViewModel.handleBackPressed() }
            )

            "location" -> LocationScreen(
                selectedLocation = selectedLocation,
                currentGpsLocation = currentGpsLocation,
                isFetchingCurrentLocation = isFetchingCurrentLocation,
                locationError = locationError,
                placesPredictions = placesPredictions,
                isSearchingPlaces = isSearchingPlaces,
                isResolvingPlace = isResolvingPlace,
                placeSearchError = placeSearchError,
                onRequestCurrentLocation = { appViewModel.fetchCurrentLocation() },
                onSearchPlaces = { appViewModel.searchLocationPlaces(it) },
                onSelectPlacePrediction = { prediction ->
                    appViewModel.selectPlacePrediction(prediction)
                },
                onSelectCurrentLocation = { appViewModel.setSelectedLocation(it) },
                onConfirmLocation = { appViewModel.navigateTo("home") },
                onBack = { appViewModel.handleBackPressed() }
            )

            "home" -> HomeScreen(
                selectedLocation = selectedLocation,
                cartCount = cartItems.sumOf { it.quantity },
                cartItems = cartItems,
                pharmacies = pharmacies,
                deliveredOrders = deliveredOrders,
                isRefreshing = isRefreshing,
                onRefresh = { appViewModel.refreshData() },
                hasActiveOrder = hasActiveOrder,
                activeOrderId = activeOrderId,
                telemetry = telemetry,
                onTrackLiveClick = {
                    if (telemetry?.shiprocketShipmentId == null) {
                        appViewModel.navigateTo("order_placed")
                    } else {
                        trackingViewModel.startTracking(activeOrderId)
                        appViewModel.navigateTo("tracking")
                    }
                },
                onOrderCompleted = {
                    trackingViewModel.stopTracking()
                    appViewModel.completeOrderAndArchive()
                },
                onSearchClick = { appViewModel.navigateTo("search") },
                onLocationClick = { appViewModel.navigateTo("location") },
                onCartClick = { appViewModel.navigateTo("cart") },
                onPharmacyClick = { pharmacy ->
                    appViewModel.selectPharmacy(pharmacy)
                },
                emptyServiceMessage = pharmacyStatusMessage,
                userPhone = userPhone,
                onLogout = { appViewModel.logout() }
            )

            "search" -> SearchScreen(
                query = searchQuery,
                onQueryChange = { appViewModel.setSearchQuery(it) },
                searchResults = searchResults,
                cartItems = cartItems,
                selectedPharmacy = selectedPharmacyFilter,
                onClearPharmacyFilter = { appViewModel.clearPharmacyFilter() },
                isSearching = isSearching,
                hasMore = hasMorePages,
                isRefreshing = isRefreshing,
                onRefresh = { appViewModel.refreshData() },
                onLoadMore = { appViewModel.loadNextPage() },
                onMedicineClick = { appViewModel.selectMedicineForDetail(it) },
                onAddToCart = { med, pharm -> appViewModel.addToCart(med, pharm) },
                onUpdateQuantity = { id, delta -> appViewModel.updateCartQuantity(id, delta) },
                onViewCart = { appViewModel.navigateTo("cart") },
                onBack = { appViewModel.handleBackPressed() },
                emptyServiceMessage = searchStatusMessage
            )

            "detail" -> {
                selectedMedicineResult?.let { result ->
                    MedicineDetailScreen(
                        medicine = result.medicine,
                        pharmacy = result.pharmacy,
                        cartCount = cartItems.sumOf { it.quantity },
                        onAddToCart = { med, pharm, qty ->
                            appViewModel.addToCart(med, pharm, qty)
                        },
                        onCartClick = { appViewModel.navigateTo("cart") },
                        onBack = { appViewModel.handleBackPressed() }
                    )
                } ?: run {
                    appViewModel.navigateTo("search")
                }
            }

            "cart" -> CartScreen(
                cartItems = cartItems,
                targetedPharmacy = targetedPharmacy,
                selectedPaymentMethod = selectedPaymentMethod,
                orderId = activeOrderId,
                isProcessingOrder = isProcessingOrder,
                orderError = orderError,
                onPaymentMethodSelected = { appViewModel.selectPaymentMethod(it) },
                onUpdateQuantity = { id, delta -> appViewModel.updateCartQuantity(id, delta) },
                onCreateBackendOrder = { onCreated, onError ->
                    appViewModel.createBackendOrder(onCreated, onError)
                },
                onConfirmBackendPayment = { order, txnRef, gatewayStatus ->
                    appViewModel.confirmBackendPaymentAndStartRider(
                        order = order,
                        upiTxnRef = txnRef,
                        gatewayStatus = gatewayStatus,
                        onDispatched = { dispatchedOrderId ->
                            trackingViewModel.startTracking(dispatchedOrderId, forceReset = true)
                        },
                        onError = { /* displayed via orderError banner */ }
                    )
                },
                onClearError = { appViewModel.clearOrderError() },
                onBack = { appViewModel.handleBackPressed() }
            )

            "order_placed" -> OrderPlacedScreen(
                orderId = activeOrderId,
                candidatePharmacies = candidatePharmacies,
                onTrackLiveOrder = {
                    trackingViewModel.startTracking(activeOrderId)
                    appViewModel.navigateTo("tracking")
                },
                onBack = { appViewModel.handleBackPressed() }
            )

            "tracking" -> LiveTrackingScreen(
                telemetry = telemetry,
                destinationArea = selectedLocation.area,
                onMapClick = { trackingViewModel.onMapClicked(activeOrderId) },
                onRefreshClick = { trackingViewModel.onMapClicked(activeOrderId) },
                onResetSimulation = { trackingViewModel.resetSimulation(activeOrderId) },
                onOrderCompleted = {
                    trackingViewModel.stopTracking()
                    appViewModel.completeOrderAndArchive()
                },
                onBack = { appViewModel.handleBackPressed() }
            )

            else -> HomeScreen(
                selectedLocation = selectedLocation,
                cartCount = cartItems.sumOf { it.quantity },
                cartItems = cartItems,
                pharmacies = pharmacies,
                deliveredOrders = deliveredOrders,
                isRefreshing = isRefreshing,
                onRefresh = { appViewModel.refreshData() },
                hasActiveOrder = hasActiveOrder,
                activeOrderId = activeOrderId,
                telemetry = telemetry,
                onTrackLiveClick = {
                    if (telemetry?.shiprocketShipmentId == null) {
                        appViewModel.navigateTo("order_placed")
                    } else {
                        trackingViewModel.startTracking(activeOrderId)
                        appViewModel.navigateTo("tracking")
                    }
                },
                onOrderCompleted = {
                    trackingViewModel.stopTracking()
                    appViewModel.completeOrderAndArchive()
                },
                onSearchClick = { appViewModel.navigateTo("search") },
                onLocationClick = { appViewModel.navigateTo("location") },
                onCartClick = { appViewModel.navigateTo("cart") },
                onPharmacyClick = { pharmacy ->
                    appViewModel.selectPharmacy(pharmacy)
                }
            )
        }

        // Real Blinkit-style delivery confirmation popup
        if (showBlinkitConfirmation) {
            BlinkitConfirmationDialog(
                orderId = activeOrderId,
                store = targetedPharmacy,
                itemsCount = cartItems.sumOf { it.quantity },
                totalAmount = cartItems.fold(0.0) { acc, item -> acc + (item.medicine.price * item.quantity) } + appViewModel.riderPay,
                paymentMethod = selectedPaymentMethod.displayName,
                onConfirm = {
                    val newId = appViewModel.confirmOrderAndTrack()
                    trackingViewModel.startTracking(newId, forceReset = true)
                },
                onDismiss = { appViewModel.dismissBlinkitModal() }
            )
        }

        // Heads-Up In-App Push Notification Banner (Order Picked, Driver Arrived)
        PushNotificationBanner(
            notification = pushNotification,
            onDismiss = { trackingViewModel.dismissPushNotification() },
            onClickTrack = {
                trackingViewModel.dismissPushNotification()
                trackingViewModel.startTracking(activeOrderId)
                appViewModel.navigateTo("tracking")
            }
        )
    }
}
