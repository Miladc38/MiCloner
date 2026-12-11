package com.milad.micloner.engine

import com.milad.micloner.stub.Json
import java.io.InputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal fun jlist(o: Any?): List<Any> = (o as? List<*>)?.filterNotNull() ?: emptyList()

/** One phone model from devices.json (research/07 B.4). */
data class DeviceModel(
    val brandKey: String,
    val marketingName: String,
    val model: String,
    val device: String,
    val buildBrand: String?,
    val variants: List<Pair<String, String>> = emptyList(),
    /** v1.4.0 (schema 2): release year, Android version at launch, OS family ("HarmonyOS" for Huawei), kept-from-1.3 flag. */
    val year: Int? = null,
    val android: Int? = null,
    val os: String? = null,
    val legacy: Boolean = false,
)

/** Per-brand build templates (research/07 B.4) — `evidence` says whether they were seen in real fingerprints. */
data class BrandMeta(
    val key: String,
    val manufacturer: String,
    val brand: String,
    val product: String,
    val incremental: String,
    val imeiRbi: List<String>,
    val evidence: String,
    val board: String? = null,
    val hardware: String? = null,
)

/** The bundled device list (assets/devices/devices.json). Brand order = the picker's order. */
class DeviceCatalog(val brands: List<String>, val meta: Map<String, BrandMeta>, val models: Map<String, List<DeviceModel>>) {
    /** Exact brand first; then any brand (1.3 kept Redmi/POCO under "Xiaomi" — those choices must still resolve). */
    fun model(brandKey: String, marketingName: String): DeviceModel? =
        models[brandKey]?.firstOrNull { it.marketingName == marketingName }
            ?: models.values.asSequence().flatten().firstOrNull { it.marketingName == marketingName }
    val count: Int get() = models.values.sumOf { it.size }

    companion object {
        /** Display order requested for the picker; data keys use "Oppo"/"Vivo"/"Realme". */
        val ORDER = listOf(
            "Samsung", "Xiaomi", "Redmi", "POCO", "Google", "Huawei", "Honor", "Oppo", "OnePlus", "Realme", "Vivo", "iQOO",
            "Motorola", "Nothing", "Tecno", "Infinix", "itel", "Sony", "Asus", "Nokia", "HMD", "ZTE", "nubia",
        )

        fun parse(input: InputStream): DeviceCatalog = parse(input.use { String(it.readBytes(), Charsets.UTF_8) })

        fun parse(json: String): DeviceCatalog {
            val root = Json.obj(Json.parse(json))
            val metaJ = Json.obj(root["brandMeta"])
            val brandsJ = Json.obj(root["brands"])
            val meta = LinkedHashMap<String, BrandMeta>()
            for ((k, v) in metaJ) {
                val m = Json.obj(v)
                meta[k] = BrandMeta(
                    key = k, manufacturer = Json.str(m, "manufacturer") ?: k, brand = Json.str(m, "brand") ?: k.lowercase(),
                    product = Json.str(m, "product") ?: "{device}", incremental = Json.str(m, "incremental") ?: "{d8}",
                    imeiRbi = jlist(m["imeiRbi"]).map { it.toString() }.ifEmpty { listOf("35") },
                    evidence = Json.str(m, "evidence") ?: "", board = Json.str(m, "board"), hardware = Json.str(m, "hardware"),
                )
            }
            val models = LinkedHashMap<String, List<DeviceModel>>()
            for ((k, v) in brandsJ) {
                models[k] = jlist(v).map { o ->
                    val m = Json.obj(o)
                    DeviceModel(
                        brandKey = k, marketingName = Json.str(m, "marketingName") ?: "?", model = Json.str(m, "model") ?: "?",
                        device = Json.str(m, "device") ?: "?", buildBrand = Json.str(m, "buildBrand"),
                        variants = jlist(m["variants"]).map { x -> val y = Json.obj(x); (Json.str(y, "model") ?: "") to (Json.str(y, "device") ?: "") },
                        year = (m["year"] as? Number)?.toInt(), android = (m["android"] as? Number)?.toInt(),
                        os = Json.str(m, "os"), legacy = m["legacy"] == true,
                    )
                }
            }
            val order = ORDER.filter { it in models } + models.keys.filter { it !in ORDER }
            return DeviceCatalog(order, meta, models)
        }
    }
}

