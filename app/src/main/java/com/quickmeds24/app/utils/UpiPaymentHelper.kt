package com.quickmeds24.app.utils

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.quickmeds24.app.data.model.PaymentMethod
import java.util.Locale

object UpiPaymentHelper {

    const val DEFAULT_PAYEE_VPA = "adarshhari700@oksbi"
    const val DEFAULT_PAYEE_NAME = "QwikMeds24 Greater Noida"
    const val TEST_CHECKOUT_AMOUNT_INR = 1.00

    private const val GPAY_PACKAGE = "com.google.android.apps.nbu.paisa.user"
    private const val PHONEPE_PACKAGE = "com.phonepe.app"
    private const val PAYTM_PACKAGE = "net.one97.paytm"

    /**
     * Builds standard NPCI-compliant UPI payment URI:
     * upi://pay?pa=...&pn=...&am=...&cu=INR&tn=...
     */
    fun buildUpiUri(
        orderId: String,
        amount: Double,
        payeeVpa: String = DEFAULT_PAYEE_VPA,
        payeeName: String = DEFAULT_PAYEE_NAME
    ): Uri {
        val formattedAmount = String.format(Locale.US, "%.2f", amount)
        val safeOrderRef = orderId.replace(Regex("[^A-Za-z0-9]"), "").take(20).ifEmpty { "QMORDER" }
        val note = "Order $safeOrderRef QuickMeds24"
        return Uri.parse(
            "upi://pay?pa=$payeeVpa&pn=${Uri.encode(payeeName)}&mc=5912&tid=$safeOrderRef&tr=$safeOrderRef&tn=${Uri.encode(note)}&am=$formattedAmount&cu=INR"
        )
    }

    /**
     * Builds a launchable Intent for StartActivityForResult so the app receives
     * control back when GPay/PhonePe/Paytm closes.
     */
    fun buildUpiIntent(
        context: Context,
        paymentMethod: PaymentMethod,
        orderId: String,
        amount: Double,
        payeeVpa: String = DEFAULT_PAYEE_VPA,
        payeeName: String = DEFAULT_PAYEE_NAME
    ): Intent? {
        val upiUri = buildUpiUri(orderId, amount, payeeVpa, payeeName)
        val targetPackage = when (paymentMethod) {
            PaymentMethod.UPI_GPAY -> GPAY_PACKAGE
            PaymentMethod.PHONEPE -> PHONEPE_PACKAGE
            PaymentMethod.PAYTM -> PAYTM_PACKAGE
            else -> null
        }

        // With <queries> declared in AndroidManifest.xml, resolveActivity works on Android 11+ (API 30+).
        // Always return the direct package intent when present, else generic UPI chooser.
        if (targetPackage != null) {
            val directIntent = Intent(Intent.ACTION_VIEW, upiUri).apply {
                setPackage(targetPackage)
            }
            if (directIntent.resolveActivity(context.packageManager) != null) {
                return directIntent
            }
        }

        val genericIntent = Intent(Intent.ACTION_VIEW, upiUri)
        return Intent.createChooser(
            genericIntent,
            "Pay ₹${String.format(Locale.US, "%.2f", amount)} with UPI"
        )
    }

    /**
     * Parses NPCI UPI response string returned via Intent extra "response".
     */
    fun parseUpiResponse(data: Intent?): Pair<String, String?> {
        val raw = data?.getStringExtra("response")
            ?: data?.getStringExtra("Status")
            ?: return Pair("UNKNOWN", null)

        var status = "UNKNOWN"
        var txnRef: String? = null
        raw.split("&").forEach { pair ->
            val parts = pair.split("=", limit = 2)
            if (parts.size == 2) {
                when (parts[0].trim().lowercase(Locale.US)) {
                    "status" -> status = parts[1].trim().uppercase(Locale.US)
                    "txnref", "txnid", "approvalrefno" -> {
                        if (txnRef.isNullOrBlank() && parts[1].isNotBlank()) {
                            txnRef = parts[1].trim()
                        }
                    }
                }
            }
        }
        if (status == "UNKNOWN" && raw.equals("SUCCESS", ignoreCase = true)) {
            status = "SUCCESS"
        }
        return Pair(status, txnRef)
    }

    /**
     * Legacy fire-and-forget launcher retained for compatibility.
     */
    fun launchUpiPayment(
        context: Context,
        paymentMethod: PaymentMethod,
        orderId: String,
        amount: Double,
        onSuccessOrFallback: () -> Unit
    ) {
        if (paymentMethod == PaymentMethod.COD) {
            onSuccessOrFallback()
            return
        }

        val upiUri = buildUpiUri(orderId, amount)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            data = upiUri
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }

        when (paymentMethod) {
            PaymentMethod.UPI_GPAY -> intent.setPackage(GPAY_PACKAGE)
            PaymentMethod.PHONEPE -> intent.setPackage(PHONEPE_PACKAGE)
            PaymentMethod.PAYTM -> intent.setPackage(PAYTM_PACKAGE)
            else -> {}
        }

        try {
            context.startActivity(intent)
            onSuccessOrFallback()
        } catch (e: ActivityNotFoundException) {
            try {
                val chooser = Intent.createChooser(
                    Intent(Intent.ACTION_VIEW, upiUri).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK },
                    "Pay ₹${String.format(Locale.US, "%.2f", amount)} with UPI"
                ).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(chooser)
                onSuccessOrFallback()
            } catch (ex: Exception) {
                Toast.makeText(
                    context,
                    "No UPI App installed on this device.",
                    Toast.LENGTH_LONG
                ).show()
                onSuccessOrFallback()
            }
        }
    }
}
