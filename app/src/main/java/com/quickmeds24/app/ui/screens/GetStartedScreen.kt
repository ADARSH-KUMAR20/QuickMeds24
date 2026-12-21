package com.quickmeds24.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quickmeds24.app.BuildConfig
import com.quickmeds24.app.theme.*
import com.quickmeds24.app.ui.components.QwikMedsHeader
import com.quickmeds24.app.ui.components.QwikMedsPillCapsule

@Composable
fun GetStartedScreen(
    initialPhone: String = "",
    isSendingOtp: Boolean = false,
    authError: String? = null,
    onSendOtp: (e164Phone: String) -> Unit,
    onClearError: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var phoneDigits by remember {
        mutableStateOf(initialPhone.filter { it.isDigit() }.takeLast(10))
    }
    val isValidIndianMobile = phoneDigits.length == 10 && phoneDigits.first() in '6'..'9'
    val validationHint = when {
        phoneDigits.isEmpty() -> null
        phoneDigits.first() !in '6'..'9' -> "Enter a valid Indian mobile number starting with 6, 7, 8, or 9."
        phoneDigits.length < 10 -> "${10 - phoneDigits.length} more digit(s) required."
        else -> null
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.White)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 28.dp)
        ) {
            QwikMedsHeader(emblemSize = 34.dp, textSize = 24.sp)

            Spacer(modifier = Modifier.height(32.dp))

            Text(
                text = "Get Started",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = Slate900
            )
            Text(
                text = "Sign in with your mobile number to order medicines",
                fontSize = 13.sp,
                color = Slate500,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        // Phone-only login card with strict validation
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Mobile Number",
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
                            !authError.isNullOrBlank() || (phoneDigits.isNotEmpty() && !isValidIndianMobile && phoneDigits.length == 10) -> Color(0xFFDC2626)
                            isValidIndianMobile -> AccentGreen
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
                    Icon(Icons.Default.Phone, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "+91",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Slate800
                )
                Box(
                    modifier = Modifier
                        .padding(horizontal = 10.dp)
                        .width(1.dp)
                        .height(22.dp)
                        .background(Slate300)
                )
                OutlinedTextField(
                    value = phoneDigits,
                    onValueChange = { input ->
                        val cleaned = input.filter { it.isDigit() }.take(10)
                        phoneDigits = cleaned
                        if (!authError.isNullOrBlank()) onClearError()
                    },
                    placeholder = {
                        Text(text = "Enter 10-digit number", color = Slate400, fontSize = 14.sp)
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
                    Text(
                        text = authError,
                        fontSize = 11.sp,
                        color = Color(0xFF991B1B),
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                onClick = { onSendOtp("+91$phoneDigits") },
                enabled = isValidIndianMobile && !isSendingOtp,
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
                    Text(text = "Sending OTP…", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                } else {
                    Text(text = "Send OTP", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Testing helper shown ONLY on staging/localStaging builds (hidden in prod)
            if (BuildConfig.ENV_NAME != "prod") {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = PrimaryBlueLight.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, PrimaryBlue.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Firebase Spark Test Mode (${BuildConfig.ENV_NAME})",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = PrimaryBlue
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(PrimaryBlue)
                                    .clickable {
                                        phoneDigits = "9876543210"
                                        if (!authError.isNullOrBlank()) onClearError()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "Fill +91 9876543210",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                        Text(
                            text = "No SMS charge: add +919876543210 (OTP 123456) in Firebase Console → Auth → Sign-in method → Phone → Phone numbers for testing.",
                            fontSize = 10.sp,
                            color = Slate600,
                            lineHeight = 14.sp
                        )
                    }
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(bottom = 20.dp)
        ) {
            QwikMedsPillCapsule(width = 80.dp, height = 32.dp, angle = -35f)
            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = "By continuing, you agree to our Terms of Service & Privacy Policy",
                fontSize = 11.sp,
                color = Slate400,
                textAlign = TextAlign.Center
            )
        }
    }
}
