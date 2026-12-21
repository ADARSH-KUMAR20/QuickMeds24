package com.quickmeds24.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.quickmeds24.app.data.api.CreateOrderResponseDto
import com.quickmeds24.app.data.model.CartItem
import com.quickmeds24.app.data.model.PaymentMethod
import com.quickmeds24.app.data.model.Pharmacy
import com.quickmeds24.app.theme.*
import com.quickmeds24.app.utils.UpiPaymentHelper
import java.util.Locale

@Composable
fun CartScreen(
    cartItems: List<CartItem>,
    targetedPharmacy: Pharmacy?,
    selectedPaymentMethod: PaymentMethod,
    orderId: String = "QM-8847",
    isProcessingOrder: Boolean = false,
    orderError: String? = null,
    onPaymentMethodSelected: (PaymentMethod) -> Unit,
    onUpdateQuantity: (String, Int) -> Unit,
    onCreateBackendOrder: (onCreated: (CreateOrderResponseDto) -> Unit, onError: (String) -> Unit) -> Unit,
    onConfirmBackendPayment: (
        order: CreateOrderResponseDto,
        upiTxnRef: String?,
        gatewayStatus: String
    ) -> Unit,
    onClearError: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val itemsTotal = cartItems.fold(0.0) { acc, item -> acc + (item.medicine.price * item.quantity) }
    val testPayAmount = UpiPaymentHelper.TEST_CHECKOUT_AMOUNT_INR

    var awaitingOrder by remember { mutableStateOf<CreateOrderResponseDto?>(null) }
    var showPaymentConfirmDialog by remember { mutableStateOf(false) }
    var lastUpiTxnRef by remember { mutableStateOf<String?>(null) }
    var lastUpiStatus by remember { mutableStateOf("PENDING") }
    var noUpiAppMessage by remember { mutableStateOf<String?>(null) }

    val upiLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val order = awaitingOrder ?: return@rememberLauncherForActivityResult
        val (status, txnRef) = UpiPaymentHelper.parseUpiResponse(result.data)
        lastUpiStatus = status
        lastUpiTxnRef = txnRef

        if (status == "SUCCESS") {
            showPaymentConfirmDialog = false
            onConfirmBackendPayment(order, txnRef, "SUCCESS")
        } else {
            // Personal VPAs (e.g., @oksbi) often don't return Status=SUCCESS via Intent.
            // Prompt the user cleanly after returning to confirm payment before dispatching rider.
            showPaymentConfirmDialog = true
        }
    }

    fun launchUpiForOrder(order: CreateOrderResponseDto) {
        awaitingOrder = order
        noUpiAppMessage = null
        val intent = UpiPaymentHelper.buildUpiIntent(
            context = context,
            paymentMethod = selectedPaymentMethod,
            orderId = order.orderCode,
            amount = order.testPaymentAmount,
            payeeVpa = order.payeeVpa,
            payeeName = order.payeeName
        )
        if (intent != null) {
            try {
                upiLauncher.launch(intent)
            } catch (e: Exception) {
                noUpiAppMessage = "Could not open UPI app (${e.message ?: "not installed"}). Confirm ₹${String.format(Locale.US, "%.2f", order.testPaymentAmount)} test payment below."
                showPaymentConfirmDialog = true
            }
        } else {
            noUpiAppMessage = "No UPI app installed on this device. You can confirm the ₹${String.format(Locale.US, "%.2f", order.testPaymentAmount)} test payment below to start the rider."
            showPaymentConfirmDialog = true
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.White),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Slate800)
                }
                Text(
                    text = "Your Cart (${cartItems.sumOf { it.quantity }})",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Slate900
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Cart Items
                items(cartItems) { item ->
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, Slate200, RoundedCornerShape(18.dp))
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
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Slate50),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AsyncImage(
                                        model = item.medicine.imageUrl ?: "https://images.unsplash.com/photo-1584308666744-24d5c474f2ae?w=120",
                                        contentDescription = item.medicine.name,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.medicine.name,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Slate900,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${item.medicine.brand} • ${item.medicine.dosageForm}",
                                        fontSize = 11.sp,
                                        color = Slate400,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "₹${String.format(Locale.US, "%.2f", item.medicine.price * item.quantity)}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Slate900,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .background(Slate50, RoundedCornerShape(12.dp))
                                    .border(1.dp, Slate200, RoundedCornerShape(12.dp)),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = { onUpdateQuantity(item.medicine.id, -1) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Default.Remove, contentDescription = null, modifier = Modifier.size(14.dp))
                                }
                                Text(
                                    text = item.quantity.toString(),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Slate900
                                )
                                IconButton(
                                    onClick = { onUpdateQuantity(item.medicine.id, 1) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }

                // Targeted Pharmacy
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = PrimaryBlueLight.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, Slate200, RoundedCornerShape(18.dp))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(AccentGreenLight),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.LocalPharmacy, contentDescription = null, tint = AccentGreen, modifier = Modifier.size(20.dp))
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                val sector = targetedPharmacy?.let { com.quickmeds24.app.data.repository.extractSectorTag(it) } ?: "Alpha 1"
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = targetedPharmacy?.name ?: "Alpha 1 Pharma",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Slate900,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(PrimaryBlue)
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    ) {
                                        Text(text = sector, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
                                    }
                                }
                                Text(
                                    text = targetedPharmacy?.address ?: "Shop 14, Commercial Belt, Alpha 1, Greater Noida",
                                    fontSize = 10.sp,
                                    color = Slate500,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val distFormatted = String.format(Locale.US, "%.1f", targetedPharmacy?.distanceKm ?: 0.7)
                                Text(
                                    text = "$distFormatted km • Shiprocket Hyperlocal (~3 km route)",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Slate600
                                )
                            }
                        }
                    }
                }

                // Online-only UPI Payment Selectors (No COD)
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.White, RoundedCornerShape(18.dp))
                            .border(1.dp, Slate200, RoundedCornerShape(18.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Select UPI App",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Slate800
                            )
                            Text(
                                text = "Pay ₹1 Test Mode",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = AccentGreen
                            )
                        }

                        PaymentMethod.values().filter { it != PaymentMethod.COD }.forEach { method ->
                            val isSelected = method == selectedPaymentMethod
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelected) PrimaryBlueLight else Slate50)
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) PrimaryBlue else Slate200,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable { onPaymentMethodSelected(method) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(text = method.iconEmoji, fontSize = 18.sp)
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = method.displayName,
                                            fontSize = 13.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                            color = if (isSelected) PrimaryBlue else Slate800
                                        )
                                        Text(
                                            text = "UPI ID: ${UpiPaymentHelper.DEFAULT_PAYEE_VPA}",
                                            fontSize = 10.sp,
                                            color = Slate500
                                        )
                                    }
                                }
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { onPaymentMethodSelected(method) },
                                    colors = RadioButtonDefaults.colors(selectedColor = PrimaryBlue)
                                )
                            }
                        }
                    }
                }

                // Bill Details (Shiprocket rider fee struck through -> FREE)
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = Slate50),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(text = "Medicines Total", fontSize = 12.sp, color = Slate600)
                                Text(text = "₹${String.format(Locale.US, "%.2f", itemsTotal)}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Slate900)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(text = "Shiprocket Rider Fee", fontSize = 12.sp, color = Slate600)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(Icons.Default.TwoWheeler, contentDescription = null, tint = PrimaryBlue, modifier = Modifier.size(14.dp))
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "₹30.00",
                                        fontSize = 11.sp,
                                        color = Slate400,
                                        textDecoration = TextDecoration.LineThrough
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "FREE",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = AccentGreen
                                    )
                                }
                            }
                            HorizontalDivider(color = Slate200, thickness = 1.dp)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(text = "Order Value", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Slate800)
                                Text(text = "₹${String.format(Locale.US, "%.2f", itemsTotal)}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Slate800)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(text = "Test UPI Charge Now", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PrimaryBlue)
                                Text(text = "₹${String.format(Locale.US, "%.2f", testPayAmount)}", fontSize = 16.sp, fontWeight = FontWeight.Black, color = PrimaryBlue)
                            }
                            Text(
                                text = "Redirects to ${UpiPaymentHelper.DEFAULT_PAYEE_VPA} for ₹1.00. Rider starts immediately after payment confirmation.",
                                fontSize = 10.sp,
                                color = Slate500
                            )
                        }
                    }
                }

                if (!orderError.isNullOrBlank()) {
                    item {
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFFEE2E2)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = orderError,
                                    fontSize = 11.sp,
                                    color = Color(0xFF991B1B),
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = onClearError, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = Color(0xFF991B1B), modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom Pay Button
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White)
                .border(1.dp, Slate100)
                .padding(16.dp)
        ) {
            Button(
                onClick = {
                    val existing = awaitingOrder
                    if (existing != null && showPaymentConfirmDialog) {
                        launchUpiForOrder(existing)
                    } else {
                        onCreateBackendOrder(
                            { createdOrder -> launchUpiForOrder(createdOrder) },
                            { /* error shown via orderError banner */ }
                        )
                    }
                },
                enabled = !isProcessingOrder && cartItems.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                if (isProcessingOrder) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Connecting to Server…",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                } else {
                    Text(
                        text = "Pay ₹${String.format(Locale.US, "%.2f", testPayAmount)} via ${selectedPaymentMethod.displayName.split(" ").first()} • Start Rider",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }

    // Confirmation dialog shown when returning from GPay/UPI without explicit SUCCESS extra
    if (showPaymentConfirmDialog && awaitingOrder != null) {
        val order = awaitingOrder!!
        AlertDialog(
            onDismissRequest = { showPaymentConfirmDialog = false },
            containerColor = Color.White,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    text = "Confirm ₹${String.format(Locale.US, "%.2f", order.testPaymentAmount)} Payment",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Slate900
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Order #${order.orderCode} is saved in the database.",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Slate800
                    )
                    Text(
                        text = "UPI ID: ${order.payeeVpa}",
                        fontSize = 12.sp,
                        color = PrimaryBlue,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = noUpiAppMessage ?: "UPI return status: $lastUpiStatus. Once your ₹${String.format(Locale.US, "%.2f", order.testPaymentAmount)} payment is complete, tap below to dispatch Shiprocket rider (Lalit • Quick 2W).",
                        fontSize = 12.sp,
                        color = Slate600
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPaymentConfirmDialog = false
                        onConfirmBackendPayment(
                            order,
                            lastUpiTxnRef,
                            if (lastUpiStatus == "SUCCESS") "SUCCESS" else "USER_CONFIRMED"
                        )
                    },
                    enabled = !isProcessingOrder,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGreen),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = "I've Paid ₹1 — Start Rider",
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showPaymentConfirmDialog = false
                        launchUpiForOrder(order)
                    }
                ) {
                    Text(text = "Retry GPay", color = PrimaryBlue, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
}
