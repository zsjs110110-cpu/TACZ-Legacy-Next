package com.tacz.legacy.common.item

import com.tacz.legacy.common.block.LegacyGunPegboardBlock
import net.minecraft.block.state.IBlockState
import net.minecraft.client.util.ITooltipFlag
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagInt
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.BlockPos
import net.minecraft.world.World
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * 挂板物品（上游 GunPegboardItem 的 1.12 等价；上游 DyeableLeatherItem → 本侧 NBT 染色键）。
 *
 * 放置时延续目标挂板颜色（点在已有挂板上=继承色）；掉落时保留非继承色。
 */
internal class LegacyGunPegboardItem(block: LegacyGunPegboardBlock) : LegacyBlockItem(block) {
    public override fun placeBlockAt(
        stack: ItemStack,
        player: EntityPlayer,
        world: World,
        pos: BlockPos,
        side: EnumFacing,
        hitX: Float,
        hitY: Float,
        hitZ: Float,
        newState: IBlockState,
    ): Boolean {
        // 延续色：点在已有挂板面上（放置位置邻面是挂板）→继承其颜色。
        var color = if (stack.hasTagCompound() && stack.tagCompound!!.hasKey(COLOR_TAG, 99)) {
            stack.tagCompound!!.getInteger(COLOR_TAG)
        } else {
            -1
        }
        var inheritedColor = false
        val targetPos = pos.offset(side.opposite)
        if (color < 0 && world.getBlockState(targetPos).block is LegacyGunPegboardBlock) {
            val te = world.getTileEntity(targetPos)
            if (te is com.tacz.legacy.common.block.entity.GunPegboardTileEntity) {
                color = te.getColor()
                inheritedColor = color >= 0
            }
        }
        val placed = super.placeBlockAt(stack, player, world, pos, side, hitX, hitY, hitZ, newState)
        if (placed) {
            val te = world.getTileEntity(pos)
            if (te is com.tacz.legacy.common.block.entity.GunPegboardTileEntity) {
                te.setColor(color, inheritedColor)
            }
        }
        return placed
    }

    @SideOnly(Side.CLIENT)
    public override fun addInformation(
        stack: ItemStack,
        worldIn: World?,
        tooltip: MutableList<String>,
        flagIn: ITooltipFlag,
    ) {
        super.addInformation(stack, worldIn, tooltip, flagIn)
        tooltip.add(net.minecraft.client.resources.I18n.format("tooltip.tacz.gun_pegboard.dye"))
        tooltip.add(net.minecraft.client.resources.I18n.format("tooltip.tacz.gun_pegboard.link_color"))
    }

    public companion object {
        public const val COLOR_TAG: String = "PegboardColor"

        public fun setColor(stack: ItemStack, color: Int) {
            if (color < 0) {
                stack.tagCompound?.removeTag(COLOR_TAG)
                return
            }
            stack.setTagInfo(COLOR_TAG, NBTTagInt(color and 0xFFFFFF))
        }

        public fun getColor(stack: ItemStack): Int =
            if (stack.hasTagCompound() && stack.tagCompound!!.hasKey(COLOR_TAG, 99)) {
                stack.tagCompound!!.getInteger(COLOR_TAG) and 0xFFFFFF
            } else {
                -1
            }
    }
}
