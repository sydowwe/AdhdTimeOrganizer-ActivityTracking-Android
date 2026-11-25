package com.timeorganizer.usagetracker.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OemVendorTest {

    @Test
    fun theFiveMakers_andTheirSubBrands_areMatched_whateverTheCase() {
        assertEquals(OemVendor.XIAOMI, OemVendor.of("Xiaomi"))
        assertEquals(OemVendor.XIAOMI, OemVendor.of("Redmi"))
        assertEquals(OemVendor.XIAOMI, OemVendor.of("POCO"))
        assertEquals(OemVendor.SAMSUNG, OemVendor.of("samsung"))
        assertEquals(OemVendor.HUAWEI, OemVendor.of("HUAWEI"))
        assertEquals(OemVendor.HUAWEI, OemVendor.of("HONOR"))
        assertEquals(OemVendor.ONEPLUS, OemVendor.of("OnePlus"))
        assertEquals(OemVendor.OPPO, OemVendor.of("OPPO"))
        assertEquals(OemVendor.OPPO, OemVendor.of("realme"))
        assertEquals(OemVendor.XIAOMI, OemVendor.of(" Xiaomi "))
    }

    @Test
    fun anyOtherMaker_showsNoCard() {
        assertNull(OemVendor.of("Google"))
        assertNull(OemVendor.of("motorola"))
        assertNull(OemVendor.of(""))
        assertNull(OemVendor.of(null))
    }

    @Test
    fun everyVendor_hasAScreenToTry_andNoScreenTwice() {
        for (vendor in OemVendor.entries) {
            assertFalse("$vendor", vendor.screens.isEmpty())
            assertEquals("$vendor", vendor.screens.size, vendor.screens.toSet().size)
        }
    }

    /** A screen whose package isn't in `<queries>` never resolves on Android 11+, so the card would always fall back. */
    @Test
    fun theManifestQueries_everyVendorPackage() {
        val manifest = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first { it.exists() }.readText()
        for (pkg in OemVendor.packages) {
            assertTrue(pkg, manifest.contains("<package android:name=\"$pkg\" />"))
        }
    }
}
