package com.quickmeds24.app.data.repository

import android.util.Log
import com.quickmeds24.app.data.api.ApiClient
import com.quickmeds24.app.data.api.OrderTrackingResponseDto
import com.quickmeds24.app.data.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * RiderTrackingRepository
 * - For real backend order UUIDs: polls GET /api/v1/orders/{orderId}/tracking (backed by
 *   Shiprocket Hyperlocal v2 + BullMQ repeatable polling on Redis + PostGIS rider_snapshots).
 * - For legacy offline order IDs (e.g. QM-8847): keeps local simulation fallback.
 */
class RiderTrackingRepository(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _telemetryFlow = MutableStateFlow<TrackingTelemetry?>(null)
    val telemetryFlow: StateFlow<TrackingTelemetry?> = _telemetryFlow.asStateFlow()

    private val _pushNotificationFlow = MutableStateFlow<InAppPushNotification?>(null)
    val pushNotificationFlow: StateFlow<InAppPushNotification?> = _pushNotificationFlow.asStateFlow()

    private var activeJob: Job? = null
    private var activeOrderId: String = ""
    private var isTrackingActive: Boolean = false
    private var isUserOnScreen: Boolean = true
    private var customBackgroundIntervalSec: Long = 10L
    private var currentWaypointIndex: Int = 0

    private var hasPushedAccepted = false
    private var hasPushedAssigned = false
    private var hasPushedPickedUp = false
    private var hasPushedArrived = false
    private var hasPushedDelivered = false
    private val emittedMilestoneKeys = mutableSetOf<String>()

    private val uuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    fun isTrackingActive(): Boolean = isTrackingActive

    private fun isBackendOrderId(orderId: String): Boolean = uuidRegex.matches(orderId.trim())

    // Offline fallback simulation waypoints (used only for non-UUID legacy order IDs)
    private val waypoints = listOf(
        Waypoint(28.4830, 77.5190, TrackingStatus.RIDER_ASSIGNED, "Rider Rohit assigned in Alpha 2. Heading to store", 1, 12, 2.4, 30, false),
        Waypoint(28.4812, 77.5174, TrackingStatus.HEADING_TO_PHARMACY, "Crossing Alpha 2 central avenue", 1, 10, 2.0, 31, false),
        Waypoint(28.4775, 77.5145, TrackingStatus.ARRIVED_AT_PHARMACY, "Arrived at Alpha 2 Pharmacy. Collecting medicines", 1, 8, 1.5, 0, false),
        Waypoint(28.4775, 77.5145, TrackingStatus.MEDICINES_PICKED_UP, "Medicines verified & picked up! OTP: 4821", 2, 7, 1.4, 20, true),
        Waypoint(28.4755, 77.5120, TrackingStatus.ON_THE_WAY, "Crossing roundabout into Sector Alpha 1", 2, 5, 0.9, 28, true),
        Waypoint(28.4742, 77.5106, TrackingStatus.NEARBY, "Turning into residential driveway", 2, 2, 0.4, 22, true),
        Waypoint(28.4735, 77.5098, TrackingStatus.DELIVERED, "Driver Arrived! Please share Delivery OTP: 4821", 3, 0, 0.0, 0, true)
    )

    private val riderInfo = Rider(
        id = "rider-rohit-07",
        name = "Rohit Kumar",
        phone = "+91 98765 12049",
        rating = 4.9,
        vehicleNumber = "UP 16 BY 4821",
        avatarUrl = "https://images.unsplash.com/photo-1535713875002-d1d0cf377fde"
    )

    private val pharmacyInfo = TargetedPharmacy(
        id = "pharm-alpha2-wellness",
        name = "Wellness Forever Alpha 2",
        branch = "Main Sector Market, Alpha 2",
        distanceKm = 1.8,
        address = "Shop 8, Main Sector Market, Alpha 2, Greater Noida - 201310",
        coordinates = Coordinates(28.4775, 77.5145)
    )

    fun startTracking(orderId: String = "QM-8847", forceReset: Boolean = false) {
        if (orderId.isBlank()) return
        isTrackingActive = true
        val lastOrderId = _telemetryFlow.value?.orderId
        if (forceReset || lastOrderId != orderId || activeOrderId != orderId) {
            currentWaypointIndex = 0
            hasPushedAccepted = false
            hasPushedAssigned = false
            hasPushedPickedUp = false
            hasPushedArrived = false
            hasPushedDelivered = false
            _pushNotificationFlow.value = null
        }
        activeOrderId = orderId
        restartPollingCadence(orderId)
    }

    fun setScreenVisibility(isOnScreen: Boolean, orderId: String = activeOrderId) {
        this.isUserOnScreen = isOnScreen
        val target = orderId.ifBlank { activeOrderId }
        if (isTrackingActive && target.isNotBlank()) {
            restartPollingCadence(target)
        }
    }

    fun setBackgroundThrottledSeconds(seconds: Long, orderId: String = activeOrderId) {
        this.customBackgroundIntervalSec = seconds
        val target = orderId.ifBlank { activeOrderId }
        if (!isUserOnScreen && isTrackingActive && target.isNotBlank()) {
            restartPollingCadence(target)
        }
    }

    fun triggerManualRefresh(orderId: String = activeOrderId) {
        this.isUserOnScreen = true
        val target = orderId.ifBlank { activeOrderId }
        if (isTrackingActive && target.isNotBlank()) {
            restartPollingCadence(target)
        }
    }

    fun resetSimulation(orderId: String = activeOrderId) {
        val target = orderId.ifBlank { activeOrderId }
        if (!isTrackingActive || target.isBlank()) return
        currentWaypointIndex = 0
        hasPushedAssigned = false
        hasPushedPickedUp = false
        hasPushedArrived = false
        _pushNotificationFlow.value = null
        restartPollingCadence(target)
    }

    fun dismissPushNotification() {
        _pushNotificationFlow.value = null
    }

    private fun restartPollingCadence(orderId: String) {
        activeJob?.cancel()
        if (!isTrackingActive || orderId.isBlank()) return

        if (isBackendOrderId(orderId)) {
            activeJob = CoroutineScope(ioDispatcher).launch {
                while (isActive && isTrackingActive) {
                    val intervalMs = if (isUserOnScreen) 3_000L else (customBackgroundIntervalSec * 1_000L)
                    val reachedTerminal = fetchBackendTracking(orderId, intervalMs / 1000L)
                    if (reachedTerminal) {
                        Log.i("QuickMedsApi", "Tracking reached terminal state for $orderId; stopping app poll.")
                        break
                    }
                    delay(intervalMs)
                }
            }
        } else {
            activeJob = CoroutineScope(ioDispatcher).launch {
                while (isActive && isTrackingActive) {
                    val interval = if (isUserOnScreen) 1_500L else (customBackgroundIntervalSec * 1_000L)
                    emitNextLocalTelemetry(orderId, interval / 1000)
                    delay(interval)
                }
            }
        }
    }

    private suspend fun fetchBackendTracking(orderId: String, freqSec: Long): Boolean {
        return try {
            val dto = ApiClient.nearbyPharmaciesApi.getOrderTracking(orderId)
            val telemetry = mapBackendDtoToTelemetry(dto, freqSec)
            _telemetryFlow.value = telemetry

            val orderStatusUpper = dto.orderStatus.uppercase(Locale.US)
            val srStatus = dto.shipment?.statusName?.uppercase(Locale.US) ?: ""
            val riderLabel = dto.rider?.name ?: "Shiprocket rider"
            val vehicleLabel = dto.rider?.vehicleNumber?.let { " ($it)" } ?: ""

            if (orderStatusUpper != "ROUTING" && orderStatusUpper != "CANCELLED" && orderStatusUpper != "UNAVAILABLE_WITHIN_50KM" && !hasPushedAccepted) {
                hasPushedAccepted = true
                val key = "$orderId:accepted"
                if (emittedMilestoneKeys.add(key)) {
                    _pushNotificationFlow.value = InAppPushNotification(
                        id = key,
                        title = "Order Accepted! ✅",
                        message = "${dto.pharmacy.name} accepted your order and is packing it. Finding a Shiprocket rider now.",
                        type = PushType.ORDER_CONFIRMED
                    )
                }
            } else if ((srStatus == "RIDER ASSIGNED" || srStatus == "OUT FOR PICKUP") && !hasPushedAssigned && dto.rider?.name != null) {
                hasPushedAssigned = true
                val key = "$orderId:assigned"
                if (emittedMilestoneKeys.add(key)) {
                    _pushNotificationFlow.value = InAppPushNotification(
                        id = key,
                        title = "Rider Assigned! 🛵",
                        message = "$riderLabel$vehicleLabel (${dto.shipment?.courierName ?: "Quick 2W"}) is heading to ${dto.pharmacy.name}.",
                        type = PushType.ORDER_CONFIRMED
                    )
                }
            } else if ((srStatus == "PICKED UP" || srStatus == "OUT FOR DELIVERY") && !hasPushedPickedUp) {
                hasPushedPickedUp = true
                val key = "$orderId:picked"
                if (emittedMilestoneKeys.add(key)) {
                    _pushNotificationFlow.value = InAppPushNotification(
                        id = key,
                        title = "Medicines Handed to Rider! 📦",
                        message = "$riderLabel collected your medicines from ${dto.pharmacy.name}. Heading to ${dto.delivery.area} (~${dto.rider?.etaMinutes ?: 5} min).",
                        type = PushType.ORDER_PICKED
                    )
                }
            } else if (srStatus == "RIDER REACHED DROP" && !hasPushedArrived) {
                hasPushedArrived = true
                val key = "$orderId:arrived"
                if (emittedMilestoneKeys.add(key)) {
                    _pushNotificationFlow.value = InAppPushNotification(
                        id = key,
                        title = "Rider Arrived! 📍",
                        message = "$riderLabel reached ${dto.delivery.area}. Drop OTP: ${dto.shipment?.dropOtp?.takeIf { it.isNotBlank() } ?: dto.deliveryOtp}.",
                        type = PushType.DRIVER_ARRIVED
                    )
                }
            } else if (srStatus == "DELIVERED" && !hasPushedDelivered) {
                hasPushedDelivered = true
                val key = "$orderId:delivered"
                if (emittedMilestoneKeys.add(key)) {
                    _pushNotificationFlow.value = InAppPushNotification(
                        id = key,
                        title = "Order Delivered! ✅",
                        message = "$riderLabel delivered your medicines at ${dto.delivery.area}.",
                        type = PushType.DRIVER_ARRIVED
                    )
                }
            }

            srStatus == "DELIVERED" || srStatus == "CANCELED" || srStatus == "CANCELLED"
        } catch (e: Exception) {
            Log.w("QuickMedsApi", "Tracking poll failed for $orderId: ${e.message}")
            false
        }
    }

    private fun mapBackendDtoToTelemetry(dto: OrderTrackingResponseDto, freqSec: Long): TrackingTelemetry {
        val srStatus = (dto.shipment?.statusName ?: dto.orderStatus).uppercase(Locale.US)
        val stage = (dto.shipment?.stage ?: "PRE_ASSIGNMENT").uppercase(Locale.US)

        val (status, stepIndex, statusText, speedKmh, pickedUp) = when (srStatus) {
            "ROUTING" ->
                Five(TrackingStatus.ORDER_PLACED, 0, "Waiting for ${dto.pharmacy.name} to accept your order…", 0, false)
            "NEW", "SEARCHING FOR RIDER", "ACCEPTED", "PREPARING" ->
                Five(TrackingStatus.ORDER_PLACED, 0, "Accepted! Searching for nearest Shiprocket rider…", 0, false)
            "RIDER ASSIGNED" ->
                Five(TrackingStatus.RIDER_ASSIGNED, 1, "Rider assigned — heading to ${dto.pharmacy.name}", 24, false)
            "OUT FOR PICKUP" ->
                Five(TrackingStatus.HEADING_TO_PHARMACY, 1, "Heading to ${dto.pharmacy.name} for pickup", 28, false)
            "RIDER REACHED PICKUP" ->
                Five(TrackingStatus.ARRIVED_AT_PHARMACY, 1, "Rider arrived at ${dto.pharmacy.name} counter", 0, false)
            "PICKED UP" ->
                Five(TrackingStatus.MEDICINES_PICKED_UP, 2, "Medicines picked up! Starting 3 km drop", 20, true)
            "OUT FOR DELIVERY" ->
                Five(TrackingStatus.ON_THE_WAY, 2, "On the way to ${dto.delivery.area}", 30, true)
            "RIDER REACHED DROP" ->
                Five(TrackingStatus.NEARBY, 2, "Rider arrived at ${dto.delivery.area} gate", 0, true)
            "DELIVERED", "COMPLETED" ->
                Five(TrackingStatus.DELIVERED, 3, "Delivered at ${dto.delivery.area}!", 0, true)
            else ->
                Five(TrackingStatus.RIDER_ASSIGNED, 1, srStatus, 20, stage == "LAST_MILE" || stage == "TERMINAL")
        }

        val riderLat = dto.rider?.lat ?: dto.pharmacy.lat
        val riderLng = dto.rider?.lng ?: dto.pharmacy.lng
        val routeStart = Coordinates(dto.pharmacy.lat - 0.0065, dto.pharmacy.lng + 0.0085)
        val pharmacyCoord = Coordinates(dto.pharmacy.lat, dto.pharmacy.lng)
        val dropCoord = Coordinates(dto.delivery.lat, dto.delivery.lng)
        val routeCoords = buildSmoothRoute(routeStart, pharmacyCoord, dropCoord)

        val timeNow = SimpleDateFormat("hh:mm a", Locale.US).format(Date())

        return TrackingTelemetry(
            orderId = dto.orderId,
            status = status,
            statusText = statusText,
            statusStepIndex = stepIndex,
            rider = Rider(
                id = "sr-${dto.shipment?.shiprocketShipmentId ?: 0}",
                name = dto.rider?.name ?: "Assigning Rider…",
                phone = dto.rider?.phone ?: "—",
                rating = 4.9,
                vehicleNumber = dto.rider?.vehicleNumber ?: (dto.shipment?.courierName ?: "Quick 2W"),
                avatarUrl = "https://images.unsplash.com/photo-1535713875002-d1d0cf377fde"
            ),
            targetedPharmacy = TargetedPharmacy(
                id = dto.pharmacy.id,
                name = dto.pharmacy.name,
                branch = dto.delivery.area,
                distanceKm = dto.shipment?.serviceabilityDistanceKm ?: 3.0,
                address = dto.pharmacy.address,
                coordinates = pharmacyCoord
            ),
            currentLocation = Coordinates(riderLat, riderLng),
            routeCoordinates = routeCoords,
            isMedicinePickedUp = pickedUp,
            pickedUpTime = if (pickedUp) timeNow else null,
            deliveryOtp = dto.shipment?.dropOtp ?: dto.deliveryOtp,
            etaMinutes = dto.rider?.etaMinutes ?: 0,
            distanceRemainingKm = dto.rider?.distanceRemainingKm ?: 0.0,
            lastUpdatedTimestamp = System.currentTimeMillis(),
            updateFrequencySeconds = freqSec.toInt(),
            isContinuousActive = isUserOnScreen,
            speedKmh = speedKmh,
            totalSecondsRemaining = (dto.rider?.etaMinutes ?: 0) * 60,
            orderCode = dto.orderCode,
            trackingMode = dto.mode,
            shiprocketOrderId = dto.shipment?.shiprocketOrderId,
            shiprocketShipmentId = dto.shipment?.shiprocketShipmentId,
            awbCode = dto.shipment?.awbCode,
            courierName = dto.shipment?.courierName,
            shiprocketStatusName = dto.shipment?.statusName,
            shiprocketStage = dto.shipment?.stage,
            pickupOtp = dto.shipment?.pickupOtp,
            pollCount = dto.shipment?.pollCount,
            deliveryArea = dto.delivery.area
        )
    }

    private fun buildSmoothRoute(
        start: Coordinates,
        pharmacy: Coordinates,
        drop: Coordinates
    ): List<Coordinates> {
        val points = mutableListOf<Coordinates>()
        for (i in 0..8) {
            val t = i / 8.0
            points.add(
                Coordinates(
                    start.latitude + (pharmacy.latitude - start.latitude) * t,
                    start.longitude + (pharmacy.longitude - start.longitude) * t
                )
            )
        }
        for (i in 1..12) {
            val t = i / 12.0
            points.add(
                Coordinates(
                    pharmacy.latitude + (drop.latitude - pharmacy.latitude) * t,
                    pharmacy.longitude + (drop.longitude - pharmacy.longitude) * t
                )
            )
        }
        return points
    }

    private fun emitNextLocalTelemetry(orderId: String, currentFreqSec: Long) {
        val wp = waypoints[currentWaypointIndex]
        val allCoordinates = waypoints.map { Coordinates(it.lat, it.lng) }

        if (wp.pickedUp && !hasPushedPickedUp && currentWaypointIndex >= 3) {
            hasPushedPickedUp = true
            _pushNotificationFlow.value = InAppPushNotification(
                id = "push-picked-${System.currentTimeMillis()}",
                title = "Order Picked Up! 🛵",
                message = "Rider collected your medicines from Wellness Forever Alpha 2.",
                type = PushType.ORDER_PICKED
            )
        } else if (wp.status == TrackingStatus.DELIVERED && !hasPushedArrived) {
            hasPushedArrived = true
            _pushNotificationFlow.value = InAppPushNotification(
                id = "push-arrived-${System.currentTimeMillis()}",
                title = "Driver Arrived! 📍",
                message = "Rider arrived outside Alpha 1. Please share Delivery OTP: 4821.",
                type = PushType.DRIVER_ARRIVED
            )
        }

        _telemetryFlow.value = TrackingTelemetry(
            orderId = orderId,
            status = wp.status,
            statusText = wp.statusText,
            statusStepIndex = wp.step,
            rider = riderInfo,
            targetedPharmacy = pharmacyInfo,
            currentLocation = Coordinates(wp.lat, wp.lng),
            routeCoordinates = allCoordinates,
            isMedicinePickedUp = wp.pickedUp,
            pickedUpTime = if (wp.pickedUp) "11:28 AM" else null,
            deliveryOtp = "4821",
            etaMinutes = wp.eta,
            distanceRemainingKm = wp.dist,
            lastUpdatedTimestamp = System.currentTimeMillis(),
            updateFrequencySeconds = currentFreqSec.toInt(),
            isContinuousActive = isUserOnScreen,
            speedKmh = wp.speedKmh,
            totalSecondsRemaining = wp.eta * 60
        )

        if (currentWaypointIndex < waypoints.size - 1) {
            currentWaypointIndex++
        }
    }

    fun stopTracking() {
        isTrackingActive = false
        activeJob?.cancel()
        activeJob = null
        _telemetryFlow.value = null
        _pushNotificationFlow.value = null
    }

    private data class Five(
        val status: TrackingStatus,
        val step: Int,
        val text: String,
        val speed: Int,
        val pickedUp: Boolean
    )

    private data class Waypoint(
        val lat: Double,
        val lng: Double,
        val status: TrackingStatus,
        val statusText: String,
        val step: Int,
        val eta: Int,
        val dist: Double,
        val speedKmh: Int,
        val pickedUp: Boolean
    )
}
