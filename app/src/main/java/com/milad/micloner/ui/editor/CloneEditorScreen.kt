package com.milad.micloner.ui.editor

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.animateContentSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.first
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableIntStateOf
import com.milad.micloner.R
import com.milad.micloner.core.CloneParams
import com.milad.micloner.core.IconRenderer
import com.milad.micloner.core.IconShape
import com.milad.micloner.core.IconStyle
import com.milad.micloner.engine.CompatScanner
import com.milad.micloner.engine.ManifestTweaks
import com.milad.micloner.engine.PackageNames
import com.milad.micloner.ui.EditorSource
import com.milad.micloner.ui.LocalGraph
import com.milad.micloner.ui.components.LtrText
import com.milad.micloner.ui.components.SectionCard
import com.milad.micloner.ui.components.SwitchRow
import com.milad.micloner.ui.theme.Brand
import com.milad.micloner.ui.theme.LocalMiExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// v1.4.0: vivid palette (1.3's muted tones looked washed out) + a full colour picker behind the rainbow swatch.
private val SWATCHES: List<Color?> = listOf<Color?>(null) + VIVID_SWATCHES
private val BADGE_SWATCHES = VIVID_SWATCHES

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CloneEditorScreen(
    source: EditorSource,
    onBack: () -> Unit,
    onStarted: () -> Unit,
) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val records by graph.clones.clones.collectAsState(emptyList())
    val info by produceState<SourceInfo?>(null, source) {
        value = withContext(Dispatchers.IO) { EditorLoader.load(graph, context, source) }
    }
    val c = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize().background(c.background)) {
        // Top bar
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            com.milad.micloner.ui.components.CircleIconButton(R.drawable.ms_arrow_back, stringResource(R.string.back), onBack)
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(if (source is EditorSource.Rebuild) R.string.editor_update_title else R.string.editor_title),
                style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f),
            )
            // v1.5.0 #83: APK info & signature of the source (installed original or picked file)
            var apkInfoOpen by remember { mutableStateOf(false) }
            info?.let { si ->
                com.milad.micloner.ui.components.CircleIconButton(R.drawable.ms_verified_user, stringResource(R.string.ai_button), { apkInfoOpen = true })
                if (apkInfoOpen) com.milad.micloner.ui.clones.ApkInfoSheet(si.label, si.apks) { apkInfoOpen = false }
            }
        }
        val src = info
        if (src == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            return@Column
        }
        EditorBody(src, records.isNotEmpty() || true, onStarted, scope, onBack)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EditorBody(
    src: SourceInfo,
    @Suppress("UNUSED_PARAMETER") ready: Boolean,
    onStarted: () -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
    onBack: () -> Unit = {},
) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val record = src.record
    val records by graph.clones.clones.collectAsState(emptyList())

    val index = remember(src) { record?.index ?: EditorLoader.nextIndex(graph, src.packageName, records) }
    // v1.3: no number in the clone's name by default ("Next Movie", not "Next Movie 1"); toggle adds it.
    var addNumber by remember(src) { mutableStateOf(false) }
    var label by remember(src) { mutableStateOf(record?.label ?: src.label) }
    // v1.3: compatible (same-length) package name for new clones, default on when the name allows it
    val isNew = record == null
    val compatEligible = remember(src) { com.milad.micloner.engine.CompatPackageName.eligible(src.packageName) }
    var compatName by remember(src) { mutableStateOf(isNew && compatEligible) }
    val compatPkg = remember(src, records) { com.milad.micloner.core.CloneNaming.compatible(graph, src.packageName, records.mapTo(HashSet()) { it.clonePackage }) }
    var pkg by remember(src) { mutableStateOf(record?.clonePackage ?: (if (compatName) compatPkg else null) ?: PackageNames.cloneName(src.packageName, index)) }
    var deep by remember(src) { mutableStateOf(record?.deepRewrite ?: false) }  // v1.7.1: minimal by default
    var linkMode by remember(src) { mutableIntStateOf(record?.linkMode ?: ManifestTweaks.LINKS_STRIP_VERIFIED) }
    val ownKey = remember(src) { record?.let { it.keyId != null } ?: true }
    var ownKeyNew by remember(src) { mutableStateOf(true) }
    var patchNative by remember(src) { mutableStateOf(record?.patchNativeLibs ?: false) }
    var profileChoice by remember(src) { mutableStateOf<ProfileChoice?>(null) }
    var identity by remember(src) { mutableStateOf<com.milad.micloner.engine.DeviceIdentity?>(null) }
    var identityBusy by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    // v1.3 clone-menu options (research/08): new clones get the new defaults, old clones keep what they had
    var opts by remember(src) { mutableStateOf(record?.let { com.milad.micloner.core.CloneOptions.fromJson(it.optionsJson) ?: com.milad.micloner.core.CloneOptions.LEGACY } ?: com.milad.micloner.core.CloneOptions.NEW) }
    val scan by produceState<com.milad.micloner.engine.ManifestScan?>(null, src) {
        value = withContext(Dispatchers.IO) { com.milad.micloner.engine.ManifestScan.scan(src.apks) }
    }
    var askNewIdentity by remember { mutableStateOf(false) }
    LaunchedEffect(src) {
        if (record != null) {
            val id = withContext(Dispatchers.IO) {
                record.identityJson?.let(com.milad.micloner.engine.DeviceIdentity::fromJson)
                    ?: com.milad.micloner.core.identity.IdentityRegistry.readFromApk(context, record.clonePackage)
            }
            if (id != null) { identity = id; profileChoice = ProfileChoice(id.brandKey, if (id.randomModel) null else id.marketingName) }
        }
    }
    val initialStyle = remember(src) { IconStyle.fromJson(record?.styleJson) ?: IconStyle() }
    var style by remember(src) { mutableStateOf(initialStyle) }
    val settings by graph.settings.settings.collectAsState(com.milad.micloner.data.AppSettings())
    val groups by graph.groups.groups.collectAsState(emptyList())
    val userPresets by graph.presets.presets.collectAsState(emptyList())
    var count by remember(src) { mutableIntStateOf(1) }
    var baseName by remember(src) { mutableStateOf(src.label) }
    var distinctColors by remember(src) { mutableStateOf(true) }
    var lock by remember(src) { mutableStateOf(record?.lock) }
    var groupId by remember(src) { mutableStateOf(record?.groupId) }
    var askPin by remember { mutableStateOf(false) }
    var bioUnavailable by remember { mutableStateOf(false) }
    var savePreset by remember { mutableStateOf(false) }
    val batch = record == null && count > 1
    var custom by remember(src) { mutableStateOf<Bitmap?>(null) }
    var cropSource by remember { mutableStateOf<Bitmap?>(null) }
    var pickerFor by remember { mutableStateOf<String?>(null) }
    var removed by remember(src) { mutableStateOf(record?.removedPermissions?.toSet() ?: emptySet()) }
    var disableBackup by remember(src) { mutableStateOf(record?.disableBackup ?: false) }
    var stripDebug by remember(src) { mutableStateOf(record?.stripDebuggable ?: true) }
    var recents by remember(src) { mutableStateOf(record?.excludeFromRecents ?: false) }
    var orientation by remember(src) { mutableStateOf(record?.forceOrientation) }
    var resizeable by remember(src) { mutableStateOf(record?.resizeable ?: false) }
    var dataHelper by remember(src) { mutableStateOf(record?.dataHelper ?: true) }
    val dataHelperSupported = android.os.Build.VERSION.SDK_INT >= 28
    fun applyTemplate(t: com.milad.micloner.data.CloneTemplate) {
        com.milad.micloner.core.CloneOptions.fromJson(t.optionsJson)?.let { opts = it }
        IconStyle.fromJson(t.styleJson)?.let { style = it }
        TemplateFlags.fromJson(t.flagsJson)?.let { f ->
            removed = f.removed.filter { it in src.permissions }.toSet(); disableBackup = f.disableBackup; stripDebug = f.stripDebug
            recents = f.recents; orientation = f.orientation; resizeable = f.resizeable; dataHelper = f.dataHelper
        }
    }
    // S3: a new clone starts from the default template, when one is set
    LaunchedEffect(src, settings.defaultTemplate) {
        val id = settings.defaultTemplate
        if (record == null && id != null) graph.templates.templates.first().firstOrNull { it.id == id }?.let { applyTemplate(it) }
    }
    var needInstallPermission by remember { mutableStateOf(false) }
    // v2.2.0: another clone is being built — ask before startBatch() stops it
    var busyWith by remember { mutableStateOf<String?>(null) }
    var previewOpen by remember { mutableStateOf(false) }
    var showCompatSheet by remember { mutableStateOf(false) }
    var bottomBarPx by remember { mutableIntStateOf(0) }
    // v1.7.2: one clean cloning method. A new clone's engine is picked automatically by a read-only pre-scan
    // (Repackage, or Loader for apps whose code must stay untouched); an existing clone keeps its own engine.
    var pendingStart by remember { mutableStateOf(false) }
    val loaderAvailable = EngineMode.loaderAvailable
    var adviceScanning by remember(src) { mutableStateOf(record == null) }
    val advice by produceState<com.milad.micloner.engine.EngineAdvisor.Advice?>(null, src, record) {
        if (record != null) { adviceScanning = false; return@produceState }
        value = withContext(Dispatchers.IO) {
            runCatching {
                val sig = com.milad.micloner.engine.EngineAdvisor.signals(src.apks, src.packageName)
                com.milad.micloner.engine.EngineAdvisor.advise(sig, loaderAvailable)
            }.getOrNull()
        }
        adviceScanning = false
    }
    val effectiveEngine = EngineMode.effective(record?.optionsJson?.let(com.milad.micloner.core.CloneOptions::fromJson)?.loader, advice)
    val density = androidx.compose.ui.platform.LocalDensity.current

    val recordIcon = remember(record) {
        record?.iconFile?.let { runCatching { android.graphics.BitmapFactory.decodeFile(it) }.getOrNull() }
    }
    val sourceBitmap: Bitmap? = custom ?: if (style.shape == IconShape.ORIGINAL) src.maskedBitmap
        // v1.5.0 #63: with a designed background only the adaptive foreground is drawn over it
        else if (style.designedBackground) (src.foregroundBitmap ?: src.fullBleedBitmap ?: src.maskedBitmap)
        else (src.fullBleedBitmap ?: src.maskedBitmap)
    val iconTouched = custom != null || style != IconStyle() || recordIcon != null
    val preview by produceState<Bitmap?>(null, sourceBitmap, style, recordIcon) {
        value = withContext(Dispatchers.Default) {
            if (recordIcon != null && custom == null && style == initialStyle) recordIcon
            else sourceBitmap?.let { IconRenderer.render(it, style) }
        }
    }
    val accent by produceState(c.primary, src) {
        value = withContext(Dispatchers.Default) {
            src.maskedBitmap?.let { b -> Palette.from(b).generate().let { p -> p.getVibrantColor(p.getDominantColor(c.primary.toArgb())) } }
                ?.let { Color(it) } ?: c.primary
        }
    }
    val compat by produceState<CompatScanner.Report?>(null, src) {
        // v1.4.3: only the warning chip waits for this scan (reads every dex); bounded so it can never hang
        val job = kotlinx.coroutines.CoroutineScope(Dispatchers.IO).async {
            runCatching { CompatScanner.scan(src.apks, src.label) }.onFailure { android.util.Log.w("MiClonerPerf", "compat scan ${src.packageName}: $it") }.getOrNull()
        }
        value = try { kotlinx.coroutines.withTimeoutOrNull(45_000) { job.await() } } finally { job.cancel() }
    }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch {
            cropSource = withContext(Dispatchers.IO) {
                runCatching {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, i, _ ->
                        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val maxSide = maxOf(i.size.width, i.size.height)
                        if (maxSide > 1600) d.setTargetSampleSize(maxSide / 1600 + 1)
                    }
                }.getOrNull()
            }
        }
    }

    val labelError = label.isBlank()
    val pkgTaken = pkg != record?.clonePackage && (graph.apps.isInstalled(pkg) || records.any { it.clonePackage == pkg })
    val pkgError = !batch && (!PackageNames.isValid(pkg) || pkg == src.packageName || pkgTaken)

    // Batch clone: N free clone numbers, each with its own number badge and (optionally) its own colour.
    val batchIndices = remember(count, records, src) {
        if (record != null || count <= 1) emptyList() else {
            val taken = records.mapTo(HashSet()) { it.clonePackage }
            val out = ArrayList<Int>(); var i = 1
            while (out.size < count) {
                val p = PackageNames.cloneName(src.packageName, i)
                if (p !in taken && !graph.apps.isInstalled(p)) out += i
                i++
            }
            out
        }
    }
    // v1.3.1: a badge only when the user wants numbers (name number or the Icon badge switch)
    fun batchBadge(idx: Int): Int? = if (addNumber || style.badge != null) idx else null
    fun batchStyle(k: Int, n: Int, idx: Int): IconStyle =
        if (distinctColors) style.copy(
            badge = batchBadge(idx),
            tint = com.milad.micloner.core.batchColor(k, n),
            tintStrength = if (style.tint != null) style.tintStrength else 0.42f,
            badgeColor = com.milad.micloner.core.batchColor(k, n, 0.78f, 0.62f),
        ) else style.copy(badge = batchBadge(idx))
    val batchPreviews by produceState(emptyList<Bitmap>(), sourceBitmap, style, batchIndices, distinctColors) {
        value = withContext(Dispatchers.Default) {
            val srcBmp = sourceBitmap ?: return@withContext emptyList()
            batchIndices.take(PREVIEW_MAX).mapIndexed { k, idx -> IconRenderer.render(srcBmp, batchStyle(k, batchIndices.size, idx), 128) }
        }
    }

    val useOwnKey = if (isNew) ownKeyNew else ownKey
    fun regenerate(choice: ProfileChoice?) {
        identity = null
        if (choice == null || batch) return
        identityBusy = true
        scope.launch {
            identity = withContext(Dispatchers.IO) {
                runCatching { com.milad.micloner.core.identity.IdentityRegistry.generate(graph, choice.brand, choice.model, exceptPackage = record?.clonePackage) }.getOrNull()
            }
            identityBusy = false
        }
    }
    fun v13(p: CloneParams): CloneParams = p.copy(
        deepRewrite = deep,
        ownKey = useOwnKey,
        keyId = record?.keyId,
        identityJson = if (batch) null else identity?.toJson(),
        profileBrand = if (batch || identity == null) profileChoice?.brand else null,
        profileModel = if (batch || identity == null) profileChoice?.model else null,
        patchNativeLibs = patchNative,
        // v1.7.0: a new clone's engine decides loader mode (Auto / Loader); an update keeps the clone's own engine
        options = opts.copy(loader = effectiveEngine == EngineMode.MODE_LOADER || (opts.browserSignIn && EngineMode.loaderAvailable)),
    )

    fun tweaks() = ManifestTweaks(
        linkMode = linkMode,
        disableBackup = disableBackup,
        stripDebuggable = stripDebug,
        excludeFromRecents = recents,
        forceOrientation = orientation,
        resizeable = if (resizeable) true else null,
    )

    fun start(force: Boolean = false) {
        // the automatic engine choice needs the pre-scan; the build starts the moment it is done
        if (record == null && adviceScanning) { pendingStart = true; return }
        if (!force) graph.coordinator.runningLabel()?.let { busyWith = it; return }
        if (!graph.installer.canRequestInstalls) { needInstallPermission = true; return }
        if (lock == com.milad.micloner.data.CloneRecord.LOCK_PIN && settings.lockPin == null) { askPin = true; return }
        if (batch) {
            val srcBmp = sourceBitmap
            val n = batchIndices.size
            val indices = batchIndices
            val name = baseName.trim().ifEmpty { src.label }
            val t = tweaks()
            scope.launch {
                // Icons are rendered one by one while the queue runs (flat memory for any count).
                val list = withContext(Dispatchers.IO) {
                    val base = srcBmp?.let { graph.coordinator.saveBatchBase(it) }
                    val taken = records.mapTo(HashSet()) { it.clonePackage }
                    indices.mapIndexed { k, idx ->
                        val st = batchStyle(k, n, idx)
                        val compat = if (compatName && compatEligible) com.milad.micloner.core.CloneNaming.compatible(graph, src.packageName, taken) else null
                        val cpkg = compat ?: PackageNames.cloneName(src.packageName, idx)
                        taken += cpkg
                        CloneParams(
                            sourcePackage = src.packageName, sourceLabel = src.label, sourceApks = src.apks,
                            sourceVersionCode = src.versionCode, sourceVersionName = src.versionName,
                            clonePackage = cpkg, index = idx, compatName = compat != null,
                            // v1.5.0 #65: a base name with {placeholders} is a template
                            label = if (name.contains('{')) com.milad.micloner.engine.NameTemplate.render(name, com.milad.micloner.core.nameVars(src.label, idx, src.versionName, group = groups.firstOrNull { it.id == groupId }?.name))
                                else if (addNumber) "$name ${toLocalDigits(idx)}" else name,
                            icon = if (base == null) srcBmp?.let { IconRenderer.render(it, st) } else null,
                            iconBase = base,
                            removedPermissions = removed, tweaks = t, fromFile = src.fromFile,
                            groupId = groupId, lock = lock, styleJson = st.copy(adaptive = st.adaptive && custom == null).toJson(), dataHelper = dataHelper,
                        ).let(::v13)
                    }
                }
                graph.coordinator.startBatch(list, com.milad.micloner.core.BatchKind.CREATE)
                onStarted()
            }
            return
        }
        val finalIcon: Bitmap? = if (iconTouched) preview else null
        graph.coordinator.start(
            v13(CloneParams(
                sourcePackage = src.packageName,
                sourceLabel = src.label,
                sourceApks = src.apks,
                sourceVersionCode = src.versionCode,
                sourceVersionName = src.versionName,
                clonePackage = pkg.trim(),
                index = index,
                label = label.trim(),
                icon = finalIcon,
                removedPermissions = removed,
                tweaks = tweaks(),
                fromFile = src.fromFile,
                isUpdate = record != null,
                groupId = groupId,
                lock = lock,
                styleJson = style.copy(adaptive = style.adaptive && custom == null).toJson(),
                dataHelper = dataHelper,
                compatName = isNew && compatName && pkg.trim().length == src.packageName.length,
            ))
        )
        onStarted()
    }
    LaunchedEffect(pendingStart, adviceScanning) { if (pendingStart && !adviceScanning) { pendingStart = false; start() } }

    val editorJump = remember { EditorJump() }
    androidx.compose.runtime.CompositionLocalProvider(LocalEditorJump provides editorJump) {
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = with(density) { bottomBarPx.toDp() }.coerceAtLeast(120.dp) + 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            LauncherPreview(src, preview, label, accent)
            // v1.5.0 #71 search every option by name
            EditorSearchBar(editorJump)

            // v1.3.1: one calm amber line instead of the big red card; details + Sandbox live in the sheet
            val compatVisible = compat?.takeIf { it.risks.isNotEmpty() && settings.showCompatWarnings && src.packageName !in settings.compatMuted }
            AnimatedVisibility(compatVisible != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                compatVisible?.let { CompatChip(it.risks.size) { showCompatSheet = true } }
            }

            run {
            // ---- how many (new clones only) — v1.3.1: back at the top, compact ---------------------------------------------------
            if (record == null) {
                Surface(shape = MaterialTheme.shapes.large, color = c.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.animateContentSize().padding(start = 18.dp, end = 10.dp, top = 10.dp, bottom = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ms_content_copy), null, tint = c.primary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.batch_count), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(if (addNumber) R.string.batch_count_desc_numbered else R.string.batch_count_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        }
                        Spacer(Modifier.width(12.dp))
                        CountField(count) { count = it.coerceAtLeast(1) }
                    }
                    // Gentle heads-up for big batches: storage + time (+ taps when Shizuku isn't available).
                    val shizukuStatus by com.milad.micloner.installer.Privileged.status.collectAsState()
                    val perCloneBytes = remember(src) { src.apks.sumOf { it.length() } }
                    AnimatedVisibility(count > BIG_BATCH || (count > 1 && shizukuStatus != com.milad.micloner.installer.ShizukuBridge.Status.READY),
                        enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        Surface(color = if (count > BIG_BATCH) LocalMiExtras.current.saffron.copy(alpha = 0.2f) else c.surfaceContainerHigh,
                            shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                            Column(Modifier.padding(14.dp)) {
                                if (count > BIG_BATCH) {
                                    val free = remember { runCatching { android.os.StatFs(context.filesDir.path).availableBytes }.getOrDefault(0L) }
                                    Text(stringResource(R.string.batch_big_title, toLocalDigits(count)), style = MaterialTheme.typography.titleSmall)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        stringResource(R.string.batch_big_body,
                                            android.text.format.Formatter.formatShortFileSize(context, perCloneBytes * count),
                                            android.text.format.Formatter.formatShortFileSize(context, free),
                                            toLocalDigits(((count * 25) / 60).coerceAtLeast(1))),
                                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                                    )
                                }
                                if (count > 1 && shizukuStatus != com.milad.micloner.installer.ShizukuBridge.Status.READY) {
                                    if (count > BIG_BATCH) Spacer(Modifier.height(6.dp))
                                    Text(stringResource(R.string.batch_taps_hint, toLocalDigits(count)), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    AnimatedVisibility(batch, enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = 400f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        Column {
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(
                                value = baseName, onValueChange = { baseName = it },
                                label = { Text(stringResource(R.string.batch_base_name)) },
                                supportingText = { Text(stringResource(R.string.batch_names_hint, if (addNumber) "${baseName.trim()} ${toLocalDigits(batchIndices.firstOrNull() ?: 1)}" else baseName.trim())) },
                                singleLine = true, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth(),
                            )
                            NameTemplateChips(baseName, onPick = { baseName = it })
                            SwitchRow(stringResource(R.string.name_add_number), stringResource(R.string.name_add_number_desc), addNumber, { addNumber = it }, R.drawable.ms_edit)
                            SwitchRow(stringResource(R.string.batch_colors), stringResource(R.string.batch_colors_desc), distinctColors, { distinctColors = it }, R.drawable.ms_palette)
                            Spacer(Modifier.height(4.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                                items(batchPreviews.size) { k ->
                                    Image(batchPreviews[k].asImageBitmap(), null, Modifier.size(52.dp).animateItem())
                                }
                                if (batchIndices.size > batchPreviews.size && batchPreviews.isNotEmpty()) item {
                                    Box(Modifier.size(52.dp).clip(CircleShape).background(c.secondaryContainer), contentAlignment = Alignment.Center) {
                                        Text("+" + toLocalDigits(batchIndices.size - batchPreviews.size), style = MaterialTheme.typography.labelMedium, color = c.onSecondaryContainer)
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }


            // ---- v1.3 quick presets (they only set switches) ------------------------------------
            OptionPresetRow(
                active = { pr -> presetActive(pr, opts, removed, src.permissions, disableBackup) },
                onApply = { pr ->
                    val r = applyPreset(pr, opts, src.permissions)
                    opts = r.options
                    removed = removed + r.addRemoved
                    r.disableBackup?.let { disableBackup = it }
                    if (r.ownKey == true && isNew) ownKeyNew = true
                    android.widget.Toast.makeText(context, R.string.preset_applied, android.widget.Toast.LENGTH_SHORT).show()
                },
            )

            // ---- v1.5.0 #2 per-app recipe ("Recommended for this app") ----------------------------
            val recipe = remember(src) { com.milad.micloner.core.Recipe.forPackage(context, src.packageName) }
            recipe?.let { rc -> EditorAnchor("recipe") { RecipeCard(rc, opts, { opts = it }) } }

            com.milad.micloner.ui.components.FirstRunHint("editor", R.string.hint_editor, Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            // ---- v1.4.0 S3: templates (apply / save current / default for new clones) ----------------
            TemplatesChip(
                snapshot = {
                    com.milad.micloner.data.CloneTemplate(
                        id = java.util.UUID.randomUUID().toString(), name = "", optionsJson = opts.toJson(), styleJson = style.toJson(),
                        flagsJson = TemplateFlags(removed, disableBackup, stripDebug, recents, orientation, resizeable, dataHelper).toJson(),
                    )
                },
                onApply = { t -> applyTemplate(t) },
                modifier = Modifier.padding(horizontal = 20.dp),
            )

            // ---- name -------------------------------------------------------------------------
            AnimatedVisibility(!batch, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            EditorAnchor("name") {
            SectionCard(stringResource(R.string.section_name), icon = R.drawable.ms_tune) {
                if (record == null) {
                    SwitchRow(stringResource(R.string.name_add_number), stringResource(R.string.name_add_number_desc), addNumber, { on ->
                        addNumber = on
                        // v1.3.1: the number badge follows "Add number to name" (it can still be changed in Icon)
                        style = style.copy(badge = if (on) index else null)
                        val suffix = " " + toLocalDigits(index)
                        label = if (on) (if (label.endsWith(suffix)) label else label.trimEnd() + suffix) else label.removeSuffix(suffix)
                    }, R.drawable.ms_edit)
                    Spacer(Modifier.height(4.dp))
                }
                OutlinedTextField(
                    value = label, onValueChange = { label = it },
                    label = { Text(stringResource(R.string.field_label)) },
                    isError = labelError,
                    supportingText = if (labelError) ({ Text(stringResource(R.string.label_empty_error)) }) else null,
                    singleLine = true, shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                )
                // v1.5.0 #65 name templates → rendered straight into the name
                NameTemplateChips(null, onPick = { t ->
                    label = com.milad.micloner.engine.NameTemplate.render(t, com.milad.micloner.core.nameVars(src.label, index, src.versionName, group = groups.firstOrNull { it.id == groupId }?.name))
                })
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pkg, onValueChange = { pkg = it.filter { ch -> !ch.isWhitespace() } },
                    label = { Text(stringResource(R.string.field_package)) },
                    isError = pkgError,
                    // v1.7.3 #6: the original package stays visible while the clone's package is edited
                    // v1.7.5 #7: one line — the original package (left-to-right) on one side, a small "Clone #N" chip on the other
                    supportingText = {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            if (pkgError) Text(stringResource(R.string.package_error), modifier = Modifier.weight(1f), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            else Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.pkg_original_label), maxLines = 1)
                                Spacer(Modifier.width(4.dp))
                                Text(src.packageName, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr), modifier = Modifier.weight(1f, fill = false))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.clone_number_chip, toLocalDigits(index)), maxLines = 1,
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 8.dp, vertical = 2.dp))
                        }
                    },
                    singleLine = true, shape = MaterialTheme.shapes.medium,
                    enabled = record == null,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            }

            }
            // ---- group ------------------------------------------------------------------------
            if (groups.isNotEmpty()) {
                SectionCard(stringResource(R.string.group_section), icon = R.drawable.ms_folder_open) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = groupId == null, onClick = { groupId = null }, label = { Text(stringResource(R.string.group_none)) }, shape = CircleShape)
                        groups.forEach { g ->
                            FilterChip(
                                selected = groupId == g.id, onClick = { groupId = g.id },
                                label = { Text(g.name) }, shape = CircleShape,
                                leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(Color(g.color))) },
                            )
                        }
                    }
                }
            }

            // ---- icon -------------------------------------------------------------------------
            EditorAnchor("icon") {
            SectionCard(stringResource(R.string.section_icon), icon = R.drawable.ms_palette) {
                Text(stringResource(R.string.presets), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                PresetRow(
                    src = src,
                    custom = custom,
                    index = index,
                    current = style,
                    userPresets = userPresets,
                    onApply = { style = it },
                    onSave = { savePreset = true },
                    onDelete = { id -> scope.launch { graph.presets.remove(id) } },
                )
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.icon_shape), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                ShapePicker(style.shape, src.maskedBitmap) { style = style.copy(shape = it) }
                // v1.3.1 S9: launcher-shaped (adaptive) output with a themed-icon layer
                AnimatedVisibility(style.shape == IconShape.ORIGINAL && custom == null && src.icon is android.graphics.drawable.AdaptiveIconDrawable,
                    enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    SwitchRow(stringResource(R.string.icon_adaptive), stringResource(R.string.icon_adaptive_desc), style.adaptive,
                        { style = style.copy(adaptive = it) }, R.drawable.ms_layers)
                }
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.icon_color), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                val iconCols = remember(src) { iconColors(src.maskedBitmap) }
                SwatchRow(listOf<Color?>(null) + iconCols + VIVID_SWATCHES, style.tint?.let { Color(it) }, onCustom = { pickerFor = "tint" }) { col ->
                    style = style.copy(tint = col?.toArgb())
                }
                AnimatedVisibility(style.tint != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    LabeledSlider(stringResource(R.string.icon_tint_strength), style.tintStrength, 0.1f..0.9f) {
                        style = style.copy(tintStrength = it)
                    }
                }
                LabeledSlider(stringResource(R.string.icon_hue), style.hue, -180f..180f, valueText = "${style.hue.toInt()}°") {
                    style = style.copy(hue = it)
                }
                LabeledSlider(stringResource(R.string.icon_saturation), style.saturation, 0f..2f, valueText = "${(style.saturation * 100).toInt()}%") {
                    style = style.copy(saturation = it)
                }
                // v1.5.0 #62 brightness / contrast
                LabeledSlider(stringResource(R.string.icon_brightness), style.brightness, -0.5f..0.5f, valueText = signedPct(style.brightness)) {
                    style = style.copy(brightness = if (kotlin.math.abs(it) < 0.02f) 0f else it)
                }
                LabeledSlider(stringResource(R.string.icon_contrast), style.contrast, -0.5f..0.5f, valueText = signedPct(style.contrast)) {
                    style = style.copy(contrast = if (kotlin.math.abs(it) < 0.02f) 0f else it)
                }
                // v1.5.0 #63 background designer (behind shaped icons and in launcher-shaped / themed output)
                BackgroundDesigner(style, enabled = style.shape != IconShape.ORIGINAL || (custom == null && src.icon is android.graphics.drawable.AdaptiveIconDrawable && style.adaptive),
                    onChange = { style = it }, onPick = { pickerFor = it })
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = style.flipH, onClick = { style = style.copy(flipH = !style.flipH) },
                        label = { Text(stringResource(R.string.icon_flip_h)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ms_flip), null, Modifier.size(18.dp)) },
                        shape = CircleShape,
                    )
                    FilterChip(
                        selected = style.flipV, onClick = { style = style.copy(flipV = !style.flipV) },
                        label = { Text(stringResource(R.string.icon_flip_v)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ms_flip), null, Modifier.size(18.dp).graphicsLayer { rotationZ = 90f }) },
                        shape = CircleShape,
                    )
                }
                Spacer(Modifier.height(8.dp))
                SwitchRow(
                    title = stringResource(R.string.icon_badge), subtitle = null,
                    checked = style.hasBadge,
                    onChange = { on -> style = style.copy(badge = if (on) index else null, badgeText = null) },
                )
                AnimatedVisibility(style.hasBadge, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Column {
                        // v1.5.0 #61 number or text / emoji
                        BadgeKindRow(style, index) { style = it }
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (style.badgeText == null) { Stepper(style.badge ?: index) { style = style.copy(badge = it) }; Spacer(Modifier.width(16.dp)) }
                            SwatchRow(BADGE_SWATCHES, Color(style.badgeColor), allowNone = false, onCustom = { pickerFor = "badge" }) { col ->
                                style = style.copy(badgeColor = (col ?: Brand.Firouzeh).toArgb())
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        shape = CircleShape,
                    ) {
                        Icon(painterResource(R.drawable.ms_image), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.icon_gallery))
                    }
                    // v1.4.0 S8: icon pack → crop dialog (same pipeline as a gallery picture)
                    var iconPackOpen by remember { mutableStateOf(false) }
                    FilledTonalButton(onClick = { iconPackOpen = true }, shape = CircleShape) {
                        Icon(painterResource(R.drawable.ms_grid_view), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.ip_button))
                    }
                    if (iconPackOpen) IconPackDialog(src.packageName, onDismiss = { iconPackOpen = false }) { b -> iconPackOpen = false; cropSource = b }
                    if (custom != null || style != initialStyle) {
                        TextButton(onClick = { custom = null; style = initialStyle }) {
                            Text(stringResource(R.string.icon_reset))
                        }
                    }
                }
            }

            }
            // ---- 2. lock --------------------------------------------------------------------------
            // v1.7.5 #12: a lock type that needs a follow-up step is chosen only once that step succeeded — PIN only
            // after Mi Cloner's PIN is set, fingerprint only when this phone can verify one (else the choice stays as it was)
            LockCard(lock = lock, hasPin = settings.lockPin != null, onChange = { l ->
                when {
                    l == com.milad.micloner.data.CloneRecord.LOCK_PIN && settings.lockPin == null -> askPin = true
                    l == com.milad.micloner.data.CloneRecord.LOCK_BIOMETRIC && !com.milad.micloner.core.FollowUp.canVerifyUser(context) -> bioUnavailable = true
                    else -> {
                        lock = l
                        if (l != null && opts.calcDisguise) opts = opts.copy(calcDisguise = false)
                    }
                }
            })
            // ---- v1.7.5 #8: Compatibility | Compatibility & sign-in side by side, under the app lock ----------------
            run {
                val signinOn = listOf(opts.browserSignIn, opts.bypassSignatureCheck, opts.removePairipLicense, opts.bypassRootDetection, opts.disablePlayIntegrity, opts.spoofInstaller, opts.hideDevOptions, opts.hideVpn, opts.hideMockLocation, opts.singleProcess, opts.optionalDeps, opts.ignoreCrashes, opts.localActivities, opts.grantAllPerms, opts.mapsApiKey.isNotBlank()).count { it }
                val onCompat: (Boolean) -> Unit = { on ->
                    compatName = on
                    if (isNew) pkg = (if (on) compatPkg else null) ?: PackageNames.cloneName(src.packageName, index)
                }
                val protectedApp = compat?.level == CompatScanner.Level.HIGH
                val cChanged = compatChanged(isNew, compatEligible, compatName, deep, useOwnKey, patchNative, opts.dropAbis, stripDebug)
                SectionPair(
                    PairPart("compat", stringResource(R.string.section_compat), R.drawable.ms_layers, cChanged,
                        stringResource(if (cChanged) R.string.compat_summary_custom else R.string.compat_summary_default)) {
                        CompatibilityContent(isNew, compatEligible, compatName, onCompat, deep, { deep = it }, useOwnKey, { ownKeyNew = it },
                            patchNative, { patchNative = it }, protectedApp, opts.dropAbis, { opts = opts.copy(dropAbis = it) }, stripDebug, { stripDebug = it })
                    },
                    PairPart("signin", stringResource(R.string.bsi_section), R.drawable.ms_account_circle, signinOn > 0,
                        if (signinOn == 0) stringResource(R.string.bsi_summary_off) else pluralStringResource(R.plurals.bsi_summary_on, signinOn, toLocalDigits(signinOn))) {
                    SwitchRow(stringResource(R.string.bsi_option), stringResource(R.string.bsi_option_desc), opts.browserSignIn,
                        { opts = opts.copy(browserSignIn = it) }, enabled = EngineMode.loaderAvailable)
                    // v1.8.0 bypass the app's own signature self-check (needs the helper, Android 9+)
                    SwitchRow(stringResource(R.string.sig_bypass), stringResource(R.string.sig_bypass_desc), opts.bypassSignatureCheck,
                        { opts = opts.copy(bypassSignatureCheck = it) }, enabled = EngineMode.loaderAvailable)
                    // v1.9.0 remove Google Play licensing / stamp (PairIP license tier) — pure manifest edit, no helper needed
                    SwitchRow(stringResource(R.string.pairip_remove), stringResource(R.string.pairip_remove_desc), opts.removePairipLicense,
                        { opts = opts.copy(removePairipLicense = it) })
                    // v1.9.6 bypass client-side root detection (RootBeer + common isRooted/isJailBroken checks)
                    SwitchRow(stringResource(R.string.root_bypass), stringResource(R.string.root_bypass_desc), opts.bypassRootDetection,
                        { opts = opts.copy(bypassRootDetection = it) })
                    // v2.8.0 #11 disable client-side Play Integrity
                    SwitchRow(stringResource(R.string.opt_play_integrity_off), stringResource(R.string.opt_play_integrity_off_desc), opts.disablePlayIntegrity,
                        { opts = opts.copy(disablePlayIntegrity = it) }, enabled = !opts.manifestOnly)
                    androidx.compose.animation.AnimatedVisibility(opts.disablePlayIntegrity && !opts.manifestOnly) {
                        SmallChip(stringResource(R.string.opt_play_integrity_off_warn), warn = true)
                    }
                    // v2.8.0 #1 spoof installer source
                    SwitchRow(stringResource(R.string.opt_spoof_installer), stringResource(R.string.opt_spoof_installer_desc), opts.spoofInstaller,
                        { opts = opts.copy(spoofInstaller = it) }, enabled = !opts.manifestOnly)
                    androidx.compose.animation.AnimatedVisibility(opts.spoofInstaller && !opts.manifestOnly) {
                        androidx.compose.material3.OutlinedTextField(
                            value = opts.installerPkg,
                            onValueChange = { opts = opts.copy(installerPkg = it.trim().take(120)) },
                            label = { Text(stringResource(R.string.opt_installer_pkg)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
                        )
                    }
                    // v2.6.2 dex-level stealth checks (no root / no Shizuku; skipped in manifest-only mode)
                    SwitchRow(stringResource(R.string.opt_hide_dev_options), stringResource(R.string.opt_hide_dev_options_desc), opts.hideDevOptions,
                        { opts = opts.copy(hideDevOptions = it) }, enabled = !opts.manifestOnly)
                    androidx.compose.animation.AnimatedVisibility(opts.hideDevOptions && !opts.manifestOnly) {
                        SmallChip(stringResource(R.string.opt_dex_stealth_warn), warn = true)
                    }
                    SwitchRow(stringResource(R.string.opt_hide_vpn), stringResource(R.string.opt_hide_vpn_desc), opts.hideVpn,
                        { opts = opts.copy(hideVpn = it) }, enabled = !opts.manifestOnly)
                    androidx.compose.animation.AnimatedVisibility(opts.hideVpn && !opts.manifestOnly) {
                        SmallChip(stringResource(R.string.opt_hide_vpn_warn), warn = true)
                    }
                    SwitchRow(stringResource(R.string.opt_hide_mock_location), stringResource(R.string.opt_hide_mock_location_desc), opts.hideMockLocation,
                        { opts = opts.copy(hideMockLocation = it) }, enabled = !opts.manifestOnly)
                    androidx.compose.animation.AnimatedVisibility(opts.hideMockLocation && !opts.manifestOnly) {
                        SmallChip(stringResource(R.string.opt_dex_stealth_warn), warn = true)
                    }
                    SwitchRow(stringResource(R.string.opt_single_process), stringResource(R.string.opt_single_process_desc), opts.singleProcess,
                        { opts = opts.copy(singleProcess = it) })
                    SwitchRow(stringResource(R.string.opt_optional_deps), stringResource(R.string.opt_optional_deps_desc), opts.optionalDeps,
                        { opts = opts.copy(optionalDeps = it) })
                    SwitchRow(stringResource(R.string.opt_ignore_crashes), stringResource(R.string.opt_ignore_crashes_desc), opts.ignoreCrashes,
                        { opts = opts.copy(ignoreCrashes = it) })
                    SwitchRow(stringResource(R.string.opt_local_activities), stringResource(R.string.opt_local_activities_desc), opts.localActivities,
                        { opts = opts.copy(localActivities = it) })
                    // v1.7.5 #12: granting at install goes through Shizuku / root — it can be turned on only when that is connected
                    val privReady = com.milad.micloner.installer.Privileged.status.collectAsState().value == com.milad.micloner.installer.ShizukuBridge.Status.READY
                    SwitchRow(stringResource(R.string.opt_grant_all_perms),
                        stringResource(R.string.opt_grant_all_perms_desc) + if (!privReady) "\n" + stringResource(R.string.fu_needs_shizuku) else "",
                        opts.grantAllPerms, { opts = opts.copy(grantAllPerms = it) }, enabled = privReady || opts.grantAllPerms)
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = opts.mapsApiKey, onValueChange = { opts = opts.copy(mapsApiKey = it.take(80).filter { ch -> ch.isLetterOrDigit() || ch == '-' || ch == '_' }) },
                        label = { Text(stringResource(R.string.opt_maps_key)) },
                        supportingText = { Text(stringResource(R.string.opt_maps_key_desc)) },
                        singleLine = true, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
                    )
                    },
                )
            }
            // ---- v1.5.0 #38 / #39: lock inside the clone + calculator disguise ---------------------------
            val calcName = stringResource(R.string.calc_name)
            InAppLockSection(opts, { opts = it },
                onUseCalculatorLook = {
                    label = calcName
                    if (batch) baseName = calcName
                    custom = calculatorIcon(); style = IconStyle()
                    android.widget.Toast.makeText(context, R.string.calc_look_applied, android.widget.Toast.LENGTH_SHORT).show()
                },
                onDisguiseOn = { lock = null },
            )

            // ---- 3–8. v1.3 option sections (research/08 §3) -------------------------------------------
            HomeMenusSection(opts, { opts = it }, scan, deep, recents, { recents = it }, linkMode, { linkMode = it })
            PrivacySection(opts, { opts = it }, scan, src.permissions, removed, onToggleGroup = { group, on ->
                val req = group.filter { it in src.permissions }
                removed = if (on) removed + req else removed - req.toSet()
            }, top = {
                AdsQuickCard(if (src.fromFile) null else src.packageName, src.apks.firstOrNull()?.path, opts) { opts = it }
                TrackersQuickCard(if (src.fromFile) null else src.packageName, src.apks.firstOrNull()?.path, opts) { opts = it }
            })
            NetworkSection(opts, { opts = it }, scan, linkMode, { linkMode = it }, src.permissions, removed) { group, on ->
                val req = group.filter { it in src.permissions }
                removed = if (on) removed + req else removed - req.toSet()
            }
            DisplaySection(opts, { opts = it }, scan, orientation, { orientation = it }, resizeable, { resizeable = it })
            BehaviourSection(opts) { opts = it }
            StorageSection(opts, { opts = it }, dataHelper && dataHelperSupported, dataHelperSupported, { dataHelper = it }, disableBackup, { disableBackup = it })
            BatterySection(opts, { opts = it }, scan, record?.clonePackage?.takeIf { graph.apps.isInstalled(it) })
            // ---- 9. permissions ---------------------------------------------------------------------
            val shizukuNow by com.milad.micloner.installer.Privileged.status.collectAsState()
            PermissionsCard(
                perms = src.permissions,
                removed = removed,
                revoked = opts.revokePerms,
                shizukuReady = shizukuNow == com.milad.micloner.installer.ShizukuBridge.Status.READY,
                onChoice = { p, ch ->
                    removed = if (ch == PermChoice.REMOVE) removed + p else removed - p
                    opts = opts.copy(revokePerms = if (ch == PermChoice.REVOKE) opts.revokePerms + p else opts.revokePerms - p)
                },
                changedExtra = opts.samePermissions || opts.denyOps.isNotEmpty(),
            ) {
                val installedClone = record?.clonePackage?.takeIf { graph.apps.isInstalled(it) }
                PermissionExtras(opts, { opts = it }, installedClone) { perm ->
                    installedClone != null && runCatching {
                        context.packageManager.getPackageInfo(installedClone, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions?.contains(perm) == true
                    }.getOrDefault(false)
                }
                if (installedClone != null && com.milad.micloner.installer.Privileged.ready && record != null) {
                    TextButton(onClick = {
                        scope.launch(Dispatchers.IO) {
                            com.milad.micloner.core.PostInstall.apply(graph, installedClone, record.sourcePackage, opts, com.milad.micloner.core.CloneOptions.fromJson(record.optionsJson))
                            withContext(Dispatchers.Main) { android.widget.Toast.makeText(context, R.string.reapply_done, android.widget.Toast.LENGTH_SHORT).show() }
                        }
                    }) { Text(stringResource(R.string.reapply)) }
                }
            }

            // ---- 10. device identity ----------------------------------------------------------------
            DeviceProfileCard(
                choice = profileChoice, identity = identity, busy = identityBusy, batch = batch, isNew = isNew,
                rows = fieldRows(identity, useOwnKey, AD_ID in removed, src.targetSdk),
                onChoose = { showPicker = true },
                onNewIdentity = { if (isNew) regenerate(profileChoice) else askNewIdentity = true },
            )

            // ---- v1.4.0: clone method (research/11) + component editor / tracker scan (#26, #8) ------
            CloneMethodSection(opts) { opts = it }
            ComponentsSection(if (src.fromFile) null else src.packageName, src.apks.firstOrNull()?.path, opts) { opts = it }

            // ---- 12. v1.3.1 version & SDK (Apktool M style quick edit) -----------------------------
            val installedCloneCode = remember(record) {
                record?.clonePackage?.let { cp ->
                    runCatching { context.packageManager.getPackageInfo(cp, 0).let { if (android.os.Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong() } }.getOrNull()
                }
            }
            var versionRetry by remember(src) { mutableIntStateOf(0) }
            val versionState by VersionInfoLoad.rememberState(src, versionRetry)
            VersionSdkSection(opts, { opts = it }, versionState, { versionRetry++ }, installedCloneCode,
                onUninstallClone = record?.clonePackage?.takeIf { installedCloneCode != null }?.let { cp ->
                    {
                        // v2.3.0 uninstalled from here to install an older version: keep the record (not auto-removed)
                        com.milad.micloner.core.CloneAutoRemove.forgetInstalled(context, cp)
                        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_DELETE, android.net.Uri.parse("package:$cp"))) }
                    }
                })
            } // run

        }

        // ---- primary action, fixed at the bottom ------------------------------------------------
        // (lock card is placed inside the scroll column above, see LockCard)
        // v1.3.1: measured, so the scroll content always ends above it; short soft scrim + solid base so text never shows through
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .onSizeChanged { bottomBarPx = it.height }
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.28f to c.background.copy(alpha = 0.94f), 0.45f to c.background, 1f to c.background))
                .navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 12.dp),
        ) {
            val enabled = !labelError && !pkgError && preview != null || (!labelError && !pkgError && src.maskedBitmap == null)
            Row(verticalAlignment = Alignment.CenterVertically) {
            // v1.5.0 #73: "What will change" — a dry run of the plan step before building
            run {
            androidx.compose.material3.FilledTonalIconButton(
                onClick = { previewOpen = true }, enabled = enabled, modifier = Modifier.size(60.dp), shape = CircleShape,
            ) { Icon(painterResource(R.drawable.ms_fact_check), stringResource(R.string.wc_title)) }
            Spacer(Modifier.width(10.dp))
            }
            Button(
                onClick = { start() },  // v1.3.1: compatibility never blocks cloning
                enabled = enabled && !pendingStart,
                modifier = Modifier.weight(1f).height(60.dp),
                shape = CircleShape,
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp, pressedElevation = 1.dp),
                colors = ButtonDefaults.buttonColors(containerColor = c.tertiary, contentColor = c.onTertiary),
            ) {
                if (pendingStart) androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), color = c.onTertiary, strokeWidth = 2.5.dp)
                else Icon(painterResource(R.drawable.ms_content_copy), null, Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    when {
                        record != null -> stringResource(R.string.update_button)
                        batch -> stringResource(R.string.batch_button, toLocalDigits(count))
                        else -> stringResource(R.string.clone_button)
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            }
        }
    }
    } // LocalEditorJump

    if (previewOpen) {
        val firstIdx = batchIndices.firstOrNull() ?: index
        BuildPreviewSheet(
            input = PreviewInput(
                sources = src.apks, sourceLabel = src.label,
                label = if (batch) baseName.trim().ifEmpty { src.label } else label.trim(),
                sourcePackage = src.packageName,
                newPackage = if (batch) PackageNames.cloneName(src.packageName, firstIdx) else pkg.trim(),
                deep = deep && !opts.manifestOnly, iconChanged = iconTouched || batch, newKey = useOwnKey && (isNew || record?.keyId == null),
                isUpdate = record != null, count = if (batch) batchIndices.size else 1, removedPermissions = removed.size,
                opts = opts, base = record?.let { com.milad.micloner.core.CloneOptions.fromJson(it.optionsJson) } ?: com.milad.micloner.core.CloneOptions.NEW,
                disableBackup = disableBackup, stripDebug = stripDebug, recents = recents, orientation = orientation != null, resizeable = resizeable,
                identity = if (batch) null else identity?.let { listOfNotNull(it.brandKey, if (it.randomModel) null else it.marketingName).joinToString(" ") },
            ),
            buttonLabel = when {
                record != null -> stringResource(R.string.update_button)
                batch -> stringResource(R.string.batch_button, toLocalDigits(count))
                else -> stringResource(R.string.clone_button)
            },
            onDismiss = { previewOpen = false },
            onConfirm = { previewOpen = false; start() },
        )
    }

    if (askPin) {
        androidx.compose.ui.window.Dialog(onDismissRequest = {
            askPin = false
            // cancelled: the PIN lock is not chosen (a build that waited for the PIN does not start either)
            if (settings.lockPin == null && lock == com.milad.micloner.data.CloneRecord.LOCK_PIN) lock = null
        }) {
            Surface(shape = RoundedCornerShape(32.dp), color = c.surfaceContainerLow) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    com.milad.micloner.ui.components.SetPinFlow(
                        title = stringResource(R.string.lock_set_pin),
                        confirmTitle = stringResource(R.string.lock_confirm_pin),
                        mismatch = stringResource(R.string.lock_pin_mismatch),
                        onDone = { p ->
                            scope.launch { graph.settings.setLockPin(com.milad.micloner.core.PinHash.make(p)) }
                            askPin = false
                            lock = com.milad.micloner.data.CloneRecord.LOCK_PIN
                            if (opts.calcDisguise) opts = opts.copy(calcDisguise = false)
                        },
                    )
                }
            }
        }
    }
    if (bioUnavailable) com.milad.micloner.ui.components.BiometricUnavailableDialog { bioUnavailable = false }
    if (savePreset) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { savePreset = false },
            icon = { Icon(painterResource(R.drawable.ms_palette), null) },
            title = { Text(stringResource(R.string.preset_save_title)) },
            text = {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(24) }, singleLine = true,
                    label = { Text(stringResource(R.string.preset_name)) }, shape = MaterialTheme.shapes.medium,
                )
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    val st = style.copy(badge = if (style.badge != null) 1 else null)
                    scope.launch { graph.presets.add(name.trim(), st.toJson()) }
                    savePreset = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton({ savePreset = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (showPicker) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showPicker = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            DevicePicker(profileChoice, onPick = { ch ->
                showPicker = false
                if (ch != profileChoice || identity == null) { profileChoice = ch; regenerate(ch) }
            }, onClose = { showPicker = false })
        }
    }
    if (askNewIdentity) {
        AlertDialog(
            onDismissRequest = { askNewIdentity = false },
            icon = { Icon(painterResource(R.drawable.ms_refresh), null) },
            title = { Text(stringResource(R.string.device_new_identity)) },
            text = { Text(stringResource(R.string.device_new_identity_body)) },
            confirmButton = { Button({ askNewIdentity = false; regenerate(profileChoice) }) { Text(stringResource(R.string.device_new_identity)) } },
            dismissButton = { TextButton({ askNewIdentity = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    pickerFor?.let { which ->
        ColorPickerDialog(
            initial = when (which) { "badge" -> Color(style.badgeColor); "bg1" -> Color(style.backdrop); "bg2" -> Color(style.bgColor2); else -> style.tint?.let { Color(it) } ?: VIVID_SWATCHES[5] },
            iconBitmap = src.maskedBitmap, allowAlpha = which == "tint",
            onDismiss = { pickerFor = null },
            onPick = { col ->
                val solid = col.copy(alpha = 1f).toArgb()
                style = when (which) {
                    "badge" -> style.copy(badgeColor = solid)
                    "bg1" -> style.copy(backdrop = solid)
                    "bg2" -> style.copy(bgColor2 = solid)
                    else -> style.copy(tint = col.toArgb())
                }
                pickerFor = null
            },
        )
    }
    cropSource?.let { bmp ->
        CropDialog(bmp, style.shape, onDismiss = { cropSource = null }, onCropped = { b, sh -> custom = b; style = style.copy(shape = sh); cropSource = null })
    }
    busyWith?.let { running ->
        AlertDialog(
            onDismissRequest = { busyWith = null },
            icon = { Icon(painterResource(R.drawable.ms_warning), null) },
            title = { Text(stringResource(R.string.busy_title)) },
            text = { Text(stringResource(R.string.busy_body, running)) },
            confirmButton = { TextButton({ busyWith = null; start(force = true) }) { Text(stringResource(R.string.busy_replace)) } },
            dismissButton = { Button({ busyWith = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (needInstallPermission) {
        AlertDialog(
            onDismissRequest = { needInstallPermission = false },
            icon = { Icon(painterResource(R.drawable.ms_lock), null) },
            title = { Text(stringResource(R.string.allow_install_title)) },
            text = { Text(stringResource(R.string.allow_install_body)) },
            confirmButton = {
                Button(onClick = {
                    needInstallPermission = false
                    runCatching { context.startActivity(graph.installer.unknownSourcesSettingsIntent()) }
                }) { Text(stringResource(R.string.allow_install_button)) }
            },
            dismissButton = { TextButton({ needInstallPermission = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (showCompatSheet) compat?.let { rep ->
        CompatSheet(rep, onDismiss = { showCompatSheet = false },
            onMute = { scope.launch { graph.settings.muteCompat(src.packageName, true) } })
    }
}

fun toLocalDigits(n: Int): String = String.format(java.util.Locale.getDefault(), "%d", n)

/** Mini home screen: the original and its twin side by side, on a lapis wallpaper. */
@Composable
private fun LauncherPreview(src: SourceInfo, preview: Bitmap?, label: String, accent: Color) {
    val bounce = remember { Animatable(1f) }
    LaunchedEffect(preview) {
        if (preview != null) { bounce.snapTo(0.9f); bounce.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 600f)) }
    }
    val glow by animateColorAsState(accent, spring(stiffness = 200f), label = "glow")
    Box(
        Modifier.fillMaxWidth().height(232.dp).clip(RoundedCornerShape(32.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF2B3F94), Brand.LapisDeep, Color(0xFF0B1030))))
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                Brush.radialGradient(listOf(glow.copy(alpha = 0.55f), Color.Transparent), center = Offset(size.width * 0.5f, size.height * 0.55f), radius = size.width * 0.55f),
                radius = size.width * 0.55f, center = Offset(size.width * 0.5f, size.height * 0.55f),
            )
            drawCircle(Color.White.copy(alpha = 0.05f), radius = size.width * 0.35f, center = Offset(size.width * 0.9f, size.height * 0.05f))
        }
        // fake status bar
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.preview_title), color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.weight(1f))
            repeat(3) { i ->
                Box(Modifier.padding(start = 4.dp).size(if (i == 2) 14.dp else 6.dp, 6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.7f)))
            }
        }
        Row(
            Modifier.align(Alignment.Center).padding(top = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(44.dp),
            verticalAlignment = Alignment.Top,
        ) {
            LauncherCell(label = src.label, dim = true) {
                src.maskedBitmap?.let {
                    androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.size(64.dp))
                }
            }
            LauncherCell(label = label.ifBlank { " " }, dim = false) {
                Box(Modifier.graphicsLayer { scaleX = bounce.value; scaleY = bounce.value }) {
                    Crossfade(preview, animationSpec = spring(stiffness = 1600f), label = "icon") { b ->
                        if (b != null) androidx.compose.foundation.Image(b.asImageBitmap(), null, Modifier.size(64.dp))
                        else Box(Modifier.size(64.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun LauncherCell(label: String, dim: Boolean, icon: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(92.dp).graphicsLayer { alpha = if (dim) 0.72f else 1f }) {
        icon()
        Spacer(Modifier.height(8.dp))
        Text(
            label, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelLarge.merge(
                TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.5f), Offset(0f, 2f), 6f), fontSize = 13.sp)
            ),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ShapePicker(selected: IconShape, original: Bitmap?, onSelect: (IconShape) -> Unit) {
    val c = MaterialTheme.colorScheme
    val names = mapOf(
        IconShape.ORIGINAL to R.string.shape_original, IconShape.SQUIRCLE to R.string.shape_squircle,
        IconShape.CIRCLE to R.string.shape_circle, IconShape.COOKIE to R.string.shape_cookie,
        IconShape.SUNNY to R.string.shape_sunny, IconShape.CLOVER to R.string.shape_clover,
        IconShape.GEM to R.string.shape_gem, IconShape.ARCH to R.string.shape_arch,
        IconShape.SQUARE to R.string.shape_square, IconShape.ROUNDED_SQUARE to R.string.shape_rounded_square,
        IconShape.TEARDROP to R.string.shape_teardrop, IconShape.CYLINDER to R.string.shape_cylinder,
        IconShape.PEBBLE to R.string.shape_pebble, IconShape.HEART to R.string.shape_heart,
    )
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(IconShape.entries) { s ->
            val sel = s == selected
            val size by animateDpAsState(if (sel) 52.dp else 44.dp, spring(dampingRatio = 0.5f, stiffness = 800f), label = "sz")
            val col by animateColorAsState(if (sel) c.primary else c.secondaryContainer, spring(stiffness = 1600f), label = "c")
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable { onSelect(s) }.padding(6.dp),
            ) {
                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                    if (s == IconShape.ORIGINAL) {
                        if (original != null) androidx.compose.foundation.Image(original.asImageBitmap(), null, Modifier.size(size))
                        else Box(Modifier.size(size).clip(RoundedCornerShape(30)).background(col))
                        if (sel) Box(Modifier.size(size + 6.dp).border(2.dp, c.primary, CircleShape))
                    } else {
                        Box(Modifier.size(size).clip(iconComposeShape(s)).background(col))
                    }
                }
                Text(stringResource(names.getValue(s)), style = MaterialTheme.typography.labelSmall,
                    color = if (sel) c.primary else c.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SwatchRow(colors: List<Color?>, selected: Color?, allowNone: Boolean = true, onCustom: (() -> Unit)? = null, onSelect: (Color?) -> Unit) {
    val c = MaterialTheme.colorScheme
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (onCustom != null) item {
            // rainbow "custom colour" swatch → full colour picker
            Box(
                Modifier.size(38.dp).clip(CircleShape)
                    .background(Brush.sweepGradient(listOf(Color(0xFFFF1744), Color(0xFFFFEA00), Color(0xFF00E676), Color(0xFF00E5FF), Color(0xFF2979FF), Color(0xFFD500F9), Color(0xFFFF1744))))
                    .clickable(onClick = onCustom),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.92f)), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ms_colorize), stringResource(R.string.cp_title), tint = Color(0xFF111318), modifier = Modifier.size(14.dp))
                }
            }
        }
        items(colors.filter { allowNone || it != null }) { col ->
            val sel = col?.toArgb() == selected?.toArgb()
            val ring by animateDpAsState(if (sel) 3.dp else 0.dp, spring(dampingRatio = 0.5f, stiffness = 800f), label = "r")
            Box(
                Modifier.size(38.dp).clip(CircleShape)
                    .border(ring, c.onSurface, CircleShape)
                    .padding(if (sel) 5.dp else 0.dp)
                    .clip(CircleShape)
                    .background(col ?: c.surfaceContainerHighest)
                    .clickable { onSelect(col) },
                contentAlignment = Alignment.Center,
            ) {
                if (col == null) {
                    Canvas(Modifier.size(20.dp)) {
                        drawLine(c.onSurfaceVariant, Offset(0f, size.height), Offset(size.width, 0f), strokeWidth = 4f)
                    }
                }
            }
        }
    }
}

@Composable
private fun LabeledSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float>, valueText: String? = null, onChange: (Float) -> Unit) {
    Column(Modifier.padding(top = 8.dp)) {
        Row {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            if (valueText != null) LtrText(valueText)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

private const val PREVIEW_MAX = 24
private const val BIG_BATCH = 50

/** Number field with − / + buttons; no upper limit (batch clone). */
@Composable
private fun CountField(value: Int, onChange: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    var text by remember { mutableStateOf(value.toString()) }
    LaunchedEffect(value) { if (text.toIntOrNull() != value) text = value.toString() }
    Row(
        Modifier.clip(CircleShape).background(c.secondaryContainer).padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = { onChange((value - 1).coerceAtLeast(1)) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("−", style = MaterialTheme.typography.titleLarge) }
        androidx.compose.foundation.text.BasicTextField(
            value = text,
            onValueChange = { raw ->
                val digits = raw.map { ch -> if (ch in '۰'..'۹') '0' + (ch - '۰') else if (ch in '٠'..'٩') '0' + (ch - '٠') else ch }.filter { it.isDigit() }.joinToString("").take(4)
                text = digits
                digits.toIntOrNull()?.let { if (it >= 1) onChange(it) }
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(color = c.onSecondaryContainer, textAlign = androidx.compose.ui.text.style.TextAlign.Center, textDirection = TextDirection.Ltr),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(c.primary),
            modifier = Modifier.width(56.dp),
        )
        TextButton(onClick = { onChange(value + 1) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("+", style = MaterialTheme.typography.titleLarge) }
    }
}

@Composable
private fun Stepper(value: Int, max: Int = 99, onChange: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.clip(CircleShape).background(c.secondaryContainer).padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = { onChange((value - 1).coerceAtLeast(1)) }) { Text("−", style = MaterialTheme.typography.titleLarge) }
        Text(toLocalDigits(value), style = MaterialTheme.typography.titleMedium, color = c.onSecondaryContainer)
        TextButton(onClick = { onChange((value + 1).coerceAtMost(max)) }) { Text("+", style = MaterialTheme.typography.titleLarge) }
    }
}

/** One-tap icon presets: built-ins first, then the user's own, then "save current style". */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PresetRow(
    src: SourceInfo,
    custom: Bitmap?,
    index: Int,
    current: IconStyle,
    userPresets: List<com.milad.micloner.data.StylePreset>,
    onApply: (IconStyle) -> Unit,
    onSave: () -> Unit,
    onDelete: (String) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    data class P(val key: String, val name: String, val style: IconStyle, val userId: String?)
    val builtIns = com.milad.micloner.core.BuiltInPreset.entries.map { P(it.name, stringResource(it.nameRes), it.style(index), null) }
    val mine = userPresets.mapNotNull { up ->
        IconStyle.fromJson(up.styleJson)?.let { st -> P(up.id, up.name, if (st.badge != null) st.copy(badge = index) else st, up.id) }
    }
    val all = builtIns + mine
    val previews by produceState(emptyMap<String, Bitmap>(), all.map { it.key to it.style }, custom) {
        value = withContext(Dispatchers.Default) {
            all.associate { p ->
                val base = custom ?: if (p.style.shape == IconShape.ORIGINAL) src.maskedBitmap else (src.fullBleedBitmap ?: src.maskedBitmap)
                p.key to (base?.let { IconRenderer.render(it, p.style, 112) })
            }.filterValues { it != null }.mapValues { it.value!! }
        }
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
        items(all.size, key = { all[it].key }) { i ->
            val p = all[i]
            val selected = current == p.style
            val ring by androidx.compose.animation.animateColorAsState(if (selected) c.primary else Color.Transparent, spring(stiffness = 900f), label = "ring")
            val scale by androidx.compose.animation.core.animateFloatAsState(if (selected) 1.06f else 1f, spring(dampingRatio = 0.5f, stiffness = 700f), label = "s")
            Column(
                Modifier.width(76.dp).clip(RoundedCornerShape(20.dp))
                    .combinedClickable(
                        onClick = { onApply(p.style) },
                        onLongClick = p.userId?.let { id -> {
                            onDelete(id)
                            android.widget.Toast.makeText(context, R.string.preset_deleted, android.widget.Toast.LENGTH_SHORT).show()
                        } },
                    )
                    .padding(vertical = 6.dp)
                    .animateItem(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(60.dp).graphicsLayer { scaleX = scale; scaleY = scale }
                        .border(2.dp, ring, RoundedCornerShape(18.dp)).padding(4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val b = previews[p.key]
                    if (b != null) Image(b.asImageBitmap(), null, Modifier.size(52.dp))
                    else Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(c.surfaceContainerHighest))
                    if (p.userId != null) Box(Modifier.align(Alignment.TopEnd).size(8.dp).clip(CircleShape).background(c.tertiary))
                }
                Spacer(Modifier.height(4.dp))
                Text(p.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (selected) c.primary else c.onSurfaceVariant)
            }
        }
        item(key = "save") {
            Column(
                Modifier.width(76.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onSave).padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(60.dp).padding(4.dp).clip(RoundedCornerShape(16.dp)).border(1.5.dp, c.outlineVariant, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center,
                ) { Icon(painterResource(R.drawable.ms_add), null, tint = c.primary) }
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.preset_save), style = MaterialTheme.typography.labelSmall, maxLines = 1, color = c.primary)
            }
        }
    }
}

/** Launch lock: off / biometric (with screen-lock fallback) / Mi Cloner PIN, with honest limits. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LockCard(lock: String?, hasPin: Boolean, onChange: (String?) -> Unit) {
    val c = MaterialTheme.colorScheme
    SectionCard(stringResource(R.string.lock_section), icon = R.drawable.ms_lock) {
        val opts = listOf<Pair<String?, Int>>(
            null to R.string.lock_off,
            com.milad.micloner.data.CloneRecord.LOCK_BIOMETRIC to R.string.lock_biometric,
            com.milad.micloner.data.CloneRecord.LOCK_PIN to R.string.lock_pin,
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            opts.forEachIndexed { i, (v, res) ->
                SegmentedButton(
                    selected = lock == v, onClick = { onChange(v) },
                    shape = SegmentedButtonDefaults.itemShape(i, opts.size),
                ) { Text(stringResource(res), maxLines = 1, style = MaterialTheme.typography.labelMedium) }
            }
        }
        AnimatedVisibility(lock != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column {
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.lock_desc), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                if (lock == com.milad.micloner.data.CloneRecord.LOCK_PIN && !hasPin) {
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.lock_pin_needed), style = MaterialTheme.typography.bodySmall, color = c.primary)
                }
            }
        }
    }
}
