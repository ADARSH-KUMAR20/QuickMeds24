package com.quickmeds24.app.ui.screens

import android.util.Log
import androidx.compose.animation.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.quickmeds24.app.data.api.ApiClient
import com.quickmeds24.app.data.api.MedicineDetailResponseDto
import com.quickmeds24.app.data.api.SafetyAdviceDto
import com.quickmeds24.app.data.model.Medicine
import com.quickmeds24.app.data.model.MedicineSubstitute
import com.quickmeds24.app.data.model.Pharmacy
import com.quickmeds24.app.theme.*
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun MedicineDetailScreen(
    medicine: Medicine,
    pharmacy: Pharmacy,
    cartCount: Int,
    onAddToCart: (Medicine, Pharmacy, Int) -> Unit,
    onCartClick: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var quantity by remember { mutableStateOf(1) }
    var isProductDetailsOpen by remember { mutableStateOf(true) }
    var isSafetyOpen by remember { mutableStateOf(true) }
    var isFaqOpen by remember { mutableStateOf(false) }
    var isSubstitutesOpen by remember { mutableStateOf(false) }
    var showAddedFeedback by remember { mutableStateOf(false) }

    var detailDto by remember(medicine.id) { mutableStateOf<MedicineDetailResponseDto?>(null) }
    var isLoadingDetails by remember(medicine.id) { mutableStateOf(true) }

    LaunchedEffect(medicine.id, pharmacy.id) {
        isLoadingDetails = true
        try {
            val uuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
            if (uuidRegex.matches(medicine.id.trim())) {
                detailDto = ApiClient.nearbyPharmaciesApi.getMedicineDetail(
                    medicineId = medicine.id.trim(),
                    pharmacyId = pharmacy.id.takeIf { uuidRegex.matches(it.trim()) }
                )
            }
        } catch (e: Exception) {
            Log.w("QuickMedsApi", "Medicine detail fetch failed for ${medicine.id}: ${e.message}")
        } finally {
            isLoadingDetails = false
        }
    }

    LaunchedEffect(showAddedFeedback) {
        if (showAddedFeedback) {
            delay(3000)
            showAddedFeedback = false
        }
    }

    val clinical = detailDto?.clinicalDetails
    val galleryImages = remember(detailDto, medicine.imageUrl) {
        val fromApi = detailDto?.imageUrls?.filter { it.startsWith("http") }.orEmpty()
        when {
            fromApi.isNotEmpty() -> fromApi
            !medicine.imageUrl.isNullOrBlank() -> listOf(medicine.imageUrl)
            else -> listOf("https://images.unsplash.com/photo-1471864190281-a93a3070b6de?w=600")
        }
    }

    val displayComposition = clinical?.composition?.takeIf { it.isNotBlank() }
        ?: detailDto?.composition?.takeIf { it.isNotBlank() }
        ?: medicine.composition
    val displayDescription = clinical?.productInformation?.takeIf { it.isNotBlank() }
        ?: detailDto?.description?.takeIf { it.isNotBlank() }
        ?: medicine.description
    val displayManufacturer = detailDto?.manufacturer?.takeIf { it.isNotBlank() }
        ?: medicine.manufacturer
    val displaySubstitutes: List<MedicineSubstitute> = remember(detailDto, medicine.substitutes) {
        val apiSubs = detailDto?.substitutes.orEmpty()
        if (apiSubs.isNotEmpty()) {
            apiSubs.map {
                MedicineSubstitute(
                    name = it.name,
                    manufacturer = it.manufacturer,
                    price = it.price
                )
            }
        } else {
            medicine.substitutes
        }
    }

    val safetyEntries = remember(clinical) {
        if (clinical == null) emptyList()
        else listOfNotNull(
            clinical.alcoholInteraction?.takeIf { !it.severity.isNullOrBlank() || !it.description.isNullOrBlank() }
                ?.let { "Alcohol" to it },
            clinical.pregnancy?.takeIf { !it.severity.isNullOrBlank() || !it.description.isNullOrBlank() }
                ?.let { "Pregnancy" to it },
            clinical.breastfeeding?.takeIf { !it.severity.isNullOrBlank() || !it.description.isNullOrBlank() }
                ?.let { "Breastfeeding" to it },
            clinical.driving?.takeIf { !it.severity.isNullOrBlank() || !it.description.isNullOrBlank() }
                ?.let { "Driving" to it },
            clinical.kidney?.takeIf { !it.severity.isNullOrBlank() || !it.description.isNullOrBlank() }
                ?.let { "Kidney" to it },
            clinical.liver?.takeIf { !it.severity.isNullOrBlank() || !it.description.isNullOrBlank() }
                ?.let { "Liver" to it }
        )
    }

    val sideEffectTags = remember(clinical?.sideEffects) {
        clinical?.sideEffects
            ?.split("|", ",", ";")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
    }

    Box(modifier = modifier.fillMaxSize().background(Color.White)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 80.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                // Top App Bar with Back, Share, and Live Cart Badge
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Slate800)
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {}) {
                            Icon(Icons.Default.Share, contentDescription = "Share", tint = Slate800)
                        }

                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Slate50)
                                .clickable { onCartClick() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.ShoppingBag,
                                contentDescription = "Cart",
                                tint = Slate800,
                                modifier = Modifier.size(20.dp)
                            )
                            if (cartCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(17.dp)
                                        .clip(CircleShape)
                                        .background(AccentRed),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = cartCount.toString(),
                                        color = Color.White,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // Swipeable Medicine Image Carousel (disk-cached via Coil)
                val pagerState = rememberPagerState(pageCount = { galleryImages.size })
                val context = LocalContext.current

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(230.dp)
                            .padding(horizontal = 24.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(Slate50)
                            .border(1.dp, Slate100, RoundedCornerShape(24.dp))
                    ) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize()
                        ) { page ->
                            val imageModel = remember(galleryImages[page]) {
                                ImageRequest.Builder(context)
                                    .data(galleryImages[page])
                                    .crossfade(true)
                                    .diskCachePolicy(CachePolicy.ENABLED)
                                    .memoryCachePolicy(CachePolicy.ENABLED)
                                    .build()
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = imageModel,
                                    contentDescription = "${medicine.name} photo ${page + 1}",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        if (isLoadingDetails) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(2.dp),
                                color = PrimaryBlue,
                                trackColor = Color.Transparent
                            )
                        }

                        if (galleryImages.size > 1) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(12.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Slate900.copy(alpha = 0.65f))
                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "${pagerState.currentPage + 1} / ${galleryImages.size}",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    if (galleryImages.size > 1) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            repeat(galleryImages.size) { index ->
                                val selected = pagerState.currentPage == index
                                Box(
                                    modifier = Modifier
                                        .height(6.dp)
                                        .width(if (selected) 18.dp else 6.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) PrimaryBlue else Slate200)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Title & Price
                Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (medicine.prescriptionRequired) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFFFEF2F2))
                                    .border(1.dp, Color(0xFFFECACA), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "Rx Required",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFB91C1C)
                                )
                            }
                        }
                        if (!clinical?.categoryName.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Slate100)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = clinical?.categoryName ?: "",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Slate700
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = medicine.name,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black,
                        color = Slate900
                    )
                    Text(
                        text = buildString {
                            append(displayManufacturer)
                            append(" • ")
                            append(clinical?.productForm?.takeIf { it.isNotBlank() } ?: medicine.dosageForm)
                            clinical?.packaging?.takeIf { it.isNotBlank() }?.let {
                                append(" • ")
                                append(it)
                            }
                        },
                        fontSize = 13.sp,
                        color = Slate500,
                        modifier = Modifier.padding(top = 4.dp)
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "₹${"%.2f".format(medicine.price)}",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                            color = Slate900
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        if (medicine.mrp > medicine.price) {
                            Text(
                                text = "₹${"%.2f".format(medicine.mrp)}",
                                fontSize = 14.sp,
                                color = Slate400,
                                style = androidx.compose.ui.text.TextStyle(
                                    textDecoration = TextDecoration.LineThrough
                                )
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Targeted Pharmacy Banner
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Slate50),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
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
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(AccentGreenLight),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.LocalPharmacy, contentDescription = null, tint = AccentGreen)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val sector = com.quickmeds24.app.data.repository.extractSectorTag(pharmacy)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = pharmacy.name,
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
                                        .background(
                                            if (pharmacy.address.contains("Alpha 1")) PrimaryBlue else Color(0xFF6366F1)
                                        )
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = sector,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1
                                    )
                                }
                            }
                            Text(
                                text = pharmacy.address,
                                fontSize = 10.sp,
                                color = Slate500,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 1.dp)
                            )
                            val distFormatted = String.format(Locale.US, "%.1f", pharmacy.distanceKm)
                            Text(
                                text = "$distFormatted km away • Delivery in ~${pharmacy.estimatedDeliveryMinutes} min",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Slate600,
                                maxLines = 1
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Slate400)
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Accordion 1: Product Details & Full Composition
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .border(1.dp, Slate200, RoundedCornerShape(18.dp))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { isProductDetailsOpen = !isProductDetailsOpen }
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Composition & Product Details",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Slate900
                            )
                            Icon(
                                imageVector = if (isProductDetailsOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = Slate600
                            )
                        }

                        if (isProductDetailsOpen) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DetailKeyValueRow("Salt Composition", displayComposition)
                                DetailKeyValueRow("Generic Name", detailDto?.genericName ?: medicine.genericName)
                                DetailKeyValueRow(
                                    "Manufacturer / Marketer",
                                    clinical?.marketingCompany?.takeIf { it.isNotBlank() } ?: displayManufacturer
                                )
                                clinical?.manufacturingCompany?.takeIf { it.isNotBlank() }?.let {
                                    DetailKeyValueRow("Manufactured By", it)
                                }
                                clinical?.packaging?.takeIf { it.isNotBlank() }?.let {
                                    DetailKeyValueRow("Packaging", it)
                                }
                                clinical?.chemicalClass?.takeIf { it.isNotBlank() }?.let {
                                    DetailKeyValueRow("Chemical Class", it)
                                }
                                clinical?.actionClass?.takeIf { it.isNotBlank() }?.let {
                                    DetailKeyValueRow("Action Class", it)
                                }
                                clinical?.habitForming?.takeIf { it.isNotBlank() }?.let {
                                    DetailKeyValueRow("Habit Forming", it)
                                }

                                if (displayDescription.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "About this medicine",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Slate800
                                    )
                                    Text(
                                        text = displayDescription,
                                        fontSize = 12.sp,
                                        lineHeight = 18.sp,
                                        color = Slate600
                                    )
                                }

                                clinical?.productUsage?.takeIf { it.isNotBlank() }?.let { usage ->
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Uses",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Slate800
                                    )
                                    Text(text = usage, fontSize = 12.sp, lineHeight = 18.sp, color = Slate600)
                                }

                                clinical?.benefits?.takeIf { it.isNotBlank() }?.let { benefits ->
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Benefits",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Slate800
                                    )
                                    Text(text = benefits, fontSize = 12.sp, lineHeight = 18.sp, color = Slate600)
                                }

                                clinical?.howItWorks?.takeIf { it.isNotBlank() }?.let { how ->
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "How it works",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Slate800
                                    )
                                    Text(text = how, fontSize = 12.sp, lineHeight = 18.sp, color = Slate600)
                                }

                                if (sideEffectTags.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Common Side Effects",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Slate800
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        sideEffectTags.forEach { effect ->
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(Color(0xFFFFFBEB))
                                                    .border(1.dp, Color(0xFFFDE68A), RoundedCornerShape(999.dp))
                                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                            ) {
                                                Text(
                                                    text = effect,
                                                    fontSize = 11.sp,
                                                    color = Color(0xFF92400E),
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        }
                                    }
                                }

                                clinical?.missedDose?.takeIf { it.isNotBlank() }?.let { missed ->
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Missed Dose",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Slate800
                                    )
                                    Text(text = missed, fontSize = 12.sp, lineHeight = 18.sp, color = Slate600)
                                }

                                if (!detailDto?.matchedProductName.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    val matchLabel = when (detailDto?.matchType?.uppercase(Locale.US)) {
                                        "EXACT", "MANUAL" -> "Verified match"
                                        "FALLBACK" -> "Similar product reference"
                                        else -> "Catalog match"
                                    }
                                    Text(
                                        text = "$matchLabel: ${detailDto?.matchedProductName}${detailDto?.matchedCompany?.let { " • $it" } ?: ""}",
                                        fontSize = 10.sp,
                                        color = Slate400
                                    )
                                }
                            }
                        }
                    }
                }

                // Safety Advice Card (Alcohol, Pregnancy, Breastfeeding, Driving, Kidney, Liver)
                if (safetyEntries.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                            .border(1.dp, Slate200, RoundedCornerShape(18.dp))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { isSafetyOpen = !isSafetyOpen }
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Safety Advice",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Slate900
                                )
                                Icon(
                                    imageVector = if (isSafetyOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = Slate600
                                )
                            }

                            if (isSafetyOpen) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    safetyEntries.forEach { (label, advice) ->
                                        SafetyAdviceRow(label = label, advice = advice)
                                    }
                                }
                            }
                        }
                    }
                }

                // FAQs Accordion (if DrugSetu includes FAQs)
                val faqItems = clinical?.faq.orEmpty()
                    .filter { !(it.question ?: it.q).isNullOrBlank() && !(it.answer ?: it.a).isNullOrBlank() }
                if (faqItems.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                            .border(1.dp, Slate200, RoundedCornerShape(18.dp))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { isFaqOpen = !isFaqOpen }
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "FAQs (${faqItems.size})",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Slate900
                                )
                                Icon(
                                    imageVector = if (isFaqOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = Slate600
                                )
                            }
                            if (isFaqOpen) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    faqItems.forEach { item ->
                                        Column {
                                            Text(
                                                text = item.question ?: item.q ?: "",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Slate800
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = item.answer ?: item.a ?: "",
                                                fontSize = 11.sp,
                                                lineHeight = 16.sp,
                                                color = Slate600
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Accordion 2: Substitute Brands
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .border(1.dp, Slate200, RoundedCornerShape(18.dp))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { isSubstitutesOpen = !isSubstitutesOpen }
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Substitute Brands (${displaySubstitutes.size})",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Slate900
                            )
                            Icon(
                                imageVector = if (isSubstitutesOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = Slate600
                            )
                        }

                        if (isSubstitutesOpen) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (displaySubstitutes.isEmpty()) {
                                    Text(
                                        text = "No substitute brands found right now.",
                                        fontSize = 12.sp,
                                        color = Slate500
                                    )
                                } else {
                                    displaySubstitutes.forEach { sub ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = sub.name,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Slate800
                                                )
                                                Text(
                                                    text = sub.manufacturer,
                                                    fontSize = 10.sp,
                                                    color = Slate400
                                                )
                                            }
                                            Text(
                                                text = "₹${"%.2f".format(sub.price)}",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = PrimaryBlue
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))
            }
        }

        // Animated Confirmation Toast Banner
        AnimatedVisibility(
            visible = showAddedFeedback,
            enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 60.dp, start = 20.dp, end = 20.dp)
        ) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = AccentGreen),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color.White)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Added $quantity item(s) to Cart!",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                    Text(
                        text = "View Cart ➔",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White,
                        modifier = Modifier.clickable { onCartClick() }
                    )
                }
            }
        }

        // Bottom Bar: Quantity Stepper & Add to Cart Action
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.White)
                .border(1.dp, Slate100)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier
                    .background(Slate50, RoundedCornerShape(14.dp))
                    .border(1.dp, Slate200, RoundedCornerShape(14.dp))
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { if (quantity > 1) quantity-- },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.Default.Remove, contentDescription = "Decrease", modifier = Modifier.size(16.dp))
                }
                Text(
                    text = quantity.toString(),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Slate900,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
                IconButton(
                    onClick = { quantity++ },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Increase", modifier = Modifier.size(16.dp))
                }
            }

            Button(
                onClick = {
                    onAddToCart(medicine, pharmacy, quantity)
                    showAddedFeedback = true
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (showAddedFeedback) AccentGreen else PrimaryBlue
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
            ) {
                if (showAddedFeedback) {
                    Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = "Added to Cart! ✓", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Default.AddShoppingCart, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = "Add to Cart", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun DetailKeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = Slate500,
            modifier = Modifier.weight(0.42f)
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = Slate800,
            modifier = Modifier.weight(0.58f)
        )
    }
}

@Composable
private fun SafetyAdviceRow(label: String, advice: SafetyAdviceDto) {
    val rawSeverity = (advice.severity ?: "").trim().uppercase(Locale.US)
    val badgeLabel = rawSeverity.replace("_", " ").ifBlank { "INFO" }
    val (bg, fg) = when {
        rawSeverity.contains("UNSAFE") -> Color(0xFFFEF2F2) to Color(0xFFB91C1C)
        rawSeverity.contains("CAUTION") -> Color(0xFFFFFBEB) to Color(0xFFB45309)
        rawSeverity.contains("SAFE") -> Color(0xFFECFDF5) to Color(0xFF047857)
        else -> Slate100 to Slate700
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Slate50)
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Slate900
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(bg)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = badgeLabel,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = fg
                )
            }
        }
        advice.description?.takeIf { it.isNotBlank() }?.let { desc ->
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = desc,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = Slate600
            )
        }
    }
}
