package com.tacz.legacy.common.block

import net.minecraft.util.EnumFacing
import net.minecraft.util.IStringSerializable

/**
 * 挂板形态（上游 com.tacz.guns.block.PegboardShape）。
 *
 * CORNER_* 表示挂板放成了转角板：折面朝向由 [getCornerFacing] 从板面朝向推出。
 */
public enum class LegacyPegboardShape : IStringSerializable {
    STRAIGHT,
    CORNER_LEFT,
    CORNER_RIGHT,
    ;

    /** 折面朝向：LEFT=主面朝向逆时针 90°，RIGHT=顺时针 90°，STRAIGHT=主面朝向（无折面）。 */
    public fun getCornerFacing(facing: EnumFacing): EnumFacing = when (this) {
        CORNER_LEFT -> facing.rotateYCCW()
        CORNER_RIGHT -> facing.rotateY()
        STRAIGHT -> facing
    }

    public override fun getName(): String = when (this) {
        STRAIGHT -> "straight"
        CORNER_LEFT -> "corner_left"
        CORNER_RIGHT -> "corner_right"
    }

    public companion object {
        public fun byName(name: String): LegacyPegboardShape =
            values().firstOrNull { it.getName() == name } ?: STRAIGHT
    }
}
