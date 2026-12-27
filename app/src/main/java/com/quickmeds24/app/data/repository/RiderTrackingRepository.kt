package com.quickmeds24.app.data.repository

import android.util.Log
import com.quickmeds24.app.data.api.ApiClient
import com.quickmeds24.app.data.api.OrderTrackingResponseDto
import com.quickmeds24.app.data.api.RiderSocketEvent
import com.quickmeds24.app.data.api.RiderWebSocketClient
import com.quickmeds24.app.data.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.*

/**
 * Pure WebSocket-driven live tracking repository (zero continuous HTTP polling!).
 * - On open: fetches ONE initial GET /api/v1/orders/{orderId}/tracking snapshot
 * - Connects Socket.IO to room `order:{orderId}` and stays idle until Shiprocket pushes `rider.updated`
 * - On reconnect: performs ONE catch-up GET so nothing is missed
 * - On manual refresh: performs ONE GET
 */
class RiderTrackingRepository(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val stateMutex = Mutex()
    private val trackingGeneration = AtomicLong(0L)
    private val wsClient = RiderWebSocketClient()

    private val _telemetryFlow = MutableStateFlow<TrackingTelemetry?>(null)
    val telemetryFlow: StateFlow<TrackingTelemetry?> = _telemetryFlow.asStateFlow()

    private val _pushNotificationFlow = MutableStateFlow<InAppPushNotification?>(null)
    val pushNotificationFlow: StateFlow<InAppPushNotification?> = _pushNotificationFlow.asStateFlow()

    private var simJob: Job? = null
    @Volatile private var activeOrderId: String = ""
    @Volatile private var isTrackingActive: Boolean = false
    @Volatile private var isUserOnScreen: Boolean = true
    @Volatile private var lastDropCoord: Coordinates? = null

    private var hasPushedAccepted = false
    private var hasPushedAssigned = false
    private var hasPushedPickedUp = false
    private var hasPushedArrived = false
    private var hasPushedDelivered = false
    private val emittedMilestoneKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val uuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    fun isTrackingActive(): Boolean = isTrackingActive

    private fun isBackendOrderId(orderId: String): Boolean = uuidRegex.matches(orderId.trim())

    fun startTracking(orderId: String = "QM-8847", forceReset: Boolean = false) {
        if (orderId.isBlank()) return
        scope.launch {
            stateMutex.withLock {
                val isSameOrder = activeOrderId == orderId && _telemetryFlow.value?.orderId == orderId
                isTrackingActive = true
                isUserOnScreen = true
                if (forceReset || !isSameOrder) {
                    hasPushedAccepted = false
                    hasPushedAssigned = false
                    hasPushedPickedUp = false
                    hasPushedArrived = false
                    hasPushedDelivered = false
                    _pushNotificationFlow.value = null
                    lastDropCoord = null
                    if (forceReset) _telemetryFlow.value = null
                }
                activeOrderId = orderId

                if (!forceReset && isSameOrder && isBackendOrderId(orderId)) {
                    // Already subscribed to this order's WebSocket; just sync once if requested
                    return@withLock
                }

                simJob?.cancel()
                simJob = null
                wsClient.disconnect()
                val gen = trackingGeneration.incrementAndGet()

                if (isBackendOrderId(orderId)) {
                    // 1. One initial HTTP GET to paint current state immediately
                    fetchBackendTrackingOnce(orderId, gen)
                    // 2. Open WebSocket to receive Shiprocket updates ONLY when pushed
                    wsClient.connect(
                        orderId = orderId,
                        onRiderUpdated = { event ->
                            scope.launch {
                                if (!isTrackingActive || trackingGeneration.get() != gen) return@launch
                                applySocketEvent(orderId, event)
                            }
                        },
                        onReconnected = {
                            scope.launch {
                                if (!isTrackingActive || trackingGeneration.get() != gen) return@launch
                                fetchBackendTrackingOnce(orderId, gen)
                            }
                        }
                    )
                }
            }
        }
    }

    fun setScreenVisibility(isOnScreen: Boolean, orderId: String = activeOrderId) {
        isUserOnScreen = isOnScreen
    }

    fun setBackgroundThrottledSeconds(seconds: Long, orderId: String = activeOrderId) {
        // No-op: pure WebSocket push uses zero polling intervals
    }

    fun triggerManualRefresh(orderId: String = activeOrderId) {
        scope.launch {
            val target = orderId.ifBlank { activeOrderId }
            if (target.isBlank() || !isBackendOrderId(target)) return@launch
            val gen = trackingGeneration.get()
            fetchBackendTrackingOnce(target, gen)
        }
    }

    fun resetSimulation(orderId: String = activeOrderId) {
        triggerManualRefresh(orderId)
    }

    fun dismissPushNotification() {
        _pushNotificationFlow.value = null
    }

    private suspend fun fetchBackendTrackingOnce(orderId: String, gen: Long) {
        try {
            val dto = ApiClient.nearbyPharmaciesApi.getOrderTracking(orderId)
            if (!isTrackingActive || trackingGeneration.get() != gen) return
            val telemetry = mapBackendDtoToTelemetry(dto)
            _telemetryFlow.value = telemetry

            maybeEmitMilestone(
                orderId = orderId,
                orderStatusUpper = dto.orderStatus.uppercase(Locale.US),
                srStatus = dto.shipment?.statusName?.uppercase(Locale.US) ?: "",
                pharmacyName = dto.pharmacy.name,
                riderLabel = dto.rider?.name,
                vehicleNumber = dto.rider?.vehicleNumber,
                courierName = dto.shipment?.courierName,
                deliveryArea = dto.delivery.area,
                dropOtp = dto.shipment?.dropOtp?.takeIf { it.isNotBlank() } ?: dto.deliveryOtp,
                etaMinutes = dto.rider?.etaMinutes ?: 0
            )
            val srStatus = dto.shipment?.statusName?.uppercase(Locale.US) ?: ""
            if (srStatus == "DELIVERED" || srStatus == "CANCELED" || srStatus == "CANCELLED") {
                wsClient.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("QuickMedsApi", "Tracking sync failed for $orderId: ${e.message}")
        }
    }

    private fun applySocketEvent(orderId: String, event: RiderSocketEvent) {
        val prev = _telemetryFlow.value ?: return
        if (prev.orderId != orderId) return

        val rawStatus = (event.statusName ?: prev.shiprocketStatusName ?: "NEW").uppercase(Locale.US)
        val stage = (event.stage ?: prev.shiprocketStage ?: "PRE_ASSIGNMENT").uppercase(Locale.US)
        val mapped = classifyStatus(rawStatus, stage, prev.targetedPharmacy.name, prev.deliveryArea ?: "you")

        val validLat = event.lat?.takeIf { it.isFinite() && it in -85.0..85.0 && !(it == 0.0 && (event.lng ?: 0.0) == 0.0) }
        val validLng = event.lng?.takeIf { it.isFinite() && it in -180.0..180.0 && !(it == 0.0 && (event.lat ?: 0.0) == 0.0) }
        val newCoord = if (validLat != null && validLng != null) {
            Coordinates(validLat, validLng)
        } else {
            prev.currentLocation
        }

        val targetCoord = if (mapped.pickedUp) (lastDropCoord ?: prev.routeCoordinates.lastOrNull()) else prev.targetedPharmacy.coordinates
        val distKm = if (targetCoord != null) {
            haversineKm(newCoord.latitude, newCoord.longitude, targetCoord.latitude, targetCoord.longitude)
        } else prev.distanceRemainingKm
        val etaMin = if (mapped.status == TrackingStatus.DELIVERED) 0 else max(1, ceil(distKm * 3.5).toInt())

        val timeNow = SimpleDateFormat("hh:mm:ss a", Locale.US).format(Date())
        val updated = prev.copy(
            status = mapped.status,
            statusText = mapped.text,
            statusStepIndex = mapped.step,
            rider = prev.rider.copy(
                name = event.riderName?.takeIf { it.isNotBlank() } ?: prev.rider.name,
                phone = event.riderPhone?.takeIf { it.isNotBlank() } ?: prev.rider.phone,
                vehicleNumber = event.vehicleNumber?.takeIf { it.isNotBlank() } ?: prev.rider.vehicleNumber
            ),
            currentLocation = newCoord,
            isMedicinePickedUp = mapped.pickedUp,
            pickedUpTime = prev.pickedUpTime ?: if (mapped.pickedUp) timeNow else null,
            deliveryOtp = event.dropOtp?.takeIf { it.isNotBlank() } ?: prev.deliveryOtp,
            pickupOtp = event.pickupOtp?.takeIf { it.isNotBlank() } ?: prev.pickupOtp,
            courierName = event.courierName?.takeIf { it.isNotBlank() } ?: prev.courierName,
            shiprocketStatusName = rawStatus,
            shiprocketStage = stage,
            distanceRemainingKm = distKm,
            etaMinutes = etaMin,
            speedKmh = mapped.speed,
            lastUpdatedTimestamp = System.currentTimeMillis(),
            pollCount = (prev.pollCount ?: 0) + 1,
            trackingMode = event.mode ?: prev.trackingMode,
            isContinuousActive = true
        )
        _telemetryFlow.value = updated

        maybeEmitMilestone(
            orderId = orderId,
            orderStatusUpper = rawStatus,
            srStatus = rawStatus,
            pharmacyName = updated.targetedPharmacy.name,
            riderLabel = updated.rider.name.takeIf { it != "Assigning Rider…" },
            vehicleNumber = updated.rider.vehicleNumber,
            courierName = updated.courierName,
            deliveryArea = updated.deliveryArea ?: "your location",
            dropOtp = updated.deliveryOtp,
            etaMinutes = etaMin
        )

        if (rawStatus == "DELIVERED" || rawStatus == "CANCELED" || rawStatus == "CANCELLED") {
            wsClient.disconnect()
        }
    }

    private fun maybeEmitMilestone(
        orderId: String,
        orderStatusUpper: String,
        srStatus: String,
        pharmacyName: String,
        riderLabel: String?,
        vehicleNumber: String?,
        courierName: String?,
        deliveryArea: String,
        dropOtp: String,
        etaMinutes: Int
    ) {
        val riderName = riderLabel ?: "Shiprocket rider"
        val vehiclePart = vehicleNumber?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""

        if (orderStatusUpper != "ROUTING" && orderStatusUpper != "CANCELLED" && orderStatusUpper != "UNAVAILABLE_WITHIN_50KM" && !hasPushedAccepted) {
            hasPushedAccepted = true
            val key = "$orderId:accepted"
            if (emittedMilestoneKeys.add(key)) {
                _pushNotificationFlow.value = InAppPushNotification(
                    id = key,
                    title = "Order Accepted!",
                    message = "$pharmacyName accepted your order. Finding a rider now.",
                    type = PushType.ORDER_CONFIRMED
                )
            }
        } else if ((srStatus == "RIDER ASSIGNED" || srStatus == "OUT FOR PICKUP") && !hasPushedAssigned && riderLabel != null) {
            hasPushedAssigned = true
            val key = "$orderId:assigned"
            if (emittedMilestoneKeys.add(key)) {
                _pushNotificationFlow.value = InAppPushNotification(
                    id = key,
                    title = "Rider Assigned!",
                    message = "$riderName$vehiclePart (${courierName ?: "Quick 2W"}) is heading to $pharmacyName.",
                    type = PushType.ORDER_CONFIRMED
                )
            }
        } else if ((srStatus == "PICKED UP" || srStatus == "OUT FOR DELIVERY") && !hasPushedPickedUp) {
            hasPushedPickedUp = true
            val key = "$orderId:picked"
            if (emittedMilestoneKeys.add(key)) {
                _pushNotificationFlow.value = InAppPushNotification(
                    id = key,
                    title = "Medicines Picked Up!",
                    message = "$riderName collected your medicines from $pharmacyName (~$etaMinutes min).",
                    type = PushType.ORDER_PICKED
                )
            }
        } else if (srStatus == "RIDER REACHED DROP" && !hasPushedArrived) {
            hasPushedArrived = true
            val key = "$orderId:arrived"
            if (emittedMilestoneKeys.add(key)) {
                _pushNotificationFlow.value = InAppPushNotification(
                    id = key,
                    title = "Rider Arrived!",
                    message = "$riderName reached $deliveryArea. Drop OTP: $dropOtp.",
                    type = PushType.DRIVER_ARRIVED
                )
            }
        } else if (srStatus == "DELIVERED" && !hasPushedDelivered) {
            hasPushedDelivered = true
            val key = "$orderId:delivered"
            if (emittedMilestoneKeys.add(key)) {
                _pushNotificationFlow.value = InAppPushNotification(
                    id = key,
                    title = "Order Delivered!",
                    message = "$riderName delivered your medicines at $deliveryArea.",
                    type = PushType.DRIVER_ARRIVED
                )
            }
        }
    }

    private fun safeCoord(lat: Double?, lng: Double?, fallbackLat: Double, fallbackLng: Double): Coordinates {
        val la = if (lat != null && lat.isFinite() && lat in -85.0..85.0 && !(lat == 0.0 && lng == 0.0)) lat else fallbackLat
        val ln = if (lng != null && lng.isFinite() && lng in -180.0..180.0 && !(lat == 0.0 && lng == 0.0)) lng else fallbackLng
        return Coordinates(la, ln)
    }

    private fun classifyStatus(srStatus: String, stage: String, pharmacyName: String, deliveryArea: String): Five = when (srStatus) {
        "ROUTING" -> Five(TrackingStatus.ORDER_PLACED, 0, "Waiting for $pharmacyName to accept your order…", 0, false)
        "NEW", "SEARCHING FOR RIDER", "ACCEPTED", "PREPARING" -> Five(TrackingStatus.ORDER_PLACED, 0, "Accepted! Searching for nearest Shiprocket rider…", 0, false)
        "RIDER ASSIGNED" -> Five(TrackingStatus.RIDER_ASSIGNED, 1, "Rider assigned — heading to $pharmacyName", 24, false)
        "OUT FOR PICKUP" -> Five(TrackingStatus.HEADING_TO_PHARMACY, 1, "Heading to $pharmacyName for pickup", 28, false)
        "RIDER REACHED PICKUP", "RIDER REACHED AT PICKUP" -> Five(TrackingStatus.ARRIVED_AT_PHARMACY, 1, "Rider arrived at $pharmacyName counter", 0, false)
        "PICKED UP" -> Five(TrackingStatus.MEDICINES_PICKED_UP, 2, "Medicines picked up! Heading to you", 20, true)
        "OUT FOR DELIVERY" -> Five(TrackingStatus.ON_THE_WAY, 2, "On the way to $deliveryArea", 30, true)
        "RIDER REACHED DROP", "RIDER REACHED AT DROP" -> Five(TrackingStatus.NEARBY, 2, "Rider arrived at $deliveryArea gate", 0, true)
        "DELIVERED", "COMPLETED" -> Five(TrackingStatus.DELIVERED, 3, "Delivered at $deliveryArea!", 0, true)
        else -> Five(TrackingStatus.RIDER_ASSIGNED, 1, srStatus, 20, stage == "LAST_MILE" || stage == "TERMINAL")
    }

    private fun mapBackendDtoToTelemetry(dto: OrderTrackingResponseDto): TrackingTelemetry {
        val srStatus = (dto.shipment?.statusName ?: dto.orderStatus).uppercase(Locale.US)
        val stage = (dto.shipment?.stage ?: "PRE_ASSIGNMENT").uppercase(Locale.US)
        val mapped = classifyStatus(srStatus, stage, dto.pharmacy.name, dto.delivery.area)

        val pharmacyCoord = safeCoord(dto.pharmacy.lat, dto.pharmacy.lng, 28.4731, 77.5100)
        val dropCoord = safeCoord(dto.delivery.lat, dto.delivery.lng, pharmacyCoord.latitude - 0.004, pharmacyCoord.longitude - 0.004)
        val riderCoord = safeCoord(dto.rider?.lat, dto.rider?.lng, pharmacyCoord.latitude, pharmacyCoord.longitude)
        lastDropCoord = dropCoord

        val timeNow = SimpleDateFormat("hh:mm:ss a", Locale.US).format(Date())

        return TrackingTelemetry(
            orderId = dto.orderId,
            status = mapped.status,
            statusText = mapped.text,
            statusStepIndex = mapped.step,
            rider = Rider(
                id = "sr-${dto.shipment?.shiprocketShipmentId ?: 0}",
                name = dto.rider?.name ?: "Assigning Rider…",
                phone = dto.rider?.phone ?: "—",
                rating = 4.9,
                vehicleNumber = dto.rider?.vehicleNumber ?: (dto.shipment?.courierName ?: "Quick 2W"),
                avatarUrl = ""
            ),
            targetedPharmacy = TargetedPharmacy(
                id = dto.pharmacy.id,
                name = dto.pharmacy.name,
                branch = dto.delivery.area,
                distanceKm = dto.shipment?.serviceabilityDistanceKm ?: 3.0,
                address = dto.pharmacy.address,
                coordinates = pharmacyCoord
            ),
            currentLocation = riderCoord,
            routeCoordinates = listOf(pharmacyCoord, dropCoord),
            isMedicinePickedUp = mapped.pickedUp,
            pickedUpTime = if (mapped.pickedUp) timeNow else null,
            deliveryOtp = dto.shipment?.dropOtp?.takeIf { it.isNotBlank() } ?: dto.deliveryOtp,
            etaMinutes = dto.rider?.etaMinutes ?: 0,
            distanceRemainingKm = dto.rider?.distanceRemainingKm ?: 0.0,
            lastUpdatedTimestamp = System.currentTimeMillis(),
            updateFrequencySeconds = 0,
            isContinuousActive = true,
            speedKmh = mapped.speed,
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

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return ((2 * r * asin(sqrt(a))) * 100.0).roundToInt() / 100.0
    }

    fun stopTracking() {
        trackingGeneration.incrementAndGet()
        isTrackingActive = false
        simJob?.cancel()
        simJob = null
        wsClient.disconnect()
        activeOrderId = ""
        _telemetryFlow.value = null
        _pushNotificationFlow.value = null
    }

    fun destroy() {
        stopTracking()
        scope.cancel()
    }

    private data class Five(
        val status: TrackingStatus,
        val step: Int,
        val text: String,
        val speed: Int,
        val pickedUp: Boolean
    )
}
