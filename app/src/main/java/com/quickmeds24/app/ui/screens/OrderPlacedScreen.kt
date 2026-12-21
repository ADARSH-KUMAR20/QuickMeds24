package com.quickmeds24.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quickmeds24.app.data.api.ApiClient
import com.quickmeds24.app.data.api.OrderTrackingResponseDto
import com.quickmeds24.app.data.model.Coordinates
import com.quickmeds24.app.data.model.Pharmacy
import com.quickmeds24.app.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

private val SEARCH_RADIUS_STEPS_KM = listOf(2, 3, 4, 5, 10, 20, 30, 40, 50)
private const val STEP_DURATION_SECONDS = 60 // 1 minute per radius ring
private const val AUTO_CANCEL_SECONDS = 600 // 10 minutes auto-cancel & full refund

enum class OrderDispatchStage {
    BROADCASTING,
    STORE_ACCEPTED,
    RIDER_ASSIGNED,
    UNAVAILABLE
}

@Composable
fun OrderPlacedScreen(
    orderId: String,
    candidatePharmacies: List<Pharmacy> = emptyList(),
    onTrackLiveOrder: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uuidRegex = remember {
        Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    }
    val isBackendOrder = remember(orderId) { uuidRegex.matches(orderId.trim()) }

    var stage by remember(orderId) { mutableStateOf(OrderDispatchStage.BROADCASTING) }
    var liveTracking by remember(orderId) { mutableStateOf<OrderTrackingResponseDto?>(null) }
    var secondsElapsed by remember(orderId) { mutableStateOf(0) }
    var hasAutoNavigated by remember(orderId) { mutableStateOf(false) }
    var showCancelDialog by remember { mutableStateOf(false) }
    var isCancelling by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    // Each step lasts exactly 60 seconds: 0-59s -> 2km, 60-119s -> 3km, 120-179s -> 4km, ...
    val radiusStepIndex = (secondsElapsed / STEP_DURATION_SECONDS)
        .coerceAtMost(SEARCH_RADIUS_STEPS_KM.lastIndex)
    val currentRadiusKm = SEARCH_RADIUS_STEPS_KM[radiusStepIndex]
    val nextRadiusKm = SEARCH_RADIUS_STEPS_KM.getOrNull(radiusStepIndex + 1)
    val secIntoStep = secondsElapsed % STEP_DURATION_SECONDS
    val secToNextRing = (STEP_DURATION_SECONDS - secIntoStep).coerceAtLeast(0)
    val stepProgress = if (nextRadiusKm != null) {
        secIntoStep.toFloat() / STEP_DURATION_SECONDS.toFloat()
    } else 1f

    val elapsedText = String.format("%02d:%02d", secondsElapsed / 60, secondsElapsed % 60)

    // Smooth 1-second clock advancing the ring every 60s and auto-cancelling after 10 min
    LaunchedEffect(orderId, stage) {
        while (stage == OrderDispatchStage.BROADCASTING) {
            delay(1000L)
            secondsElapsed++
            if (isBackendOrder && secondsElapsed >= AUTO_CANCEL_SECONDS) {
                try {
                    ApiClient.nearbyPharmaciesApi.cancelOrder(orderId)
                } catch (_: Exception) {
                }
                stage = OrderDispatchStage.UNAVAILABLE
                break
            }
        }
    }

    // Cumulative backend wave expansion: when expanding to 3km (then 4km, 5km, ..., 50km),
    // re-notifies earlier 2km PENDING pharmacies too (skipping only REJECTED stores).
    LaunchedEffect(orderId, radiusStepIndex, stage) {
        if (isBackendOrder && stage == OrderDispatchStage.BROADCASTING && radiusStepIndex > 0) {
            try {
                val res = ApiClient.nearbyPharmaciesApi.expandOrderWave(
                    orderId = orderId,
                    request = com.quickmeds24.app.data.api.ExpandWaveRequestDto(
                        radiusKm = currentRadiusKm,
                        waveNumber = radiusStepIndex + 1
                    )
                )
                liveTracking = res
            } catch (_: Exception) {
            }
        }
    }

    // Real backend polling: syncs server-authoritative 10-min countdown (survives app kill/reopen!)
    // and advances ONLY when a real pharmacy ACCEPTS.
    LaunchedEffect(orderId) {
        if (!isBackendOrder) {
            delay(6000L)
            stage = OrderDispatchStage.STORE_ACCEPTED
            delay(1800L)
            if (!hasAutoNavigated) {
                hasAutoNavigated = true
                onTrackLiveOrder()
            }
            return@LaunchedEffect
        }

        while (true) {
            try {
                val res = ApiClient.nearbyPharmaciesApi.getOrderTracking(orderId)
                liveTracking = res

                // Sync elapsed seconds directly from server PostgreSQL routing_expires_at (never resets on app kill!)
                val serverRemaining = res.autoCancelRemainingSeconds
                if (serverRemaining != null) {
                    val serverElapsed = (AUTO_CANCEL_SECONDS - serverRemaining).coerceIn(0, AUTO_CANCEL_SECONDS)
                    secondsElapsed = serverElapsed
                }

                val status = res.orderStatus.uppercase()

                if (status == "ROUTING") {
                    if (serverRemaining != null && serverRemaining <= 0) {
                        try {
                            ApiClient.nearbyPharmaciesApi.cancelOrder(orderId)
                        } catch (_: Exception) {
                        }
                        stage = OrderDispatchStage.UNAVAILABLE
                        break
                    }
                    stage = OrderDispatchStage.BROADCASTING
                } else if (
                    status == "UNAVAILABLE_WITHIN_10KM" ||
                    status == "UNAVAILABLE_WITHIN_50KM" ||
                    status == "CANCELLED"
                ) {
                    stage = OrderDispatchStage.UNAVAILABLE
                    break
                } else {
                    stage = if (res.rider?.name != null) {
                        OrderDispatchStage.RIDER_ASSIGNED
                    } else {
                        OrderDispatchStage.STORE_ACCEPTED
                    }
                    delay(1800L)
                    if (!hasAutoNavigated) {
                        hasAutoNavigated = true
                        onTrackLiveOrder()
                    }
                    break
                }
            } catch (e: retrofit2.HttpException) {
                if (e.code() == 404) {
                    stage = OrderDispatchStage.UNAVAILABLE
                    break
                }
            } catch (_: Exception) {
                // Keep radar running smoothly during transient network hiccups
            }
            delay(2500L)
        }
    }

    // Smooth multi-wave staggered radar animation
    val infiniteTransition = rememberInfiniteTransition(label = "expanding_radar")
    val wave1 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "wave1"
    )
    val wave2 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(2600, easing = FastOutSlowInEasing),
            RepeatMode.Restart,
            initialStartOffset = StartOffset(866)
        ),
        label = "wave2"
    )
    val wave3 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(2600, easing = FastOutSlowInEasing),
            RepeatMode.Restart,
            initialStartOffset = StartOffset(1733)
        ),
        label = "wave3"
    )

    // Visual outer reach expands progressively wider as radius step advances (2km -> 50km)
    val animatedReachFraction by animateFloatAsState(
        targetValue = 0.42f + (radiusStepIndex.toFloat() / SEARCH_RADIUS_STEPS_KM.lastIndex) * 0.56f,
        animationSpec = tween(900, easing = FastOutSlowInEasing),
        label = "reach"
    )
    val animatedProgress by animateFloatAsState(
        targetValue = stepProgress,
        animationSpec = tween(600, easing = LinearEasing),
        label = "step_progress"
    )
    val bannerBgColor by animateColorAsState(
        targetValue = when (stage) {
            OrderDispatchStage.BROADCASTING -> Color(0xFFEFF6FF)
            OrderDispatchStage.UNAVAILABLE -> Color(0xFFFEE2E2)
            else -> AccentGreenLight.copy(alpha = 0.75f)
        },
        label = "banner_bg"
    )

    val displayOrderCode = liveTracking?.orderCode ?: orderId
    val acceptedPharmName = liveTracking?.pharmacy?.name
        ?: candidatePharmacies.firstOrNull()?.name
        ?: "Alpha 1 Pharma"
    val dropOtp = liveTracking?.shipment?.dropOtp ?: liveTracking?.deliveryOtp ?: "—"

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.White)
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.offset(x = (-8).dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Slate800)
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Notifying Pharmacies",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = Slate900
                    )
                }

                // Live Elapsed Timer Pill
                if (stage == OrderDispatchStage.BROADCASTING) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(PrimaryBlueLight)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Timer, contentDescription = null, tint = PrimaryBlue, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = elapsedText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                            color = PrimaryBlue
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Hero Expanding Radar Card
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = bannerBgColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        when (stage) {
                            OrderDispatchStage.BROADCASTING -> PrimaryBlue.copy(alpha = 0.2f)
                            OrderDispatchStage.UNAVAILABLE -> Color(0xFFFCA5A5)
                            else -> AccentGreen.copy(alpha = 0.4f)
                        },
                        RoundedCornerShape(24.dp)
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier.size(196.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (stage == OrderDispatchStage.BROADCASTING) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val center = Offset(size.width / 2f, size.height / 2f)
                                val maxR = size.minDimension / 2f
                                val currentReachR = maxR * animatedReachFraction

                                // Soft outer coverage glow representing active search boundary
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            PrimaryBlue.copy(alpha = 0.20f),
                                            PrimaryBlue.copy(alpha = 0.05f),
                                            Color.Transparent
                                        ),
                                        center = center,
                                        radius = currentReachR
                                    ),
                                    radius = currentReachR,
                                    center = center
                                )

                                // Static dashed-feel coverage border rings for sense of scale
                                listOf(0.42f, 0.65f, 0.85f).forEach { frac ->
                                    drawCircle(
                                        color = PrimaryBlue.copy(alpha = if (frac <= animatedReachFraction) 0.22f else 0.08f),
                                        radius = maxR * frac,
                                        center = center,
                                        style = Stroke(width = 1.dp.toPx())
                                    )
                                }

                                // 3 staggered expanding notification waves sweeping outward
                                listOf(wave1, wave2, wave3).forEach { w ->
                                    val waveR = (currentReachR * (0.18f + 0.82f * w)).coerceAtLeast(10f)
                                    val alpha = (1f - w).coerceIn(0f, 1f) * 0.65f
                                    drawCircle(
                                        color = PrimaryBlue.copy(alpha = alpha),
                                        radius = waveR,
                                        center = center,
                                        style = Stroke(width = (3.5f - 2f * w).dp.toPx())
                                    )
                                }

                                // Pulsing pharmacy ping dots appearing inside active reach (RED if rejected!)
                                val reqList = liveTracking?.pharmacyRequests ?: emptyList()
                                val nodeAngles = listOf(28.0, 118.0, 205.0, 285.0, 62.0, 162.0, 248.0, 335.0)
                                nodeAngles.forEachIndexed { idx, deg ->
                                    val ringFrac = 0.30f + (idx % 4) * 0.19f
                                    if (ringFrac <= animatedReachFraction + 0.05f) {
                                        val rad = Math.toRadians(deg)
                                        val pt = Offset(
                                            x = center.x + (maxR * ringFrac * cos(rad)).toFloat(),
                                            y = center.y + (maxR * ringFrac * sin(rad)).toFloat()
                                        )
                                        val isRejectedDot = reqList.getOrNull(idx)?.status?.equals("REJECTED", ignoreCase = true) == true
                                        val dotColor = if (isRejectedDot) Color(0xFFDC2626) else AccentGreen
                                        val pingAlpha = if (idx <= radiusStepIndex + 1 || isRejectedDot) 0.9f else 0.35f
                                        drawCircle(
                                            color = dotColor.copy(alpha = pingAlpha * 0.25f),
                                            radius = (9f + 4f * wave1).dp.toPx(),
                                            center = pt
                                        )
                                        drawCircle(
                                            color = dotColor.copy(alpha = pingAlpha),
                                            radius = 4.5.dp.toPx(),
                                            center = pt
                                        )
                                    }
                                }
                            }

                            // Center beacon badge
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(PrimaryBlue)
                                    .border(3.dp, Color.White, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "${currentRadiusKm}km",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "RANGE",
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        } else if (stage == OrderDispatchStage.UNAVAILABLE) {
                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFDC2626)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(CircleShape)
                                    .background(AccentGreen),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = when (stage) {
                            OrderDispatchStage.BROADCASTING -> "Searching pharmacies within $currentRadiusKm km"
                            OrderDispatchStage.STORE_ACCEPTED -> "$acceptedPharmName Accepted!"
                            OrderDispatchStage.RIDER_ASSIGNED -> "Rider Assigned — Opening Map…"
                            OrderDispatchStage.UNAVAILABLE -> "Order Cancelled • Refund Initiated"
                        },
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Black,
                        color = Slate900,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = when (stage) {
                            OrderDispatchStage.BROADCASTING -> {
                                if (nextRadiusKm != null) {
                                    "Order #$displayOrderCode • Expanding to $nextRadiusKm km in ${secToNextRing}s"
                                } else {
                                    "Order #$displayOrderCode • Searching widest 50 km zone"
                                }
                            }
                            OrderDispatchStage.UNAVAILABLE -> "No pharmacy accepted within 10 min — full refund initiated."
                            else -> "Order #$displayOrderCode • Redirecting to live map…"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (stage == OrderDispatchStage.UNAVAILABLE) Color(0xFF991B1B) else PrimaryBlue,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp)
                    )

                    if (stage == OrderDispatchStage.BROADCASTING) {
                        Spacer(modifier = Modifier.height(12.dp))

                        // Smooth 1-minute ring progress bar
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            color = PrimaryBlue,
                            trackColor = Color.White,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        // Clear km pills: 2km -> 3km -> 4km -> 5km -> 10km -> 20km -> 30km -> 40km -> 50km
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SEARCH_RADIUS_STEPS_KM.forEachIndexed { idx, km ->
                                val isCurrent = idx == radiusStepIndex
                                val isDone = idx < radiusStepIndex
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            when {
                                                isCurrent -> PrimaryBlue
                                                isDone -> AccentGreen.copy(alpha = 0.16f)
                                                else -> Color.White
                                            }
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = when {
                                                isCurrent -> PrimaryBlue
                                                isDone -> AccentGreen.copy(alpha = 0.4f)
                                                else -> Slate200
                                            },
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "${km}km",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = when {
                                            isCurrent -> Color.White
                                            isDone -> AccentGreen
                                            else -> Slate400
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 10-Minute Auto-Cancel & Full Refund Notice
            if (stage == OrderDispatchStage.BROADCASTING || stage == OrderDispatchStage.UNAVAILABLE) {
                val cancelRemaining = (AUTO_CANCEL_SECONDS - secondsElapsed).coerceAtLeast(0)
                val cancelText = String.format("%02d:%02d", cancelRemaining / 60, cancelRemaining % 60)
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (stage == OrderDispatchStage.UNAVAILABLE) Color(0xFFFEE2E2) else Color(0xFFFFFBEB)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            if (stage == OrderDispatchStage.UNAVAILABLE) Color(0xFFFCA5A5) else Color(0xFFFCD34D),
                            RoundedCornerShape(14.dp)
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = if (stage == OrderDispatchStage.UNAVAILABLE) Color(0xFFDC2626) else Color(0xFFB45309),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = if (stage == OrderDispatchStage.UNAVAILABLE) {
                                "Your order was cancelled because no pharmacy accepted it. A full refund will be credited to your original UPI account."
                            } else {
                                "If no pharmacy accepts your order within 10 minutes, it will be automatically cancelled and a full refund will be initiated. (Auto-cancel in $cancelText)"
                            },
                            fontSize = 11.sp,
                            color = if (stage == OrderDispatchStage.UNAVAILABLE) Color(0xFF991B1B) else Color(0xFF92400E),
                            lineHeight = 16.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            // Order Summary Card
            liveTracking?.let { t ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Slate50),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Slate200, RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Order Value (Paid)", fontSize = 12.sp, color = Slate600)
                            Text("₹${"%.2f".format(t.totalAmount)}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AccentGreen)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Deliver To", fontSize = 12.sp, color = Slate600)
                            Text(t.delivery.area, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Slate900, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Drop OTP", fontSize = 12.sp, color = Slate600)
                            Text(dropOtp, fontSize = 12.sp, fontWeight = FontWeight.Black, color = PrimaryBlue)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            Text(
                text = "Pharmacy Request Status",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = Slate800,
                modifier = Modifier.padding(bottom = 10.dp)
            )

            val serverRequests = liveTracking?.pharmacyRequests ?: emptyList()

            if (serverRequests.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    serverRequests.forEach { req ->
                        val reqStatus = req.status.uppercase()
                        val isAccepted = reqStatus == "ACCEPTED"
                        val isRejected = reqStatus == "REJECTED" || reqStatus == "EXPIRED" || reqStatus == "CANCELLED"

                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = when {
                                    isAccepted -> AccentGreenLight
                                    isRejected -> Color(0xFFFEF2F2)
                                    else -> Slate50
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (isAccepted || isRejected) 1.5.dp else 1.dp,
                                    color = when {
                                        isAccepted -> AccentGreen
                                        isRejected -> Color(0xFFDC2626)
                                        else -> Slate200
                                    },
                                    shape = RoundedCornerShape(16.dp)
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                when {
                                                    isAccepted -> AccentGreen
                                                    isRejected -> Color(0xFFDC2626)
                                                    else -> PrimaryBlueLight
                                                }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = when {
                                                isAccepted -> Icons.Default.Check
                                                isRejected -> Icons.Default.Close
                                                else -> Icons.Default.Storefront
                                            },
                                            contentDescription = null,
                                            tint = if (isAccepted || isRejected) Color.White else PrimaryBlue,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = req.pharmacyName,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isRejected) Color(0xFF991B1B) else Slate900,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isRejected) {
                                                "Declined${req.rejectionReason?.let { " • $it" } ?: ""} (${req.distanceKm} km)"
                                            } else {
                                                "${req.address} (${req.distanceKm} km)"
                                            },
                                            fontSize = 10.sp,
                                            color = if (isRejected) Color(0xFFB91C1C) else Slate500,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                if (isAccepted) {
                                    Row(
                                        modifier = Modifier
                                            .background(AccentGreen, RoundedCornerShape(10.dp))
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("ACCEPTED", fontSize = 10.sp, fontWeight = FontWeight.Black, color = Color.White)
                                    }
                                } else if (isRejected) {
                                    Row(
                                        modifier = Modifier
                                            .background(Color(0xFFDC2626), RoundedCornerShape(10.dp))
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(reqStatus, fontSize = 10.sp, fontWeight = FontWeight.Black, color = Color.White)
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .background(AccentAmberLight, RoundedCornerShape(10.dp))
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(10.dp), strokeWidth = 1.5.dp, color = AccentAmber)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Notifying…", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = AccentAmber)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                val displayPharmacies = candidatePharmacies.take(3)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    displayPharmacies.forEach { pharm ->
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Slate50),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, Slate200, RoundedCornerShape(16.dp))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(PrimaryBlueLight),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Storefront, contentDescription = null, tint = PrimaryBlue, modifier = Modifier.size(20.dp))
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(pharm.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Slate900, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(pharm.address, fontSize = 10.sp, color = Slate500, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .background(AccentAmberLight, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(10.dp), strokeWidth = 1.5.dp, color = AccentAmber)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Notifying…", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = AccentAmber)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom CTAs: Track when accepted, plus Cancel option once search reaches >= 10 km!
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onTrackLiveOrder,
                enabled = stage == OrderDispatchStage.STORE_ACCEPTED || stage == OrderDispatchStage.RIDER_ASSIGNED,
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                if (stage == OrderDispatchStage.BROADCASTING) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Notifying Pharmacies ($currentRadiusKm km)…",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                } else if (stage == OrderDispatchStage.UNAVAILABLE) {
                    Text(text = "Order Cancelled • Refund Initiated", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Default.LocationOn, contentDescription = null, tint = Color.White)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Track Rider on Map ➔", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }

            if (stage == OrderDispatchStage.BROADCASTING && currentRadiusKm >= 10) {
                OutlinedButton(
                    onClick = { showCancelDialog = true },
                    enabled = !isCancelling,
                    shape = RoundedCornerShape(16.dp),
                    border = androidx.compose.foundation.BorderStroke(1.5.dp, Color(0xFFDC2626)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text(
                        text = if (isCancelling) "Cancelling…" else "Cancel Order & Request Refund",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFDC2626)
                    )
                }
            }
        }
    }

    if (showCancelDialog) {
        AlertDialog(
            onDismissRequest = { showCancelDialog = false },
            containerColor = Color.White,
            shape = RoundedCornerShape(20.dp),
            title = { Text("Cancel Order?", fontWeight = FontWeight.Bold, color = Slate900) },
            text = {
                Text(
                    "No pharmacy has accepted yet within $currentRadiusKm km. Cancel this order and initiate a full refund to your UPI account?",
                    fontSize = 13.sp,
                    color = Slate600
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelDialog = false
                        isCancelling = true
                        coroutineScope.launch {
                            try {
                                if (isBackendOrder) {
                                    ApiClient.nearbyPharmaciesApi.cancelOrder(orderId)
                                }
                            } catch (_: Exception) {
                            }
                            isCancelling = false
                            stage = OrderDispatchStage.UNAVAILABLE
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Yes, Cancel", fontWeight = FontWeight.Bold, color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelDialog = false }) {
                    Text("Keep Searching", color = PrimaryBlue, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
}
