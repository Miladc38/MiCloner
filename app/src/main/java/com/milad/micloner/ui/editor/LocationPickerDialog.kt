package com.milad.micloner.ui.editor

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.milad.micloner.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class LocPreset(val name: Int, val lat: Double, val lng: Double)

val LOCATION_PRESETS: List<LocPreset> = listOf(
    LocPreset(R.string.city_tehran, 35.6892, 51.3890),
    LocPreset(R.string.city_mashhad, 36.2972, 59.6067),
    LocPreset(R.string.city_isfahan, 32.6539, 51.6660),
    LocPreset(R.string.city_shiraz, 29.5918, 52.5837),
    LocPreset(R.string.city_tabriz, 38.0800, 46.2919),
    LocPreset(R.string.city_kish, 26.5326, 53.9802),
    LocPreset(R.string.city_qeshm, 26.9581, 56.2719),
    LocPreset(R.string.city_karaj, 35.8400, 50.9391),
    LocPreset(R.string.city_ahvaz, 31.3183, 48.6706),
    LocPreset(R.string.city_qom, 34.6401, 50.8764),
    LocPreset(R.string.city_rasht, 37.2808, 49.5832),
    LocPreset(R.string.city_yazd, 31.8974, 54.3569),
    LocPreset(R.string.city_kerman, 30.2839, 57.0834),
    LocPreset(R.string.city_bandar_abbas, 27.1865, 56.2808),
    LocPreset(R.string.city_istanbul, 41.0082, 28.9784),
    LocPreset(R.string.city_ankara, 39.9334, 32.8597),
    LocPreset(R.string.city_dubai, 25.2048, 55.2708),
    LocPreset(R.string.city_abudhabi, 24.4539, 54.3773),
    LocPreset(R.string.city_doha, 25.2854, 51.5310),
    LocPreset(R.string.city_riyadh, 24.7136, 46.6753),
    LocPreset(R.string.city_muscat, 23.5880, 58.3829),
    LocPreset(R.string.city_baghdad, 33.3152, 44.3661),
    LocPreset(R.string.city_yerevan, 40.1792, 44.4991),
    LocPreset(R.string.city_baku, 40.4093, 49.8671),
    LocPreset(R.string.city_tbilisi, 41.7151, 44.8271),
    LocPreset(R.string.city_kabul, 34.5553, 69.2075),
    LocPreset(R.string.city_london, 51.5074, -0.1278),
    LocPreset(R.string.city_paris, 48.8566, 2.3522),
    LocPreset(R.string.city_berlin, 52.5200, 13.4050),
    LocPreset(R.string.city_frankfurt, 50.1109, 8.6821),
    LocPreset(R.string.city_amsterdam, 52.3676, 4.9041),
    LocPreset(R.string.city_madrid, 40.4168, -3.7038),
    LocPreset(R.string.city_rome, 41.9028, 12.4964),
    LocPreset(R.string.city_vienna, 48.2082, 16.3738),
    LocPreset(R.string.city_zurich, 47.3769, 8.5417),
    LocPreset(R.string.city_stockholm, 59.3293, 18.0686),
    LocPreset(R.string.city_moscow, 55.7558, 37.6173),
    LocPreset(R.string.city_newyork, 40.7128, -74.0060),
    LocPreset(R.string.city_losangeles, 34.0522, -118.2437),
    LocPreset(R.string.city_toronto, 43.6532, -79.3832),
    LocPreset(R.string.city_tokyo, 35.6762, 139.6503),
    LocPreset(R.string.city_seoul, 37.5665, 126.9780),
    LocPreset(R.string.city_singapore, 1.3521, 103.8198),
    LocPreset(R.string.city_bangkok, 13.7563, 100.5018),
    LocPreset(R.string.city_kualalumpur, 3.1390, 101.6869),
    LocPreset(R.string.city_beijing, 39.9042, 116.4074),
    LocPreset(R.string.city_sydney, -33.8688, 151.2093),
)

private data class PlaceSearchResult(val label: String, val lat: Double, val lng: Double)

private sealed interface SearchOutcome {
    data class Ok(val items: List<PlaceSearchResult>) : SearchOutcome
    data object NetworkError : SearchOutcome
}

/** "35.68, 51.38" / "35.68,51.38" / "geo:35.68,51.38" / "…@35.68,51.38,15z" -> the two numbers, else null. */
private fun splitPair(v: String): Pair<String, String>? {
    val m = Regex("(-?\\d{1,3}(?:[.٫]\\d+)?)\\s*[,،]\\s*(-?\\d{1,3}(?:[.٫]\\d+)?)").find(v) ?: return null
    if (!v.contains(',') && !v.contains('،')) return null
    return m.groupValues[1].replace('٫', '.') to m.groupValues[2].replace('٫', '.')
}

