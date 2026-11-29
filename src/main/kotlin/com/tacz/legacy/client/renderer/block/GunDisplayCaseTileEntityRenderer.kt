package com.tacz.legacy.client.renderer.block

import com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock
import com.tacz.legacy.common.block.LegacyGunDisplayCaseSlotHelper
import com.tacz.legacy.common.block.entity.GunDisplayCaseTileEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.block.model.ItemCameraTransforms
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer
import net.minecraft.client.renderer.texture.TextureMap
import net.minecraft.item.ItemStack
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.BlockPos
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * 展示柜物品渲染（上游 com.tacz.guns.client.renderer.block.GunDisplayCaseRenderer 的 1.12 等价）。
 *
 * 上游 DisplayGunMeshGroup（SBM 静态 mesh 缓存）不移植——1.12 全走动态 renderItem
 * （A 类差异，UPSTREAM-DIFF §10；S4.2 移交的 DISPLAY_GUN_VBO 评估结论：不做静态 VBO）。
 * 展示柜恒满亮度渲染（isDisplayGlowing=true）。
 */
@SideOnly(Side.CLIENT)
internal class GunDisplayCaseTileEntityRenderer : TileEntitySpecialRenderer<GunDisplayCaseTileEntity>() {
    public companion object {
        /** 上游 GunDisplayCaseRenderer.ITEM_OFFSET = 0.4375 - 3/16（与挂板同值）。 */
        private const val CASE_ITEM_OFFSET: Double = 0.4375 - 3.0 / 16.0
    }

    override fun render(
        te: GunDisplayCaseTileEntity,
        x: Double,
        y: Double,
        z: Double,
        partialTicks: Float,
        destroyStage: Int,
        alpha: Float,
    ) {
        super.render(te, x, y, z, partialTicks, destroyStage, alpha)
        val state = te.world.getBlockState(te.pos)
        if (state.block !is LegacyGunDisplayCaseBlock) {
            return
        }
        val facing = state.getValue(LegacyGunDisplayCaseBlock.FACING)
        for (slot in 0 until GunDisplayCaseTileEntity.SLOT_COUNT) {
            val stack = te.getItem(slot)
            if (stack.isEmpty) {
                continue
            }
            renderCaseItem(stack, slot, facing, te.pos, x, y, z, te.getRotation(slot))
        }
    }

    private fun renderCaseItem(
        stack: ItemStack,
        slot: Int,
        facing: EnumFacing,
        pos: BlockPos,
        x: Double,
        y: Double,
        z: Double,
        rotation: Int,
    ) {
        val row = slot / LegacyGunDisplayCaseSlotHelper.GRID_SIZE
        val col = slot % LegacyGunDisplayCaseSlotHelper.GRID_SIZE
        val u = (col + 0.5) / LegacyGunDisplayCaseSlotHelper.GRID_SIZE
        val v = (row + 0.5) / LegacyGunDisplayCaseSlotHelper.GRID_SIZE

        GlStateManager.pushMatrix()
        GlStateManager.translate(x + 0.5, y + 0.5, z + 0.5)
        // 上游 DisplayItemTransforms：rotateY(180 - facing*90)（审计 §22 修正符号：旧 180+ 使 E/W 物品贴反侧）。
        GlStateManager.rotate(180f - facing.horizontalIndex * 90f, 0.0f, 1.0f, 0.0f)
        GlStateManager.translate(u - 0.5, v - 0.5, CASE_ITEM_OFFSET)
        GlStateManager.rotate(rotation * 45f, 0.0f, 0.0f, 1.0f)
        GlStateManager.scale(0.5f, 0.5f, 0.5f)
        // 展示柜恒满亮度（上游 pack(15,15)）。
        val lastX = net.minecraft.client.renderer.OpenGlHelper.lastBrightnessX
        val lastY = net.minecraft.client.renderer.OpenGlHelper.lastBrightnessY
        net.minecraft.client.renderer.OpenGlHelper.setLightmapTextureCoords(net.minecraft.client.renderer.OpenGlHelper.lightmapTexUnit, 240f, 240f)
        try {
            Minecraft.getMinecraft().renderEngine.bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE)
            Minecraft.getMinecraft().renderItem.renderItem(stack, ItemCameraTransforms.TransformType.FIXED)
        } finally {
            net.minecraft.client.renderer.OpenGlHelper.setLightmapTextureCoords(net.minecraft.client.renderer.OpenGlHelper.lightmapTexUnit, lastX, lastY)
        }
        GlStateManager.popMatrix()
    }

    override fun isGlobalRenderer(te: GunDisplayCaseTileEntity): Boolean = false
}
