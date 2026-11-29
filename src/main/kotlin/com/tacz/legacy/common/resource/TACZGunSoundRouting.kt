package com.tacz.legacy.common.resource

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.api.modifier.Modifier
import com.tacz.legacy.api.modifier.ModifierEvaluator
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import kotlin.math.roundToInt

public data class TACZNearbyFireSoundProfile(
    val soundDistance: Int,
    val useSilenceSound: Boolean,
)

public object TACZGunSoundRouting {
    /** DEFAULT billboard uses the effective MUZZLE attachment's typed silence flag, as upstream. */
    @JvmStatic
    public fun shouldHideDefaultMuzzleFlash(stack: ItemStack): Boolean {
        val gun = stack.item as? IGun ?: return false
        val installed = gun.getAttachmentId(stack, AttachmentType.MUZZLE)
        val id = if (installed != DefaultAssets.EMPTY_ATTACHMENT_ID) installed
            else gun.getBuiltInAttachmentId(stack, AttachmentType.MUZZLE)
        if (id == DefaultAssets.EMPTY_ATTACHMENT_ID) return false
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val exclusive = snapshot.guns[gun.getGunId(stack)]?.data?.exclusiveAttachments ?: emptyMap()
        val value = TACZGunPropertyResolver.attachmentDataFor(snapshot, id, exclusive)
            ?.modifiers?.get("silence")?.getValue() as? TACZSilenceModifierValue
        return value?.useSilenceSound == true
    }

    /**
     * 是否装有消音器。对齐上游 GunSoundAngerEvent.hasSilencer：
     * 看配件 data 的 modifier 是否含 `silence` 键（不要求值能解析成对象）。
     */
    @JvmStatic
    public fun hasSilencer(stack: ItemStack): Boolean {
        val iGun = stack.item as? IGun ?: return false
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val exclusiveMap = snapshot.guns[iGun.getGunId(stack)]?.data?.exclusiveAttachments ?: emptyMap()
        // 对齐上游 AttachmentDataUtils.getAllAttachmentData：只遍历已安装配件，不含内置配件。
        return AttachmentType.values().asSequence()
            .filter { type -> type != AttachmentType.NONE }
            .map { type -> iGun.getAttachmentId(stack, type) }
            .filter { id -> id != DefaultAssets.EMPTY_ATTACHMENT_ID }
            .any { attachmentId ->
                TACZGunPropertyResolver.attachmentDataFor(snapshot, attachmentId, exclusiveMap)
                    ?.modifiers?.containsKey("silence") == true
            }
    }

    @JvmStatic
    public fun resolveNearbyFireSoundProfile(stack: ItemStack): TACZNearbyFireSoundProfile {
        val defaultDistance = LegacyConfigManager.common.defaultGunFireSoundDistance.coerceAtLeast(0)
        val iGun = stack.item as? IGun ?: return TACZNearbyFireSoundProfile(defaultDistance, false)
        val modifiers = mutableListOf<Modifier>()
        val useSilenceFlags = mutableListOf<Boolean>()
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        // C10：独占命中时整份替换配件 data，silence 也必须走同一份数据，
        // 否则会出现"配件已被独占数据替换、消音标记仍来自索引"的混合语义。
        val exclusiveMap = snapshot.guns[iGun.getGunId(stack)]?.data?.exclusiveAttachments ?: emptyMap()

        collectAttachmentIds(stack, iGun).forEach { attachmentId ->
            val parsed = TACZGunPropertyResolver.attachmentDataFor(snapshot, attachmentId, exclusiveMap)
                ?.modifiers
                ?.get("silence")
                ?.getValue() as? TACZSilenceModifierValue
                ?: return@forEach
            modifiers += parsed.distance
            useSilenceFlags += parsed.useSilenceSound
        }

        val distance = ModifierEvaluator.eval(modifiers, defaultDistance.toDouble()).roundToInt().coerceAtLeast(0)
        val useSilenceSound = ModifierEvaluator.eval(useSilenceFlags, false)
        return TACZNearbyFireSoundProfile(soundDistance = distance, useSilenceSound = useSilenceSound)
    }

    private fun collectAttachmentIds(stack: ItemStack, iGun: IGun): Set<ResourceLocation> {
        val result = linkedSetOf<ResourceLocation>()
        AttachmentType.values()
            .asSequence()
            .filter { type -> type != AttachmentType.NONE }
            .forEach { type ->
                val attachmentId = iGun.getAttachmentId(stack, type)
                if (attachmentId != DefaultAssets.EMPTY_ATTACHMENT_ID) {
                    result += attachmentId
                }
                val builtInAttachmentId = iGun.getBuiltInAttachmentId(stack, type)
                if (builtInAttachmentId != DefaultAssets.EMPTY_ATTACHMENT_ID) {
                    result += builtInAttachmentId
                }
            }
        return result
    }
}