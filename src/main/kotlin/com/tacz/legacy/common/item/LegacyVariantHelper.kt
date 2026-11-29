package com.tacz.legacy.common.item

import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.util.ResourceLocation

/**
 * 配件变体 NBT 持久化（RES-03/G10，对齐上游 util/VariantHelper）。
 * 变体 id 存在附件 ItemStack 根标签的 "Variant" 字符串上（附件 NBT 历来根标签制，
 * 与 AttachmentId/GunFireMode 等同层），随物品自然持久化。
 */
public object LegacyVariantHelper {
    private const val VARIANT_TAG: String = "Variant"
    private const val NBT_STRING: Int = 8

    @JvmStatic
    public fun setVariant(attachment: ItemStack, variantId: ResourceLocation?) {
        if (attachment.isEmpty || variantId == null) {
            return
        }
        if (!attachment.hasTagCompound()) {
            attachment.tagCompound = NBTTagCompound()
        }
        attachment.tagCompound?.setString(VARIANT_TAG, variantId.toString())
    }

    @JvmStatic
    public fun getVariant(attachment: ItemStack): ResourceLocation? {
        if (attachment.isEmpty) {
            return null
        }
        val tag = attachment.tagCompound ?: return null
        if (!tag.hasKey(VARIANT_TAG, NBT_STRING)) {
            return null
        }
        val raw = tag.getString(VARIANT_TAG)
        // 1.12 ResourceLocation 解析极宽松（空串→"minecraft:"、空格/感叹号都接受），
        // 必须先显式校验：非空 + 含命名空间分隔符，再交给 RL（try-catch 仅兜底）。
        if (raw.isBlank() || !raw.contains(':')) {
            return null
        }
        return try {
            ResourceLocation(raw)
        } catch (_: Exception) {
            null
        }
    }

    @JvmStatic
    public fun hasVariant(attachment: ItemStack): Boolean = getVariant(attachment) != null

    @JvmStatic
    public fun removeVariant(attachment: ItemStack) {
        if (attachment.isEmpty) {
            return
        }
        attachment.tagCompound?.removeTag(VARIANT_TAG)
    }
}
