package com.quickmeds24.app.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quickmeds24.app.data.api.PlacePrediction
import com.quickmeds24.app.data.model.DeliveryLocation
import com.quickmeds24.app.theme.*
import com.quickmeds24.app.utils.DeviceLocationHelper
import java.util.Locale

@Composable
fun LocationScreen(
    selectedLocation: DeliveryLocation,
    currentGpsLocation: DeliveryLocation?,
    isFetchingCurrentLocation: Boolean,
    locationError: String?,
    placesPredictions: List<PlacePrediction>,
    isSearchingPlaces: Boolean,
    isResolvingPlace: Boolean,
    placeSearchError: String?,
    onRequestCurrentLocation: () -> Unit,
    onSearchPlaces: (String) -> Unit,
    onSelectPlacePrediction: (PlacePrediction) -> Unit,
    onSelectCurrentLocation: (DeliveryLocation) -> Unit,
    onConfirmLocation: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            onRequestCurrentLocation()
        }
    }

    // Automatically detect current GPS location when entering this screen
    LaunchedEffect(Unit) {
        if (DeviceLocationHelper.hasLocationPermission(context)) {
            if (currentGpsLocation == null) {
                onRequestCurrentLocation()
            }
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    val isCurrentSelected = currentGpsLocation != null &&
        selectedLocation.id == currentGpsLocation.id

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.White)
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.offset(x = (-8).dp)) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Slate800
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Select Delivery Address",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Slate900
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Section 1: Current Location (GPS + Google Places / Geocoder)
            Text(
                text = "Current Location",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Slate600
            )
            Spacer(modifier = Modifier.height(8.dp))

            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isCurrentSelected) PrimaryBlueLight.copy(alpha = 0.55f) else Slate50
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = if (isCurrentSelected) 1.5.dp else 1.dp,
                        color = if (isCurrentSelected) PrimaryBlue else Slate200,
                        shape = RoundedCornerShape(18.dp)
                    )
                    .clickable {
                        if (currentGpsLocation != null) {
                            onSelectCurrentLocation(currentGpsLocation)
                        } else if (DeviceLocationHelper.hasLocationPermission(context)) {
                            onRequestCurrentLocation()
                        } else {
                            permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(if (isCurrentSelected) PrimaryBlue else BrandBlue.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isFetchingCurrentLocation) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = if (isCurrentSelected) Color.White else PrimaryBlue
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.MyLocation,
                                    contentDescription = "Current Location",
                                    tint = if (isCurrentSelected) Color.White else PrimaryBlue,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    isFetchingCurrentLocation -> "Detecting your current location..."
                                    currentGpsLocation != null -> currentGpsLocation.area
                                    else -> "Use Current GPS Location"
                                },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Slate900
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = when {
                                    isFetchingCurrentLocation -> "Fetching address via Google Places..."
                                    currentGpsLocation != null -> currentGpsLocation.fullAddress
                                    locationError != null -> locationError
                                    else -> "Tap to allow location and fetch your address"
                                },
                                fontSize = 12.sp,
                                color = if (locationError != null && currentGpsLocation == null) Color(0xFFDC2626) else Slate600,
                                lineHeight = 16.sp
                            )
                            if (currentGpsLocation != null) {
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "GPS: %.5f, %.5f",
                                        currentGpsLocation.coordinates.latitude,
                                        currentGpsLocation.coordinates.longitude
                                    ),
                                    fontSize = 11.sp,
                                    color = Slate400
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            if (DeviceLocationHelper.hasLocationPermission(context)) {
                                onRequestCurrentLocation()
                            } else {
                                permissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh GPS location",
                            tint = PrimaryBlue
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Section 2: Select Another Address via Google Places API
            Text(
                text = "Select Another Address",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Slate600
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Slate50)
                    .border(1.dp, Slate200, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = BrandBlue,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            "Search area, street, society via Google Places...",
                            fontSize = 13.sp,
                            color = Slate400,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = {
                            searchQuery = it
                            onSearchPlaces(it)
                        },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = Slate900,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        cursorBrush = SolidColor(BrandBlue),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                when {
                    isSearchingPlaces || isResolvingPlace -> CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = PrimaryBlue
                    )
                    searchQuery.isNotEmpty() -> Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Slate200.copy(alpha = 0.7f))
                            .clickable {
                                searchQuery = ""
                                onSearchPlaces("")
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Clear,
                            contentDescription = "Clear",
                            tint = Slate600,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            if (placeSearchError != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = placeSearchError,
                    fontSize = 12.sp,
                    color = Color(0xFFDC2626)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Live Google Places Suggestions (only shown when user searches)
            if (searchQuery.trim().length >= 2) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isSearchingPlaces && placesPredictions.isEmpty() && placeSearchError == null) {
                        item {
                            Text(
                                text = "No matching addresses found on Google Places.",
                                fontSize = 12.sp,
                                color = Slate500,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    }

                    items(placesPredictions, key = { it.placeId }) { prediction ->
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, Slate200, RoundedCornerShape(14.dp))
                                .clickable(enabled = !isResolvingPlace) {
                                    onSelectPlacePrediction(prediction)
                                    searchQuery = ""
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Slate100),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.LocationOn,
                                        contentDescription = null,
                                        tint = PrimaryBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = prediction.structuredFormatting?.mainText
                                            ?: prediction.description.substringBefore(","),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Slate900
                                    )
                                    Text(
                                        text = prediction.structuredFormatting?.secondaryText
                                            ?: prediction.description,
                                        fontSize = 12.sp,
                                        color = Slate500,
                                        lineHeight = 16.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Show selected address if it came from Google Places (different from current GPS)
            if (searchQuery.trim().length < 2 && !isCurrentSelected && selectedLocation.fullAddress.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = PrimaryBlueLight.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.5.dp, PrimaryBlue, RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Selected",
                            tint = PrimaryBlue,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Selected: ${selectedLocation.area}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Slate900
                            )
                            Text(
                                text = selectedLocation.fullAddress,
                                fontSize = 12.sp,
                                color = Slate600,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Button(
            onClick = onConfirmLocation,
            enabled = !isResolvingPlace,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            if (isResolvingPlace) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = Color.White
                )
            } else {
                Text(
                    text = "Deliver to ${selectedLocation.area}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }
    }
}
