package com.milad.micloner.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.4.0 device database (schema 2): 2024+ models for 23 brands, newest first, with year / Android / manufacturer. */
class DeviceDbTest {
    private val catalog = DeviceCatalog.parse(File(System.getProperty("devicesJson") ?: "../app/src/main/assets/devices/devices.json").inputStream())

    @Test
    fun loadsEveryBrandInPickerOrder() {
        assertEquals(DeviceCatalog.ORDER, catalog.brands)
        assertEquals(23, catalog.brands.size)
        assertTrue("count ${catalog.count}", catalog.count >= 800)
        for (b in catalog.brands) {
            assertNotNull("meta $b", catalog.meta[b])
            assertTrue("models $b", catalog.models[b]!!.isNotEmpty())
        }
    }

    @Test
    fun newestFirstAndNoDuplicates() {
        for ((b, list) in catalog.models) {
            val years = list.map { it.year ?: 0 }
            assertEquals("newest first in $b", years.sortedDescending(), years)
            val names = list.map { it.marketingName.lowercase().replace(" ", "") }
            assertEquals("dupes in $b", names.size, names.toSet().size)
            for (m in list) if (!m.legacy) assertTrue("${m.marketingName} year", (m.year ?: 0) >= 2023)
        }
    }

    @Test
    fun samsungLineupFrom2024() {
        val names = catalog.models["Samsung"]!!.map { it.marketingName }.toSet()
        for (n in listOf("Galaxy A05", "Galaxy A06", "Galaxy A15", "Galaxy A16", "Galaxy A25 5G", "Galaxy A26 5G", "Galaxy A35 5G",
            "Galaxy A36 5G", "Galaxy A55 5G", "Galaxy A56 5G", "Galaxy M15 5G", "Galaxy M35 5G", "Galaxy M55 5G", "Galaxy S24",
            "Galaxy S24 FE", "Galaxy S24 Ultra", "Galaxy S25 Edge", "Galaxy S26 Ultra", "Galaxy Z Fold6", "Galaxy Z Flip7", "Galaxy Tab S10+"))
            assertTrue("missing $n", n in names)
        val a56 = catalog.model("Samsung", "Galaxy A56 5G")!!
        assertEquals("SM-A566B", a56.model); assertEquals(2025, a56.year); assertEquals(15, a56.android)
    }

    @Test
    fun subBrandsCarryTheirOwnBuildBrandAndOldPicksStillResolve() {
        val r = catalog.models["Redmi"]!!.first()
        assertEquals("Redmi", r.buildBrand)
        assertEquals("Xiaomi", catalog.meta["Redmi"]!!.manufacturer)
        assertEquals("POCO", catalog.models["POCO"]!!.first().buildBrand)
        // a 1.3 profile choice ("Xiaomi" + a Redmi model) still finds the model after Redmi became its own brand
        assertNotNull(catalog.model("Xiaomi", "Redmi Note 14 Pro 5G"))
        // Huawei (not Play-certified since 2019) comes from MobileModels with HarmonyOS marked
        val pura = catalog.model("Huawei", "HUAWEI Pura 70")!!
        assertEquals("HWADY", pura.device); assertEquals("HarmonyOS", pura.os)
    }
}