/** Only checks NET_CAPABILITY_INTERNET so VPN/proxy/filtered networks aren't falsely treated as offline. */
private fun hasInternetCapability(context: Context): Boolean {
    return runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)
}

private fun appVersionTag(context: Context): String {
    val ver = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "1.0" }
    return "MiCloner/$ver"
}

private suspend fun searchNominatim(query: String, lang: String, userAgent: String): SearchOutcome = withContext(Dispatchers.IO) {
    try {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = URL("https://nominatim.openstreetmap.org/search?format=json&limit=5&accept-language=$lang&q=$encoded")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7_000
            readTimeout = 7_000
            setRequestProperty("User-Agent", "$userAgent (https://github.com/Miladc38/MiCloner)")
        }
        try {
            if (conn.responseCode !in 200..299) return@withContext SearchOutcome.NetworkError
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val arr = JSONArray(body)
            val items = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("display_name").takeIf { it.isNotBlank() } ?: continue
                    val lat = o.optString("lat").toDoubleOrNull() ?: continue
                    val lon = o.optString("lon").toDoubleOrNull() ?: continue
                    add(PlaceSearchResult(name, lat, lon))
                }
            }
            SearchOutcome.Ok(items)
        } finally {
            conn.disconnect()
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        SearchOutcome.NetworkError
    }
}

fun formatCoord(v: Double): String = String.format(Locale.US, "%.4f", v)

