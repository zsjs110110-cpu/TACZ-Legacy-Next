package com.tacz.legacy.common.item

import com.tacz.legacy.api.DefaultAssets
import net.minecraft.util.ResourceLocation

/**
 * SUP-12：旧枪包配件 ID 迁移（上游 util/datafixer/AttachmentIdFix 等价）。
 *
 * 六个 `muzzle_silence_*` 在 1.2.0 改名为 `muzzle_silencer_*`；旧存档/NBT 里的
 * 旧 ID 在读取时迁移，写回也统一用新 ID。未知 ID 原样返回。
 */
public object AttachmentIdFix {
    private val OLD_TO_NEW: Map<ResourceLocation, ResourceLocation> = buildMap {
        fun pair(old: String, new: String) {
            put(ResourceLocation("tacz", old), ResourceLocation("tacz", new))
        }
        pair("muzzle_silence_knight_qd", "muzzle_silencer_knight_qd")
        pair("muzzle_silence_mirage", "muzzle_silencer_mirage")
        pair("muzzle_silence_phantom_s1", "muzzle_silencer_phantom_s1")
        pair("muzzle_silence_ptilopsis", "muzzle_silencer_ptilopsis")
        pair("muzzle_silence_ursus", "muzzle_silencer_ursus")
        pair("muzzle_silence_vulture", "muzzle_silencer_vulture")
    }

    @JvmStatic
    public fun updateAttachmentId(old: ResourceLocation): ResourceLocation {
        if (old == DefaultAssets.EMPTY_ATTACHMENT_ID) {
            return old
        }
        return OLD_TO_NEW[old] ?: old
    }
}
