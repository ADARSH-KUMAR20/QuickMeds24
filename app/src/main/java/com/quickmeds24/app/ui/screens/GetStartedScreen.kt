package com.quickmeds24.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quickmeds24.app.theme.*
import com.quickmeds24.app.ui.components.QwikMedsHeader
import com.quickmeds24.app.ui.components.QwikMedsPillCapsule
import com.quickmeds24.app.utils.FirebasePhoneAuthHelper

// Flip to true when Firebase Blaze / SMS OTP provider is ready
private const val REQUIRE_PHONE_OTP = false

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@Composable
fun GetStartedScreen(
    initialEmail: String = "",
    initialFullName: String = "",
    initialPhone: String = "",
    initialMode: String = "LOGIN",
    verifiedPhoneE164: String? = null,
    isSendingOtp: Boolean = false,
    authError: String? = null,
    onPhoneVerified: (e164Phone: String, idToken: String) -> Unit = { _, _ -> },
    onClearVerifiedPhone: () -> Unit = {},
    onSendEmailOtp: (email: String, mode: String, fullName: String?, phone: String?) -> Unit,
    onClearError: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var mode by remember(initialMode) { mutableStateOf(if (initialMode == "REGISTER") "REGISTER" else "LOGIN") }
    var email by remember { mutableStateOf(initialEmail) }
    var fullName by remember { mutableStateOf(initialFullName) }
    var phoneDigits by remember {
        mutableStateOf(initialPhone.filter { it.isDigit() }.takeLast(10))
    }
    var phoneOtpCode by remember { mutableStateOf("") }
    var phoneOtpSent by remember { mutableStateOf(false) }
    var isSendingPhoneOtp by remember { mutableStateOf(false) }
    var isVerifyingPhoneOtp by remember { mutableStateOf(false) }
    var phoneInfoMsg by remember { mutableStateOf<String?>(null) }
    var phoneErrMsg by remember { mutableStateOf<String?>(null) }

    val trimmedEmail = email.trim().lowercase()
    val isValidEmail = trimmedEmail.isNotEmpty() &&
        Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(trimmedEmail)
    val isValidName = fullName.trim().length >= 2
    val isValidPhone = phoneDigits.length == 10 && phoneDigits.first() in '6'..'9'
    val e164Phone = "+91$phoneDigits"
    val isPhoneVerified = isValidPhone && verifiedPhoneE164 == e164Phone

    val canSubmit = if (mode == "REGISTER") {
        isValidName && isValidEmail && isValidPhone && (!REQUIRE_PHONE_OTP || isPhoneVerified) && !isSendingOtp
    } else {
        isValidEmail && !isSendingOtp
    }

    val validationHint = when {
        email.isNotEmpty() && !isValidEmail -> "Enter a valid email address."
        mode == "REGISTER" && fullName.isNotEmpty() && !isValidName -> "Enter your full name (at least 2 characters)."
        mode == "REGISTER" && phoneDigits.isNotEmpty() && phoneDigits.first() !in '6'..'9' ->
            "Enter a valid Indian mobile number starting with 6, 7, 8, or 9."
        mode == "REGISTER" && phoneDigits.isNotEmpty() && phoneDigits.length < 10 ->
            "${10 - phoneDigits.length} more digit(s) required for phone number."
        REQUIRE_PHONE_OTP && mode == "REGISTER" && isValidPhone && !isPhoneVerified ->
            "Tap Verify next to your mobile number to confirm it via SMS OTP."
        else -> null
    }

    val showRegisterCta = mode == "LOGIN" && !authError.isNullOrBlank() &&
        (authError.contains("No account", ignoreCase = true) || authError.contains("Register", ignoreCase = true))

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.White)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 24.dp)
        ) {
            QwikMedsHeader(emblemSize = 34.dp, textSize = 24.sp)

            Spacer(modifier = Modifier.height(26.dp))

            Text(
                text = if (mode == "REGISTER") "Create Account" else "Welcome Back",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = Slate900
            )
            Text(
                text = if (mode == "REGISTER")
                    "Enter your details to get a live OTP on your email"
                else
                    "Sign in with your email OTP to order medicines",
                fontSize = 13.sp,
                color = Slate500,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp)
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Login | Register tab switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Slate100)
                    .padding(4.dp)
            ) {
                listOf("LOGIN" to "Login", "REGISTER" to "Register").forEach { (tabMode, label) ->
                    val selected = mode == tabMode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (selected) Color.White else Color.Transparent)
                            .clickable(enabled = !isSendingOtp) {
                                mode = tabMode
                                if (!authError.isNullOrBlank()) onClearError()
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) PrimaryBlue else Slate600
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (mode == "REGISTER") {
                AuthInputField(
                    label = "Full Name",
                    value = fullName,
                    onValueChange = {
                        fullName = it
                        if (!authError.isNullOrBlank()) onClearError()
                    },
                    placeholder = "Enter your full name",
                    icon = Icons.Default.Person,
                    isValid = isValidName,
                    hasError = !authError.isNullOrBlank(),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        keyboardType = KeyboardType.Text
                    )
                )
            }

            AuthInputField(
                label = "Email Address",
                value = email,
                onValueChange = {
                    email = it
                    if (!authError.isNullOrBlank()) onClearError()
                },
                placeholder = "you@example.com",
                icon = Icons.Default.Email,
                isValid = isValidEmail,
                hasError = !authError.isNullOrBlank(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
            )

            if (mode == "REGISTER") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (REQUIRE_PHONE_OTP) "Mobile Number (SMS OTP verified)" else "Mobile Number (10-digit Indian)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Slate700
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Slate50)
                                .border(
                                    width = 1.5.dp,
                                    color = when {
                                        phoneDigits.length == 10 && !isValidPhone -> Color(0xFFDC2626)
                                        isPhoneVerified || (!REQUIRE_PHONE_OTP && isValidPhone) -> AccentGreen
                                        isValidPhone -> PrimaryBlue
                                        else -> Slate200
                                    },
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(PrimaryBlueLight),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Phone, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(16.dp))
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "+91",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Slate800
                            )
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 8.dp)
                                    .width(1.dp)
                                    .height(22.dp)
                                    .background(Slate300)
                            )
                            OutlinedTextField(
                                value = phoneDigits,
                                onValueChange = { input ->
                                    val cleaned = input.filter { it.isDigit() }.take(10)
                                    if (cleaned != phoneDigits) {
                                        phoneDigits = cleaned
                                        phoneOtpSent = false
                                        phoneOtpCode = ""
                                        phoneInfoMsg = null
                                        phoneErrMsg = null
                                        onClearVerifiedPhone()
                                    }
                                    if (!authError.isNullOrBlank()) onClearError()
                                },
                                placeholder = {
                                    Text(text = "10-digit number", color = Slate400, fontSize = 13.sp)
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent,
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedTextColor = Slate900,
                                    unfocusedTextColor = Slate900
                                ),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (REQUIRE_PHONE_OTP) {
                            if (isPhoneVerified) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .height(54.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFFDCFCE7))
                                    .padding(horizontal = 10.dp)
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF166534), modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Verified", color = Color(0xFF166534), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Button(
                                enabled = isValidPhone && !isSendingPhoneOtp && !isVerifyingPhoneOtp,
                                onClick = {
                                    val activity = context.findActivity()
                                    if (activity == null) {
                                        phoneErrMsg = "Unable to open phone verification screen. Please retry."
                                        return@Button
                                    }
                                    isSendingPhoneOtp = true
                                    phoneErrMsg = null
                                    phoneInfoMsg = null
                                    FirebasePhoneAuthHelper.sendOtp(
                                        activity = activity,
                                        e164Phone = e164Phone,
                                        isResend = phoneOtpSent,
                                        onCodeSent = {
                                            isSendingPhoneOtp = false
                                            phoneOtpSent = true
                                            phoneInfoMsg = "SMS OTP sent to $e164Phone. Enter the 6-digit code below."
                                        },
                                        onAutoVerified = { idToken, _ ->
                                            isSendingPhoneOtp = false
                                            isVerifyingPhoneOtp = false
                                            phoneOtpSent = false
                                            phoneInfoMsg = "Mobile number verified!"
                                            onPhoneVerified(e164Phone, idToken)
                                        },
                                        onError = { msg ->
                                            isSendingPhoneOtp = false
                                            phoneErrMsg = msg
                                        }
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier.height(54.dp)
                            ) {
                                if (isSendingPhoneOtp) {
                                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                } else {
                                    Text(if (phoneOtpSent) "Resend" else "Verify", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        }
                    }

                    if (REQUIRE_PHONE_OTP && phoneOtpSent && !isPhoneVerified) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = phoneOtpCode,
                                onValueChange = { phoneOtpCode = it.filter { c -> c.isDigit() }.take(6); phoneErrMsg = null },
                                placeholder = { Text("Enter 6-digit SMS OTP", fontSize = 13.sp) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                enabled = phoneOtpCode.length == 6 && !isVerifyingPhoneOtp,
                                onClick = {
                                    isVerifyingPhoneOtp = true
                                    phoneErrMsg = null
                                    FirebasePhoneAuthHelper.verifyCode(
                                        otpCode = phoneOtpCode,
                                        onSuccess = { idToken ->
                                            isVerifyingPhoneOtp = false
                                            phoneOtpSent = false
                                            phoneInfoMsg = "Mobile number verified!"
                                            onPhoneVerified(e164Phone, idToken)
                                        },
                                        onError = { msg ->
                                            isVerifyingPhoneOtp = false
                                            phoneErrMsg = msg
                                        }
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AccentGreen),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.height(52.dp)
                            ) {
                                if (isVerifyingPhoneOtp) {
                                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                } else {
                                    Text("Confirm", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    if (!phoneInfoMsg.isNullOrBlank()) {
                        Text(phoneInfoMsg ?: "", fontSize = 11.sp, color = Color(0xFF166534), fontWeight = FontWeight.Medium)
                    }
                    if (!phoneErrMsg.isNullOrBlank()) {
                        Text(phoneErrMsg ?: "", fontSize = 11.sp, color = Color(0xFFB91C1C), fontWeight = FontWeight.Medium)
                    }
                }
            }

            if (validationHint != null) {
                Text(
                    text = validationHint,
                    fontSize = 11.sp,
                    color = Color(0xFFB45309),
                    fontWeight = FontWeight.Medium
                )
            }

            if (!authError.isNullOrBlank()) {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFEE2E2)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = authError,
                            fontSize = 12.sp,
                            color = Color(0xFF991B1B)
                        )
                        if (showRegisterCta) {
                            TextButton(
                                onClick = {
                                    mode = "REGISTER"
                                    onClearError()
                                },
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text(
                                    text = "Register with this email →",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = PrimaryBlue
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                onClick = {
                    if (mode == "REGISTER") {
                        onSendEmailOtp(trimmedEmail, "REGISTER", fullName.trim(), "+91$phoneDigits")
                    } else {
                        onSendEmailOtp(trimmedEmail, "LOGIN", null, null)
                    }
                },
                enabled = canSubmit,
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                if (isSendingOtp) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(text = "Sending Email OTP…", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                } else {
                    Text(
                        text = if (mode == "REGISTER") "Register & Send OTP" else "Send Login OTP",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (mode == "REGISTER") "Already have an account? " else "New to QwikMeds 24? ",
                    fontSize = 13.sp,
                    color = Slate500
                )
                Text(
                    text = if (mode == "REGISTER") "Login" else "Register",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = PrimaryBlue,
                    modifier = Modifier.clickable(enabled = !isSendingOtp) {
                        mode = if (mode == "REGISTER") "LOGIN" else "REGISTER"
                        if (!authError.isNullOrBlank()) onClearError()
                    }
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 24.dp, bottom = 12.dp)
        ) {
            QwikMedsPillCapsule(width = 76.dp, height = 30.dp, angle = -35f)
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "By continuing, you agree to our Terms of Service & Privacy Policy",
                fontSize = 11.sp,
                color = Slate400,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun AuthInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    icon: ImageVector,
    isValid: Boolean,
    hasError: Boolean,
    keyboardOptions: KeyboardOptions
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = Slate700
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Slate50)
                .border(
                    width = 1.5.dp,
                    color = when {
                        hasError && !isValid -> Color(0xFFDC2626)
                        isValid -> AccentGreen
                        else -> Slate200
                    },
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(PrimaryBlueLight),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = {
                    Text(text = placeholder, color = Slate400, fontSize = 14.sp)
                },
                singleLine = true,
                keyboardOptions = keyboardOptions,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedTextColor = Slate900,
                    unfocusedTextColor = Slate900
                ),
                modifier = Modifier.weight(1f)
            )
        }
    }
}

