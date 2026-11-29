package com.tacz.legacy.common.resource

import com.google.gson.JsonObject
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * RES-03：变体 zoom 数组覆盖（附件变体倍率切换的数据层）。
 * 纯快照数据驱动，无 MC world。
 */
class VariantZoomLevelsTest {

    private val variantId = ResourceLocation("tacz", "deltapoint_zoom")

    private fun snapshotWith(variantDisplayZoom: JsonObject?): TACZRuntimeSnapshot {
        val definition = TACZAttachmentVariantIndexDefinition(
            name = "tacz.variant.zoom.name",
            display = ResourceLocation("tacz", "zoom_display"),
            data = ResourceLocation("tacz", "zoom_data"),
            targets = listOf(ResourceLocation("tacz", "sight_fastfire_rifle")),
        )
        val displayJson = variantDisplayZoom ?: JsonObject()
        return TACZRuntimeSnapshot(
            packs = emptyMap(),
            packInfos = emptyMap(),
            guns = emptyMap(),
            attachments = emptyMap(),
            ammos = emptyMap(),
            blocks = emptyMap(),
            recipes = emptyMap(),
            recipeFilters = emptyMap(),
            attachmentTags = emptyMap(),
            allowAttachmentTags = emptyMap(),
            gunDisplays = emptyMap(),
            ammoDisplays = emptyMap(),
            attachmentDisplays = emptyMap(),
            blockDisplays = emptyMap(),
            translations = emptyMap(),
            dataScripts = emptyMap(),
            attachmentVariantIndices = mapOf(variantId to definition),
            attachmentVariantDisplays = mapOf(ResourceLocation("tacz", "zoom_display") to TACZDisplayDefinition(ResourceLocation("tacz", "zoom_display"), displayJson)),
            issues = emptyList(),
        )
    }

    @Test
    fun `variant display zoom array is returned`() {
        val displayJson = JsonObject().apply {
            addProperty("fov", 40f)
            val arr = com.google.gson.JsonArray()
            arr.add(3.0f)
            arr.add(6.0f)
            add("zoom", arr)
        }
        val levels = TACZGunPackPresentation.resolveVariantZoomLevels(snapshotWith(displayJson), variantId)
        assertArrayEquals(floatArrayOf(3.0f, 6.0f), levels, 1e-6f)
    }

    @Test
    fun `zoom values below 1 are clamped up`() {
        val displayJson = JsonObject().apply {
            val arr = com.google.gson.JsonArray()
            arr.add(0.5f)
            add("zoom", arr)
        }
        val levels = TACZGunPackPresentation.resolveVariantZoomLevels(snapshotWith(displayJson), variantId)
        assertArrayEquals(floatArrayOf(1.0f), levels, 1e-6f)
    }

    @Test
    fun `variant display without zoom key returns null (fallback to attachment)`() {
        val displayJson = JsonObject().apply { addProperty("fov", 40f) }
        assertNull(TACZGunPackPresentation.resolveVariantZoomLevels(snapshotWith(displayJson), variantId))
    }

    @Test
    fun `unknown variant returns null`() {
        assertNull(TACZGunPackPresentation.resolveVariantZoomLevels(snapshotWith(null), ResourceLocation("tacz", "nope")))
    }
}
