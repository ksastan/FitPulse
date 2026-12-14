package com.fitpulse.app

import com.fitpulse.app.health.HealthAccess
import com.fitpulse.app.health.HealthMetric
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

class HealthAccessTest {
    @Test fun pulseOnlyDoesNotRequireOtherMetrics() {
        val pulse = "android.permission.health.READ_HEART_RATE"
        val access = HealthAccess(setOf(pulse))
        assertEquals(listOf(HealthMetric.PULSE), access.enabled)
        assertFalse(access.complete)
        assertFalse(pulse in access.missing)
        assertEquals(5, access.missing.size)
    }

    @Test fun denialAndUnrelatedGrantsDoNotEnableData() {
        val denied = HealthAccess(setOf("android.permission.INTERNET"))
        assertTrue(denied.enabled.isEmpty())
        assertEquals(HealthAccess().missing, denied.missing)
        assertTrue(HealthAccess(denied.missing).complete)
    }

    @Test fun manifestSupportsBothHealthConnectPermissionScreens() {
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml"))
        fun elements(tag: String) = manifest.getElementsByTagName(tag).let { nodes ->
            (0 until nodes.length).map { nodes.item(it) as Element }
        }
        fun component(action: String): Element {
            val filter = elements("action").single { it.getAttribute("android:name") == action }.parentNode
            return (filter.parentNode as Element).also { assertEquals("true", it.getAttribute("android:exported")) }
        }
        val legacy = component("androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE")
        val system = component("android.intent.action.VIEW_PERMISSION_USAGE")
        assertEquals("activity-alias", system.tagName)
        assertEquals(legacy.getAttribute("android:name"), system.getAttribute("android:targetActivity"))
        assertEquals("android.permission.START_VIEW_PERMISSION_USAGE", system.getAttribute("android:permission"))
        assertTrue(elements("category").any { it.getAttribute("android:name") ==
            "android.intent.category.HEALTH_PERMISSIONS" && it.parentNode.parentNode == system })
        val declared = elements("uses-permission").map { it.getAttribute("android:name") }
            .filter { it.startsWith("android.permission.health.") }.toSet()
        assertEquals(HealthAccess().missing + com.fitpulse.app.health.HealthExport.permissions, declared)
    }
}