@Composable
fun LocationPickerDialog(
    current: Pair<Double, Double>?,
    onDismiss: () -> Unit,
    onOk: (Pair<Double, Double>?) -> Unit,
) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val uaTag = remember(context) { appVersionTag(context) }

    val initialLat = current?.first ?: 35.6892
    val initialLng = current?.second ?: 51.3890

    var lat by remember { mutableStateOf(formatCoord(initialLat)) }
    var lng by remember { mutableStateOf(formatCoord(initialLng)) }
    val la = lat.trim().replace('٫', '.').toDoubleOrNull()
    val ln = lng.trim().replace('٫', '.').toDoubleOrNull()
    val valid = la != null && ln != null && la in -90.0..90.0 && ln in -180.0..180.0

    var cameraLat by remember { mutableStateOf(initialLat) }
    var cameraLng by remember { mutableStateOf(initialLng) }
    var cameraZoom by remember { mutableIntStateOf(12) }
    var cameraSeq by remember { mutableIntStateOf(0) }
    var retryKey by remember { mutableIntStateOf(0) }

    var searchQuery by remember { mutableStateOf("") }
    var searchingOnline by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var onlineResults by remember { mutableStateOf<List<PlaceSearchResult>>(emptyList()) }
    var onlineSearchHint by remember { mutableStateOf<String?>(null) }

    var isOffline by remember { mutableStateOf(!hasInternetCapability(context)) }
    var tileError by remember { mutableStateOf(false) }

    val presetNames = remember(context) {
        LOCATION_PRESETS.map { it to context.getString(it.name) }
    }
    val matchingPresets = remember(searchQuery, presetNames) {
        val q = searchQuery.trim()
        if (q.isEmpty()) presetNames
        else presetNames.filter { (_, label) -> label.contains(q, ignoreCase = true) }
    }

    fun cancelOnlineSearch() {
        searchJob?.cancel()
        searchJob = null
        searchingOnline = false
    }

    fun moveMap(targetLat: Double, targetLng: Double, zoom: Int = 12) {
        cameraLat = targetLat
        cameraLng = targetLng
        cameraZoom = zoom
        cameraSeq++
    }

    fun triggerOnlineSearch() {
        val q = searchQuery.trim()
        if (q.isEmpty()) return
        cancelOnlineSearch()
        if (!hasInternetCapability(context)) {
            onlineResults = emptyList()
            onlineSearchHint = context.getString(R.string.map_search_offline)
            return
        }
        searchingOnline = true
        onlineSearchHint = null
        val lang = if (Locale.getDefault().language == "fa") "fa" else "en"
        searchJob = scope.launch {
            val outcome = searchNominatim(q, lang, uaTag)
            searchingOnline = false
            when (outcome) {
                is SearchOutcome.Ok -> {
                    onlineResults = outcome.items
                    if (outcome.items.isEmpty()) {
                        onlineSearchHint = context.getString(R.string.map_search_no_results)
                    }
                }
                SearchOutcome.NetworkError -> {
                    onlineResults = emptyList()
                    onlineSearchHint = context.getString(R.string.map_search_offline)
                }
            }
        }
    }

    fun retryMap() {
        val online = hasInternetCapability(context)
        isOffline = !online
        tileError = false
        if (online) retryKey++
    }

    DisposableEffect(Unit) {
        onDispose { cancelOnlineSearch() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 760.dp),
            shape = RoundedCornerShape(28.dp),
            color = c.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                Text(
                    stringResource(R.string.opt_fake_location),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = c.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.opt_fake_location_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = {
                        searchQuery = it
                        onlineSearchHint = null
                        if (it.isBlank()) {
                            cancelOnlineSearch()
                            onlineResults = emptyList()
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape,
                    placeholder = { Text(stringResource(R.string.map_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(painterResource(R.drawable.ms_search), null) },
                    trailingIcon = {
                        when {
                            searchingOnline -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            searchQuery.isNotBlank() -> Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { triggerOnlineSearch() }) {
                                    Icon(painterResource(R.drawable.ms_search), stringResource(R.string.map_search_action), Modifier.size(18.dp))
                                }
                                IconButton(onClick = {
                                    cancelOnlineSearch()
                                    searchQuery = ""
                                    onlineResults = emptyList()
                                    onlineSearchHint = null
                                }) {
                                    Icon(painterResource(R.drawable.ms_close), stringResource(R.string.cancel), Modifier.size(18.dp))
                                }
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { triggerOnlineSearch() }),
                )

                if (onlineResults.isNotEmpty() || onlineSearchHint != null) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = c.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 140.dp),
                    ) {
                        if (onlineResults.isNotEmpty()) {
                            LazyColumn {
                                items(onlineResults) { r ->
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                cancelOnlineSearch()
                                                lat = formatCoord(r.lat)
                                                lng = formatCoord(r.lng)
                                                onlineResults = emptyList()
                                                onlineSearchHint = null
                                                moveMap(r.lat, r.lng, 13)
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                    ) {
                                        Text(
                                            r.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = c.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.4f))
                                }
                            }
                        } else {
                            Text(
                                onlineSearchHint.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = c.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(matchingPresets, key = { it.first.name }) { (p, label) ->
                        val picked = la != null && ln != null &&
                            kotlin.math.abs(la - p.lat) < 0.001 && kotlin.math.abs(ln - p.lng) < 0.001
                        FilterChip(
                            selected = picked,
                            onClick = {
                                cancelOnlineSearch()
                                lat = formatCoord(p.lat)
                                lng = formatCoord(p.lng)
                                onlineResults = emptyList()
                                onlineSearchHint = null
                                moveMap(p.lat, p.lng, 12)
                            },
                            label = { Text(label) },
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                val showOfflineCard = isOffline || tileError
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(248.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(c.surfaceContainer)
                        .border(1.dp, c.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!showOfflineCard) {
                        NativeOsmMapView(
                            selectedLat = la ?: initialLat,
                            selectedLng = ln ?: initialLng,
                            cameraLat = cameraLat,
                            cameraLng = cameraLng,
                            cameraZoom = cameraZoom,
                            cameraSeq = cameraSeq,
                            retryKey = retryKey,
                            userAgent = uaTag,
                            modifier = Modifier.fillMaxSize(),
                            onPick = { pLat, pLng ->
                                lat = formatCoord(pLat)
                                lng = formatCoord(pLng)
                            },
                            onAllTilesFailed = {
                                if (!hasInternetCapability(context)) {
                                    isOffline = true
                                } else {
                                    tileError = true
                                }
                            },
                            onAnyTileLoaded = {
                                tileError = false
                                isOffline = false
                            },
                        )
                    }

                    if (showOfflineCard) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(c.surfaceContainerLow)
                                .padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                painterResource(R.drawable.ms_public),
                                contentDescription = null,
                                tint = c.primary.copy(alpha = 0.72f),
                                modifier = Modifier.size(44.dp),
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                stringResource(R.string.map_offline_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = c.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.map_offline_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = c.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(14.dp))
                            OutlinedButton(
                                onClick = { retryMap() },
                                shape = CircleShape,
                            ) {
                                Icon(painterResource(R.drawable.ms_refresh), null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.retry))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = lat,
                        onValueChange = { v ->
                            splitPair(v)?.let {
                                lat = it.first; lng = it.second
                                val pa = it.first.toDoubleOrNull(); val pn = it.second.toDoubleOrNull()
                                if (pa != null && pn != null) moveMap(pa, pn, 13)
                            } ?: run { lat = v }
                        },
                        label = { Text(stringResource(R.string.loc_latitude), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = lng,
                        onValueChange = { v ->
                            splitPair(v)?.let {
                                lat = it.first; lng = it.second
                                val pa = it.first.toDoubleOrNull(); val pn = it.second.toDoubleOrNull()
                                if (pa != null && pn != null) moveMap(pa, pn, 13)
                            } ?: run { lng = v }
                        },
                        label = { Text(stringResource(R.string.loc_longitude), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (current != null) {
                        TextButton(onClick = { onOk(null) }) {
                            Text(stringResource(R.string.loc_clear), color = c.error)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    TextButton(onClick = { onOk(la!! to ln!!) }, enabled = valid) {
                        Text(stringResource(R.string.loc_ok), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