/** A generated per-clone device profile (`assets/micloner/identity.json`, schema 1). */
data class DeviceIdentity(
    val seedHex: String,
    val profileId: String,
    val brandKey: String,
    val marketingName: String,
    val randomModel: Boolean,
    /** MANUFACTURER, BRAND, MODEL, DEVICE, PRODUCT, FINGERPRINT, INCREMENTAL, TYPE, TAGS (+ BOARD, HARDWARE when known). */
    val build: Map<String, String>,
    val androidId: String,
    val serial: String,
    val imei: List<String>,
    val wifiMac: String,
    val bluetoothMac: String,
    val gsfId: String,
    val adId: String,
    val mediaDrmId: String,
    val createdAt: Long = 0,
) {
    /** Values that must differ between any two clones (registry clash check). */
    fun clashKeys(): Set<String> = setOf("aid:$androidId", "imei:${imei[0]}", "imei:${imei[1]}", "sn:$serial", "inc:${build["INCREMENTAL"]}",
        "wmac:$wifiMac", "bmac:$bluetoothMac", "gsf:$gsfId", "adid:$adId", "drm:$mediaDrmId")

    fun toJson(): String {
        val m = Json.map()
        m["schema"] = 1L; m["seedHex"] = seedHex; m["profileId"] = profileId; m["brandKey"] = brandKey
        m["marketingName"] = marketingName; m["randomModel"] = randomModel
        val b = Json.map(); for ((k, v) in build) b[k] = v; m["build"] = b
        m["androidId"] = androidId; m["serial"] = serial; m["imei"] = ArrayList<Any>(imei)
        m["wifiMac"] = wifiMac; m["bluetoothMac"] = bluetoothMac; m["gsfId"] = gsfId; m["adId"] = adId
        m["mediaDrmId"] = mediaDrmId; m["createdAt"] = createdAt
        return Json.write(m)
    }

    companion object {
        const val ASSET_PATH = "assets/micloner/identity.json"

        fun fromJson(s: String): DeviceIdentity? = runCatching {
            val m = Json.obj(Json.parse(s))
            val b = Json.obj(m["build"])
            DeviceIdentity(
                seedHex = Json.str(m, "seedHex")!!, profileId = Json.str(m, "profileId") ?: "", brandKey = Json.str(m, "brandKey")!!,
                marketingName = Json.str(m, "marketingName") ?: "", randomModel = Json.bool(m, "randomModel", false),
                build = b.mapValues { it.value.toString() }, androidId = Json.str(m, "androidId") ?: "", serial = Json.str(m, "serial") ?: "",
                imei = jlist(m["imei"]).map { it.toString() }, wifiMac = Json.str(m, "wifiMac") ?: "", bluetoothMac = Json.str(m, "bluetoothMac") ?: "",
                gsfId = Json.str(m, "gsfId") ?: "", adId = Json.str(m, "adId") ?: "", mediaDrmId = Json.str(m, "mediaDrmId") ?: "",
                createdAt = Json.num(m, "createdAt", 0),
            )
        }.getOrNull()
    }
}

/**
 * Kotlin port of research/data/identity_generator_reference.py (research/07 B.5):
 * 32-byte SecureRandom seed per clone; HMAC-SHA256(seed, "micloner/identity/v1/" + field + counter) streams per field;
 * rejection sampling (no modulo bias); Luhn IMEIs; unicast locally-administered MACs; UUIDv4 Ad ID; Build fields from
 * devices.json + brand templates; the real VERSION.RELEASE / Build.ID are used in the fingerprint.
 */
object IdentityGenerator {
    private val NS = "micloner/identity/v1/".toByteArray()
    private val rng = SecureRandom()
    private val BAD_ANDROID_IDS = setOf("0000000000000000", "9774d56d682e549c")
    private const val HEX = "0123456789abcdef"

    fun newSeed(): ByteArray = ByteArray(32).also { rng.nextBytes(it) }

