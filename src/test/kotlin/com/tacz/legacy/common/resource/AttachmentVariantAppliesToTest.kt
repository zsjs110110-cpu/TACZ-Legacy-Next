package com.tacz.legacy.common.resource

import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RES-03/G10：变体 targets/target_tags 命中判定（对齐上游 CommonAttachmentVariantIndex.appliesTo）。
 * 纯数据结构驱动，无需 MC world。
 */
class AttachmentVariantAppliesToTest {

    private val attachmentId = ResourceLocation("tacz", "sight_fastfire_rifle")
    private val otherAttachmentId = ResourceLocation("tacz", "sight_552")
    private val variantId = ResourceLocation("tacz", "deltapoint_rifle")

    private fun snapshot(
        targets: List<ResourceLocation>,
        targetTags: List<ResourceLocation>,
        tags: Map<ResourceLocation, Set<String>> = emptyMap(),
    ): TACZRuntimeSnapshot {
        val definition = TACZAttachmentVariantIndexDefinition(
            name = "tacz.variant.deltapoint_rifle.name",
            display = ResourceLocation("tacz", "deltapoint_rifle_display"),
            data = ResourceLocation("tacz", "deltapoint_rifle_data"),
            targets = targets,
            targetTags = targetTags,
        )
        return TACZRuntimeSnapshot(
            packs = emptyMap(),
            packInfos = emptyMap(),
            guns = emptyMap(),
            attachments = emptyMap(),
            ammos = emptyMap(),
            blocks = emptyMap(),
            recipes = emptyMap(),
            recipeFilters = emptyMap(),
            attachmentTags = tags,
            allowAttachmentTags = emptyMap(),
            gunDisplays = emptyMap(),
            ammoDisplays = emptyMap(),
            attachmentDisplays = emptyMap(),
            blockDisplays = emptyMap(),
            translations = emptyMap(),
            dataScripts = emptyMap(),
            attachmentVariantIndices = mapOf(variantId to definition),
            issues = emptyList(),
        )
    }

    @Test
    fun `exact target hit`() {
        val snap = snapshot(targets = listOf(attachmentId), targetTags = emptyList())
        assertTrue(TACZGunPackPresentation.attachmentVariantAppliesTo(snap, variantId, attachmentId))
        assertFalse(TACZGunPackPresentation.attachmentVariantAppliesTo(snap, variantId, otherAttachmentId))
    }

    @Test
    fun `target tag hit expands through attachment tags`() {
        val tagId = ResourceLocation("tacz", "fastfire_family")
        val snap = snapshot(
            targets = emptyList(),
            targetTags = listOf(tagId),
            tags = mapOf(tagId to setOf(attachmentId.toString())),
        )
        assertTrue(TACZGunPackPresentation.attachmentVariantAppliesTo(snap, variantId, attachmentId))
        assertFalse(TACZGunPackPresentation.attachmentVariantAppliesTo(snap, variantId, otherAttachmentId))
    }

    @Test
    fun `unknown variant never applies`() {
        val snap = snapshot(targets = listOf(attachmentId), targetTags = emptyList())
        assertFalse(TACZGunPackPresentation.attachmentVariantAppliesTo(snap, ResourceLocation("tacz", "unknown"), attachmentId))
    }

    @Test
    fun `missing tag file does not match`() {
        val snap = snapshot(targets = emptyList(), targetTags = listOf(ResourceLocation("tacz", "no_such_tag")))
        assertFalse(TACZGunPackPresentation.attachmentVariantAppliesTo(snap, variantId, attachmentId))
    }

    @Test
    fun `targets and target tags combine with OR semantics`() {
        val tagId = ResourceLocation("tacz", "family")
        val snap = snapshot(
            targets = listOf(otherAttachmentId),
            targetTags = listOf(tagId),
            tags = mapOf(tagId to setOf(attachmentId.toString())),
        )
        assertTrue(TACZGunPackPresentation.attachmentVariantAppliesTo(snap, variantId, attachmentId))
        assertTrue(TACZGunPackPresentation.attachmentVariantAppliesTo(snap, variantId, otherAttachmentId))
    }
}
