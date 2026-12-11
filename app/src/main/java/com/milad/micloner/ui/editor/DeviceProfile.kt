package com.milad.micloner.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.milad.micloner.R
import com.milad.micloner.core.identity.IdentityRegistry
import com.milad.micloner.engine.DeviceCatalog
import com.milad.micloner.engine.DeviceIdentity
import com.milad.micloner.engine.DeviceModel
import com.milad.micloner.ui.components.LtrText

/** The user's device-profile choice: a brand + a model, or a brand with [model] null = random model of that brand. */
data class ProfileChoice(val brand: String, val model: String?)

/** Brand look in the picker: display name, monogram, brand colour, and (v1.4.0) a monochrome logo when one is openly licensed. */
data class BrandLook(val name: String, val mono: String, val color: Color, val onColor: Color = Color.White, val logo: Int? = null)

// Logos: Simple Icons 16.40.0 (CC0-1.0) path data → VectorDrawable (res/drawable/ic_brand_*.xml). Brands Simple Icons does not
// carry (Redmi, POCO, realme, iQOO, Nothing, Tecno, Infinix, itel, HMD, ZTE, nubia) get a styled lettermark instead.
fun brandLook(key: String): BrandLook = when (key) {
    "Samsung" -> BrandLook("Samsung", "S", Color(0xFF1428A0), logo = R.drawable.ic_brand_samsung)
    "Xiaomi" -> BrandLook("Xiaomi", "mi", Color(0xFFFF6900), logo = R.drawable.ic_brand_xiaomi)
    "Redmi" -> BrandLook("Redmi", "R", Color(0xFFE4002B))
    "POCO" -> BrandLook("POCO", "P", Color(0xFFFFD600), Color(0xFF1A1A1A))
    "Huawei" -> BrandLook("Huawei", "HW", Color(0xFFCF0A2C), logo = R.drawable.ic_brand_huawei)
    "Google" -> BrandLook("Google Pixel", "G", Color(0xFF4285F4), logo = R.drawable.ic_brand_google)
    "Nokia" -> BrandLook("Nokia", "N", Color(0xFF005AFF), logo = R.drawable.ic_brand_nokia)
    "HMD" -> BrandLook("HMD", "hmd", Color(0xFF00205B))
    "Honor" -> BrandLook("Honor", "H", Color(0xFF00A3E0), logo = R.drawable.ic_brand_honor)
    "OnePlus" -> BrandLook("OnePlus", "1+", Color(0xFFEB0028), logo = R.drawable.ic_brand_oneplus)
    "Oppo" -> BrandLook("OPPO", "O", Color(0xFF008F5A), logo = R.drawable.ic_brand_oppo)
    "Vivo" -> BrandLook("vivo", "v", Color(0xFF415FFF), logo = R.drawable.ic_brand_vivo)
    "iQOO" -> BrandLook("iQOO", "iQ", Color(0xFF1F2A44))
    "Realme" -> BrandLook("realme", "r", Color(0xFFFFC915), Color(0xFF1C1E2B))
    "Motorola" -> BrandLook("Motorola", "M", Color(0xFF0058A3), logo = R.drawable.ic_brand_motorola)
    "Nothing" -> BrandLook("Nothing", "( )", Color(0xFF111111))
    "Tecno" -> BrandLook("TECNO", "T", Color(0xFF0D47A1))
    "Infinix" -> BrandLook("Infinix", "X", Color(0xFF00C853), Color(0xFF0B1F12))
    "itel" -> BrandLook("itel", "it", Color(0xFFE53935))
    "Sony" -> BrandLook("Sony", "SO", Color(0xFF26282E), logo = R.drawable.ic_brand_sony)
    "Asus" -> BrandLook("Asus", "A", Color(0xFF00539B), logo = R.drawable.ic_brand_asus)
    "ZTE" -> BrandLook("ZTE", "Z", Color(0xFF008ED3))
    "nubia" -> BrandLook("nubia · REDMAGIC", "n", Color(0xFFD7262C))
    else -> BrandLook(key, key.take(1), Color(0xFF3B3F4E))
}

@Composable
fun BrandMonogram(key: String, size: Int = 52) {
    val look = brandLook(key)
    Box(
        Modifier.size(size.dp).clip(CircleShape)
            .background(Brush.linearGradient(listOf(look.color, look.color.copy(alpha = 0.78f)))),
        contentAlignment = Alignment.Center,
    ) {
        if (look.logo != null) {
            Icon(painterResource(look.logo), contentDescription = look.name, tint = look.onColor, modifier = Modifier.size((size * 0.56f).dp))
        } else {
            Text(look.mono, color = look.onColor, fontWeight = FontWeight.Black, fontSize = (size * (if (look.mono.length > 2) 0.26f else 0.36f)).sp,
                style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr), maxLines = 1)
        }
    }
}

/**
 * Full-screen picker: brand grid (colour + monogram) → searchable model list. "Real device" is the default; a brand
 * also offers "Random model of this brand".
 */
