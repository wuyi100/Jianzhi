package com.wuyi.jianzhi.core.engine.oem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OemAdapterTest {
    private fun id(manufacturer: String, brand: String = manufacturer, extra: String = "") = DeviceIdentity(
        manufacturer = manufacturer,
        brand = brand,
        display = extra,
    )

    @Test
    fun `detects five android vendors`() {
        assertEquals(OemBrand.XIAOMI, OemDetector.detect(id("Xiaomi", "Redmi")))
        assertEquals(OemBrand.VIVO, OemDetector.detect(id("vivo")))
        assertEquals(OemBrand.OPPO, OemDetector.detect(id("OPPO")))
        assertEquals(OemBrand.HONOR, OemDetector.detect(id("HONOR")))
        assertEquals(OemBrand.HUAWEI, OemDetector.detect(id("HUAWEI")))
    }

    @Test
    fun `harmony is detected before huawei and marked unsupported`() {
        val harmony = DeviceIdentity(manufacturer = "HUAWEI", brand = "HUAWEI", harmonyVersion = "4.0.0")
        assertEquals(OemBrand.HARMONY, OemDetector.detect(harmony))
        val adapter = OemAdapterRegistry.adapterFor(harmony)
        assertFalse(adapter.supported)
        assertTrue(adapter.guide().unsupportedNote != null)
        assertTrue(adapter.steps.isEmpty())

        val harmonyByDisplay = id("HUAWEI", extra = "OpenHarmony 5.0")
        assertEquals(OemBrand.HARMONY, OemDetector.detect(harmonyByDisplay))
    }

    @Test
    fun `unknown vendor falls back to default android`() {
        val other = id("SomeBrand")
        assertEquals(OemBrand.OTHER, OemDetector.detect(other))
        assertEquals("其他 Android", OemAdapterRegistry.adapterFor(other).displayName)
    }

    @Test
    fun `honor and huawei branches are isolated and have guides`() {
        val honor = OemAdapterRegistry.adapterFor(id("HONOR"))
        val huawei = OemAdapterRegistry.adapterFor(id("HUAWEI"))
        assertEquals(OemBrand.HONOR, honor.brand)
        assertEquals(OemBrand.HUAWEI, huawei.brand)
        assertTrue(honor.steps.any { "应用启动管理" in it.description })
        assertTrue(huawei.steps.any { "应用启动管理" in it.description })
        assertTrue(huawei.steps.any { it.description.contains("EMUI") || it.description.contains("自启动") })
    }
}