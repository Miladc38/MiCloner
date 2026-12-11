package com.milad.micloner.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.9.3 license-tier dex fix: only com.pairip.licensecheck* types are targeted, and non-dex input is a no-op.
 */
class PairipLicenseNeuterTest {
    @Test
    fun targetsOnlyLicenseCheckPackages() {
        assertTrue(PairipLicenseNeuter.isTarget("Lcom/pairip/licensecheck/LicenseClient;"))
        assertTrue(PairipLicenseNeuter.isTarget("Lcom/pairip/licensecheck3/LicenseClientV3;"))
        assertTrue(PairipLicenseNeuter.isTarget("Lcom/pairip/licensecheck/LicenseClient\$\$ExternalSyntheticLambda4;"))
        assertFalse("the app bootstrap class is kept", PairipLicenseNeuter.isTarget("Lcom/pairip/application/Application;"))
        assertFalse(PairipLicenseNeuter.isTarget("Lcom/example/App;"))
    }

    @Test
    fun nonDexBytesAreIgnored() {
        assertFalse(PairipLicenseNeuter.contains(ByteArray(16)))
        assertNull(PairipLicenseNeuter.neuter(ByteArray(16)).bytes)
    }
}