@Composable
fun DevicePicker(current: ProfileChoice?, onPick: (ProfileChoice?) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val catalog = remember { runCatching { IdentityRegistry.catalog(context) }.getOrNull() }
    var brand by remember { mutableStateOf(current?.brand) }
    val c = MaterialTheme.colorScheme
    BackHandler { if (brand != null) brand = null else onClose() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Surface(Modifier.fillMaxSize(), color = c.background) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                com.milad.micloner.ui.components.CircleIconButton(R.drawable.ms_arrow_back, stringResource(R.string.back), { if (brand != null) brand = null else onClose() })
                Spacer(Modifier.width(12.dp))
                Text(
                    brand?.let { brandLook(it).name } ?: stringResource(R.string.device_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            if (catalog == null) return@Column
            AnimatedContent(
                targetState = brand,
                transitionSpec = {
                    val forward = targetState != null
                    val dir = if (forward != rtl) 1 else -1
                    (slideInHorizontally(spring(dampingRatio = 0.86f, stiffness = 420f)) { it / 3 * dir } + fadeIn(spring(stiffness = 600f)))
                        .togetherWith(slideOutHorizontally(spring(stiffness = 600f)) { -it / 4 * dir } + fadeOut(spring(stiffness = 900f)))
                },
                label = "picker",
                modifier = Modifier.weight(1f),
            ) { b ->
                if (b == null) BrandGrid(catalog, current, onReal = { onPick(null) }, onBrand = { brand = it })
                else ModelList(catalog, b, current, onPick = { onPick(it) })
            }
        }
    }
}

@Composable
private fun BrandGrid(catalog: DeviceCatalog, current: ProfileChoice?, onReal: () -> Unit, onBrand: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(stringResource(R.string.device_honest), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp, start = 4.dp, end = 4.dp))
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            ChoiceRow(
                selected = current == null,
                title = stringResource(R.string.device_real),
                subtitle = stringResource(R.string.device_real_desc),
                leading = {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(c.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ms_check), null, tint = c.onPrimaryContainer)
                    }
                },
                onClick = onReal,
            )
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(stringResource(R.string.device_pick_brand), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp, start = 4.dp))
        }
        items(catalog.brands, key = { it }) { b -> BrandTile(b, catalog.models[b]?.size ?: 0, current?.brand == b) { onBrand(b) } }
    }
}

@Composable
private fun BrandTile(key: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.93f else 1f, spring(dampingRatio = 0.5f, stiffness = 900f), label = "s")
    val ring by animateColorAsState(if (selected) c.primary else Color.Transparent, spring(stiffness = 900f), label = "r")
    Column(
        Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(24.dp)).background(c.surfaceContainerLow)
            .border(2.dp, ring, RoundedCornerShape(24.dp))
            .clickable(src, indication = androidx.compose.material3.ripple(), onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 6.dp)
            .aspectRatio(0.95f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BrandMonogram(key)
        Spacer(Modifier.height(8.dp))
        Text(brandLook(key).name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(stringResource(R.string.device_models_count, count), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
    }
}

@Composable
private fun ModelList(catalog: DeviceCatalog, brand: String, current: ProfileChoice?, onPick: (ProfileChoice) -> Unit) {
    val c = MaterialTheme.colorScheme
    var q by remember { mutableStateOf("") }
    val all = catalog.models[brand].orEmpty()
    val shown = remember(q, brand) {
        val t = q.trim().lowercase()
        if (t.isEmpty()) all else all.filter { m -> t in m.marketingName.lowercase() || t in m.model.lowercase() || t in m.device.lowercase() }
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                BrandMonogram(brand, 56)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(brandLook(brand).name, style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.device_models_count, all.size), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
        }
        item {
            OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true,
                leadingIcon = { Icon(painterResource(R.drawable.ms_search), null) },
                placeholder = { Text(stringResource(R.string.device_search)) },
                shape = CircleShape, modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            ChoiceRow(
                selected = current?.brand == brand && current.model == null,
                title = stringResource(R.string.device_random_of, brandLook(brand).name),
                subtitle = stringResource(R.string.device_random_desc),
                leading = {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(c.tertiaryContainer), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ms_refresh), null, tint = c.onTertiaryContainer)
                    }
                },
                onClick = { onPick(ProfileChoice(brand, null)) },
            )
        }
        if (shown.isEmpty()) item {
            Text(stringResource(R.string.device_no_match), color = c.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        }
        // v1.4.0: grouped by release year, newest first (the list is already sorted that way).
        shown.groupBy { it.year }.forEach { (year, models) ->
            item(key = "y-$year") {
                Text(
                    year?.toString() ?: stringResource(R.string.device_year_earlier),
                    style = MaterialTheme.typography.titleSmall, color = c.primary, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 2.dp).semantics { heading() },
                )
            }
            items(models, key = { it.marketingName }) { m ->
                ModelRow(m, current?.brand == brand && current.model == m.marketingName) { onPick(ProfileChoice(brand, m.marketingName)) }
            }
        }
    }
}

