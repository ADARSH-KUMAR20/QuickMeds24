package com.quickmeds24.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quickmeds24.app.theme.*
import kotlinx.coroutines.delay

@Composable
fun OtpScreen(
    emailAddress: String,
    isVerifying: Boolean = false,
    authError: String? = null,
    onVerifyOtp: (String) -> Unit,
    onResendOtp: () -> Unit,
    onClearError: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var otpValue by remember { mutableStateOf("") }
    var secondsRemaining by remember { mutableStateOf(30) }
    var resendCounter by remember { mutableStateOf(0) }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    // Blinking cursor indicator inside the active OTP box
    var showCursor by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            showCursor = !showCursor
        }
    }

    LaunchedEffect(resendCounter) {
        secondsRemaining = 30
        while (secondsRemaining > 0) {
            delay(1000)
            secondsRemaining--
        }
    }

    // Explicitly request focus & open numeric keyboard on arrival (reliable on MIUI/HyperOS)
    LaunchedEffect(Unit) {
        delay(200)
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.White)
            .padding(24.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            IconButton(onClick = onBack, modifier = Modifier.offset(x = (-8).dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Slate800)
            }

            Spacer(modifier = Modifier.height(12.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Verify OTP",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = Slate900
                )
                Text(
                    text = "Enter the 6-digit code sent to your email",
                    fontSize = 13.sp,
                    color = Slate500,
                    modifier = Modifier.padding(top = 6.dp)
                )
                Text(
                    text = emailAddress,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Slate800,
                    modifier = Modifier.padding(top = 2.dp)
                )
                Text(
                    text = "Check your inbox (and spam folder) • Expires in 10 min",
                    fontSize = 11.sp,
                    color = PrimaryBlue,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            // 6 interactive OTP boxes backed by a real BasicTextField (manual typing + paste + SMS autofill)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        focusRequester.requestFocus()
                        keyboardController?.show()
                    }
            ) {
                BasicTextField(
                    value = otpValue,
                    onValueChange = { raw ->
                        val cleaned = raw.filter { it.isDigit() }.take(6)
                        otpValue = cleaned
                        if (!authError.isNullOrBlank()) onClearError()
                        if (cleaned.length == 6 && !isVerifying) {
                            keyboardController?.hide()
                            onVerifyOtp(cleaned)
                        }
                    },
                    textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (otpValue.length == 6 && !isVerifying) {
                                keyboardController?.hide()
                                onVerifyOtp(otpValue)
                            }
                        }
                    ),
                    cursorBrush = SolidColor(Color.Transparent),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .focusRequester(focusRequester),
                    decorationBox = { innerTextField ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            innerTextField()
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                repeat(6) { index ->
                                    val char = otpValue.getOrNull(index)?.toString() ?: ""
                                    val isFocused = otpValue.length == index
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp, 56.dp)
                                            .background(
                                                if (char.isNotEmpty()) PrimaryBlueLight.copy(alpha = 0.35f) else Slate50,
                                                RoundedCornerShape(14.dp)
                                            )
                                            .border(
                                                width = if (isFocused || char.isNotEmpty()) 1.5.dp else 1.dp,
                                                color = if (!authError.isNullOrBlank()) Color(0xFFDC2626)
                                                else if (isFocused || char.isNotEmpty()) PrimaryBlue
                                                else Slate200,
                                                shape = RoundedCornerShape(14.dp)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (char.isNotEmpty()) {
                                            Text(
                                                text = char,
                                                fontSize = 20.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Slate900
                                            )
                                        } else if (isFocused && showCursor && !isVerifying) {
                                            Box(
                                                modifier = Modifier
                                                    .width(2.dp)
                                                    .height(22.dp)
                                                    .background(PrimaryBlue)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                )
            }

            if (!authError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(14.dp))
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFEE2E2)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = authError,
                        fontSize = 12.sp,
                        color = Color(0xFF991B1B),
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (secondsRemaining > 0) {
                    Text(
                        text = "Resend OTP in 00:${if (secondsRemaining < 10) "0$secondsRemaining" else secondsRemaining}",
                        fontSize = 13.sp,
                        color = Slate500
                    )
                } else {
                    TextButton(
                        enabled = !isVerifying,
                        onClick = {
                            otpValue = ""
                            onClearError()
                            onResendOtp()
                            resendCounter++
                        }
                    ) {
                        Text(
                            text = "Resend OTP",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = PrimaryBlue
                        )
                    }
                }

                TextButton(enabled = !isVerifying, onClick = onBack) {
                    Text(
                        text = "Change Email",
                        fontSize = 12.sp,
                        color = Slate600,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Button(
            onClick = {
                keyboardController?.hide()
                onVerifyOtp(otpValue)
            },
            enabled = otpValue.length == 6 && !isVerifying,
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(bottom = 12.dp)
        ) {
            if (isVerifying) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(text = "Verifying…", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            } else {
                Text(
                    text = "Verify & Continue",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