    private class Stream(seed: ByteArray, field: String) {
        private val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(seed, "HmacSHA256")) }
        private val prefix = NS + field.toByteArray()
        private var counter = 0
        private var block = ByteArray(0)
        private var pos = 0
        fun next(): Int {
            if (pos >= block.size) {
                mac.reset(); mac.update(prefix)
                mac.update(byteArrayOf((counter ushr 24).toByte(), (counter ushr 16).toByte(), (counter ushr 8).toByte(), counter.toByte()))
                block = mac.doFinal(); pos = 0; counter++
            }
            return block[pos++].toInt() and 0xff
        }
    }

    fun digits(seed: ByteArray, field: String, n: Int): String {
        val s = Stream(seed, field); val sb = StringBuilder()
        while (sb.length < n) { val b = s.next(); if (b < 250) sb.append(b % 10) }
        return sb.toString()
    }

    fun chars(seed: ByteArray, field: String, n: Int, alphabet: String): String {
        val s = Stream(seed, field); val sb = StringBuilder(); val lim = 256 - 256 % alphabet.length
        while (sb.length < n) { val b = s.next(); if (b < lim) sb.append(alphabet[b % alphabet.length]) }
        return sb.toString()
    }

    fun luhnCheckDigit(body: String): Char {
        var total = 0
        for ((i, ch) in body.reversed().withIndex()) {
            var d = ch - '0'
            if (i % 2 == 0) { d *= 2; if (d > 9) d -= 9 }
            total += d
        }
        return '0' + (10 - total % 10) % 10
    }

    fun luhnOk(num: String) = num.length >= 2 && luhnCheckDigit(num.dropLast(1)) == num.last()

    fun imei(seed: ByteArray, field: String, rbi: String): String {
        val tac = rbi + digits(seed, "$field/tac", 8 - rbi.length)
        val body = tac + digits(seed, "$field/snr", 6)
        return body + luhnCheckDigit(body)
    }

    fun androidId(seed: ByteArray): String {
        for (k in 0 until 16) {
            val v = chars(seed, "android_id/$k", 16, HEX)
            val stripped = v.trimStart('0')
            if (v !in BAD_ANDROID_IDS && stripped.isNotEmpty() && stripped.length >= 13) return v
        }
        error("unreachable")
    }

    fun mac(seed: ByteArray, field: String): String {
        val b = IntArray(6) { Stream(seed, "$field/$it").next() }
        b[0] = (b[0] and 0xfc) or 0x02
        return b.joinToString(":") { "%02x".format(it) }
    }

    private val SERIAL_FMT = mapOf(
        "Samsung" to Triple("R5C", 8, "0123456789ABCDEFGHJKLMNPQRSTVWXYZ"),
        "Google" to Triple("", 14, "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ"),
        "Xiaomi" to Triple("", 8, "0123456789abcdef"),
    )

    fun serial(seed: ByteArray, brand: String): String {
        val (pre, n, alpha) = SERIAL_FMT[brand] ?: Triple("", 12, "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ")
        return pre + chars(seed, "serial", n, alpha)
    }

    private val TEMPLATE = Regex("\\{(\\w+)\\}")

    fun fill(template: String, seed: ByteArray, model: DeviceModel): String = TEMPLATE.replace(template) { m ->
        val k = m.groupValues[1]
        when (k) {
            "device" -> model.device
            "model" -> model.model
            "modelCode" -> model.model.replace("SM-", "")
            "yl", "ml" -> chars(seed, "inc/$k", 1, "ABCDEFGHIJKL")
            "c" -> chars(seed, "inc/$k", 1, "123456789")
            else -> {
                val kind = k[0]
                val n = k.substring(1).toIntOrNull() ?: 1
                when (kind) {
                    'd', 'n' -> digits(seed, "inc/$k", n)
                    'h' -> chars(seed, "inc/$k", n, HEX)
                    'L' -> chars(seed, "inc/$k", n, "ABCDEFGHIJKLMNOPQRSTUVWXYZ")
                    else -> m.value
                }
            }
        }
    }

    private fun uuid4(b16: ByteArray): String {
        val b = b16.copyOf(16)
        b[6] = ((b[6].toInt() and 0x0f) or 0x40).toByte()
        b[8] = ((b[8].toInt() and 0x3f) or 0x80).toByte()
        val h = b.joinToString("") { "%02x".format(it) }
        return "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20)}"
    }

    /** Deterministic: same seed + model + real release/build id → identical profile. */
    fun make(seed: ByteArray, model: DeviceModel, meta: BrandMeta, realRelease: String, realBuildId: String, randomModel: Boolean = false, createdAt: Long = 0): DeviceIdentity {
        val product = fill(meta.product, seed, model)
        val inc = fill(meta.incremental, seed, model)
        val bbrand = model.buildBrand ?: meta.brand
        val build = linkedMapOf(
            "MANUFACTURER" to meta.manufacturer, "BRAND" to bbrand, "MODEL" to model.model, "DEVICE" to model.device,
            "PRODUCT" to product,
            "FINGERPRINT" to "$bbrand/$product/${model.device}:$realRelease/$realBuildId/$inc:user/release-keys",
            "INCREMENTAL" to inc, "TYPE" to "user", "TAGS" to "release-keys",
        )
        meta.board?.let { build["BOARD"] = fill(it, seed, model) }
        meta.hardware?.let { build["HARDWARE"] = fill(it, seed, model) }
        val rbi = meta.imeiRbi.first()
        val adIdMac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(seed, "HmacSHA256")) }.doFinal(NS + "adid".toByteArray())
        return DeviceIdentity(
            seedHex = seed.joinToString("") { "%02x".format(it) },
            profileId = uuid4(MessageDigest.getInstance("SHA-256").digest(seed)),
            brandKey = model.brandKey, marketingName = model.marketingName, randomModel = randomModel,
            build = build,
            androidId = androidId(seed), serial = serial(seed, model.brandKey),
            imei = listOf(imei(seed, "imei1", rbi), imei(seed, "imei2", rbi)),
            wifiMac = mac(seed, "wifi"), bluetoothMac = mac(seed, "bt"),
            gsfId = chars(seed, "gsf", 16, HEX), adId = uuid4(adIdMac), mediaDrmId = chars(seed, "drm", 64, HEX),
            createdAt = createdAt,
        )
    }

    /** "Random model of this brand": the model index also comes from the seed (rejection sampling). */
    fun pickModel(seed: ByteArray, models: List<DeviceModel>): DeviceModel {
        require(models.isNotEmpty())
        val s = Stream(seed, "model/index")
        val n = models.size
        val lim = 65536 - 65536 % n
        while (true) {
            val v = (s.next() shl 8) or s.next()
            if (v < lim) return models[v % n]
        }
    }

    fun seedOf(identity: DeviceIdentity): ByteArray = identity.seedHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /**
     * New profile for a clone, re-rolled until no value clashes with any [known] profile (registry + identity.json of
     * installed clones). [marketingName] null = random model of [brandKey].
     */
    fun generateUnique(
        catalog: DeviceCatalog, brandKey: String, marketingName: String?, realRelease: String, realBuildId: String,
        known: Collection<DeviceIdentity>, now: Long = System.currentTimeMillis(),
    ): DeviceIdentity {
        val meta = catalog.meta[brandKey] ?: error("unknown brand $brandKey")
        val models = catalog.models[brandKey].orEmpty()
        val taken = HashSet<String>(); known.forEach { taken += it.clashKeys() }
        repeat(64) {
            val seed = newSeed()
            val model = if (marketingName == null) pickModel(seed, models) else (catalog.model(brandKey, marketingName) ?: error("unknown model $marketingName"))
            val p = make(seed, model, meta, realRelease, realBuildId, randomModel = marketingName == null, createdAt = now)
            if (p.clashKeys().none { it in taken }) return p
        }
        error("could not generate a unique identity")
    }

    /** Same seed, rebuilt for the current device's real release / build id (keeps every generated value). */
    fun refresh(identity: DeviceIdentity, catalog: DeviceCatalog, realRelease: String, realBuildId: String): DeviceIdentity {
        val meta = catalog.meta[identity.brandKey] ?: return identity
        val model = catalog.model(identity.brandKey, identity.marketingName) ?: return identity
        return make(seedOf(identity), model, meta, realRelease, realBuildId, identity.randomModel, identity.createdAt)
    }
}