@Composable
private fun ModelRow(m: DeviceModel, selected: Boolean, onClick: () -> Unit) {
    ChoiceRow(
        selected = selected,
        title = m.marketingName,
        subtitle = listOfNotNull(m.year?.toString(), m.android?.let { "Android $it" } ?: m.os).joinToString(" · ").ifEmpty { null },
        ltrSubtitle = "${m.model} · ${m.device}",
        leading = null,
        onClick = onClick,
    )
}

@Composable
private fun ChoiceRow(
    selected: Boolean,
    title: String,
    subtitle: String?,
    leading: (@Composable () -> Unit)?,
    onClick: () -> Unit,
    ltrSubtitle: String? = null,
) {
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) c.secondaryContainer else c.surfaceContainerLow, spring(stiffness = 900f), label = "bg")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(bg).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { leading(); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant) }
            ltrSubtitle?.let { LtrText(it) }
        }
        AnimatedVisibility(selected, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Icon(painterResource(R.drawable.ms_check), null, tint = c.primary, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

// ---- honest per-field status (research/07 B.3) --------------------------------------------------------------------

enum class FieldStatus(val label: Int) {
    APPLIED(R.string.status_applied), UNIQUE(R.string.status_unique), SHARED(R.string.status_shared),
    HIDDEN(R.string.status_hidden), LSPOSED(R.string.status_lsposed), ZEROED(R.string.status_zeroed),
    NOT_APPLIED(R.string.status_not_applied), REAL(R.string.status_real),
}

class FieldRow(val label: Int, val value: String?, val status: FieldStatus)

/** What each field of the profile really does on THIS phone for THIS clone. Never claims a spoof that does not happen. */
fun fieldRows(identity: DeviceIdentity?, ownKey: Boolean, adIdRemoved: Boolean, targetSdk: Int, sdk: Int = android.os.Build.VERSION.SDK_INT): List<FieldRow> {
    val buildOk = sdk >= 28 && !(sdk >= 37 && targetSdk >= 37)
    val b = identity?.build
    val hw = if (sdk >= 29) FieldStatus.HIDDEN else FieldStatus.LSPOSED
    return listOf(
        FieldRow(R.string.field_build, b?.let { "${it["MANUFACTURER"]} ${it["MODEL"]} (${it["DEVICE"]})\n${it["FINGERPRINT"]}" }, if (buildOk) FieldStatus.APPLIED else FieldStatus.NOT_APPLIED),
        FieldRow(R.string.field_board, b?.let { bb -> if (bb.containsKey("BOARD")) "${bb["BOARD"]} / ${bb["HARDWARE"]}" else null },
            if (b != null && !b.containsKey("BOARD")) FieldStatus.REAL else if (buildOk) FieldStatus.APPLIED else FieldStatus.NOT_APPLIED),
        FieldRow(R.string.field_user_agent, b?.let { "Dalvik/… (Linux; U; Android ${android.os.Build.VERSION.RELEASE}; ${it["MODEL"]} Build/${android.os.Build.ID})" }, if (buildOk) FieldStatus.APPLIED else FieldStatus.NOT_APPLIED),
        FieldRow(R.string.field_android_id, identity?.androidId, if (ownKey) FieldStatus.UNIQUE else FieldStatus.SHARED),
        FieldRow(R.string.field_imei, identity?.imei?.joinToString("  "), hw),
        FieldRow(R.string.field_serial, identity?.serial, hw),
        FieldRow(R.string.field_wifi_mac, identity?.wifiMac, hw),
        FieldRow(R.string.field_bt_mac, identity?.bluetoothMac, hw),
        FieldRow(R.string.field_ad_id, identity?.adId, if (adIdRemoved) FieldStatus.ZEROED else FieldStatus.LSPOSED),
        FieldRow(R.string.field_gsf, identity?.gsfId, FieldStatus.LSPOSED),
        FieldRow(R.string.field_drm, identity?.mediaDrmId?.let { it.take(16) + "…" }, FieldStatus.LSPOSED),
    )
}

@Composable
fun StatusChip(s: FieldStatus) {
    val c = MaterialTheme.colorScheme
    val (bg, fg) = when (s) {
        FieldStatus.APPLIED -> c.primaryContainer to c.onPrimaryContainer
        FieldStatus.UNIQUE -> c.tertiaryContainer to c.onTertiaryContainer
        FieldStatus.HIDDEN, FieldStatus.ZEROED -> c.secondaryContainer to c.onSecondaryContainer
        FieldStatus.SHARED, FieldStatus.NOT_APPLIED -> c.errorContainer to c.onErrorContainer
        FieldStatus.LSPOSED, FieldStatus.REAL -> c.surfaceContainerHighest to c.onSurfaceVariant
    }
    Text(
        stringResource(s.label), color = fg, style = MaterialTheme.typography.labelSmall, maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(bg).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
fun FieldStatusList(rows: List<FieldRow>) {
    val c = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { r ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainer).padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(r.label), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    StatusChip(r.status)
                }
                r.value?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp),
                        color = c.onSurfaceVariant)
                }
            }
        }
    }
}
