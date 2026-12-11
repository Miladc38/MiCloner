package com.milad.micloner.engine

import com.milad.micloner.stub.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.3 device identity generator (research/07 B.5): Kotlin port vs the Python reference, uniqueness, Luhn, shape. */
class IdentityTest {
    private val catalog: DeviceCatalog = DeviceCatalog.parse(File(System.getProperty("devicesJson") ?: "../app/src/main/assets/devices/devices.json").inputStream())
    private val release = "16"
    private val buildId = "BP2A.250605.031.A3"

    @Test
    fun catalogHasAllBrandsInPickerOrder() {
        assertEquals(DeviceCatalog.ORDER, catalog.brands)
        assertTrue(catalog.count >= 150)
        assertNotNull(catalog.model("Samsung", "Galaxy S26"))
        for (b in catalog.brands) { assertNotNull("meta for $b", catalog.meta[b]); assertTrue(catalog.models[b]!!.isNotEmpty()) }
    }

    @Test
    fun fiveGalaxyS26ClonesAreFiveDifferentPhones() {
        val known = ArrayList<DeviceIdentity>()
        repeat(5) { known += IdentityGenerator.generateUnique(catalog, "Samsung", "Galaxy S26", release, buildId, known) }
        assertTrue(known.all { it.build["MODEL"] == "SM-S942B" && it.build["DEVICE"] == "m1s" && it.build["MANUFACTURER"] == "samsung" })
        for (field in listOf<(DeviceIdentity) -> String>({ it.seedHex }, { it.androidId }, { it.imei[0] }, { it.imei[1] }, { it.serial },
            { it.wifiMac }, { it.bluetoothMac }, { it.gsfId }, { it.adId }, { it.mediaDrmId }, { it.profileId })) {
            assertEquals(5, known.map(field).toSet().size)
        }
        // no value of one clone appears in another (registry clash check)
        val all = known.flatMap { it.clashKeys() }
        assertEquals(all.size, all.toSet().size)
        // never sequential: consecutive clones' Android IDs / IMEI serial numbers are not an arithmetic progression
        val aids = known.map { java.lang.Long.parseUnsignedLong(it.androidId, 16) }
        val diffs = aids.zipWithNext { a, b -> b - a }
        assertFalse("android ids sequential", diffs.toSet().size == 1)
        val snr = known.map { it.imei[0].substring(8, 14).toLong() }
        assertFalse("IMEI SNRs sequential", snr.zipWithNext { a, b -> b - a }.toSet().size == 1)
        assertFalse(known.map { it.androidId }.any { it == "0000000000000000" || it == "9774d56d682e549c" })
    }

    @Test
    fun deterministicPerSeed() {
        val p = IdentityGenerator.generateUnique(catalog, "Xiaomi", "Xiaomi 15", release, buildId, emptyList())
        val again = IdentityGenerator.make(IdentityGenerator.seedOf(p), catalog.model("Xiaomi", "Xiaomi 15")!!, catalog.meta["Xiaomi"]!!, release, buildId, createdAt = p.createdAt)
        assertEquals(p, again)
        // a newer Android on the same phone keeps every generated value, only the fingerprint's release/id change
        val newer = IdentityGenerator.refresh(p, catalog, "17", "CP1A.260101.001")
        assertEquals(p.androidId, newer.androidId); assertEquals(p.imei, newer.imei); assertEquals(p.build["INCREMENTAL"], newer.build["INCREMENTAL"])
        assertTrue(newer.build["FINGERPRINT"]!!.contains(":17/CP1A.260101.001/"))
        // JSON round trip
        assertEquals(p, DeviceIdentity.fromJson(p.toJson()))
    }

    @Test
    fun matchesPythonReference() {
        val lines = File(javaClass.classLoader.getResource("identity_reference.jsonl")!!.toURI()).readLines().filter { it.isNotBlank() }
        assertEquals(4, lines.size)
        for (line in lines) {
            val ref = Json.obj(Json.parse(line))
            val brand = Json.str(ref, "brandKey")!!
            val name = Json.str(ref, "marketingName")!!
            val seed = Json.str(ref, "seedHex")!!.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            val p = IdentityGenerator.make(seed, catalog.model(brand, name)!!, catalog.meta[brand]!!, release, buildId)
            val refBuild = Json.obj(ref["build"])
            for ((k, v) in refBuild) assertEquals("$brand $k", v, p.build[k])
            assertEquals(Json.str(ref, "androidId"), p.androidId)
            assertEquals(Json.str(ref, "serial"), p.serial)
            assertEquals(jlist(ref["imei"]).map { it.toString() }, p.imei)
            assertEquals(Json.str(ref, "wifiMac"), p.wifiMac)
            assertEquals(Json.str(ref, "bluetoothMac"), p.bluetoothMac)
            assertEquals(Json.str(ref, "gsfId"), p.gsfId)
            assertEquals(Json.str(ref, "adId"), p.adId)
            assertEquals(Json.str(ref, "mediaDrmId"), p.mediaDrmId)
            assertEquals(Json.str(ref, "profileId"), p.profileId)
        }
    }

    @Test
    fun luhnImeiMacAndAdIdShapes() {
        assertTrue(IdentityGenerator.luhnOk("490154203237518"))
        assertFalse(IdentityGenerator.luhnOk("490154203237517"))
        repeat(40) {
            val brand = catalog.brands[it % catalog.brands.size]
            val p = IdentityGenerator.generateUnique(catalog, brand, null, release, buildId, emptyList())
            assertTrue(p.randomModel)
            assertTrue(catalog.models[brand]!!.any { m -> m.marketingName == p.marketingName })
            for (i in p.imei) { assertEquals(15, i.length); assertTrue(i.all(Char::isDigit)); assertTrue(IdentityGenerator.luhnOk(i)) }
            assertTrue(p.imei[0].startsWith(catalog.meta[brand]!!.imeiRbi.first()))
            for (m in listOf(p.wifiMac, p.bluetoothMac)) {
                val first = m.substring(0, 2).toInt(16)
                assertEquals("locally administered", 2, first and 0x02); assertEquals("unicast", 0, first and 0x01)
                assertTrue(Regex("([0-9a-f]{2}:){5}[0-9a-f]{2}").matches(m))
            }
            assertTrue(Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}").matches(p.adId))
            assertTrue(Regex("[0-9a-f]{16}").matches(p.androidId))
            assertTrue(p.build["FINGERPRINT"]!!.endsWith(":user/release-keys"))
            assertTrue(p.build["FINGERPRINT"]!!.contains(":$release/$buildId/"))
        }
        // Google gets BOARD/HARDWARE from the codename; other brands keep the real ones (no field in the profile)
        val px = IdentityGenerator.generateUnique(catalog, "Google", "Pixel 9", release, buildId, emptyList())
        assertEquals("tokay", px.build["BOARD"]); assertEquals("tokay", px.build["HARDWARE"])
        assertFalse(IdentityGenerator.generateUnique(catalog, "Samsung", "Galaxy S26", release, buildId, emptyList()).build.containsKey("BOARD"))
    }

    @Test
    fun seedsAreRandomNotDerived() {
        val a = IdentityGenerator.newSeed(); val b = IdentityGenerator.newSeed()
        assertEquals(32, a.size); assertNotEquals(a.toList(), b.toList())
    }
}
