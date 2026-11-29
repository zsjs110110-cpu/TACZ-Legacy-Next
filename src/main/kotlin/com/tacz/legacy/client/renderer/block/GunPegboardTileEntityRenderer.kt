package com.tacz.legacy.client.renderer.block

import com.tacz.legacy.client.renderer.item.TACZGunItemRenderer
import com.tacz.legacy.common.block.LegacyGunPegboardBlock
import com.tacz.legacy.common.block.LegacyGunPegboardSlotHelper
import com.tacz.legacy.common.block.entity.GunPegboardTileEntity
import com.tacz.legacy.common.item.LegacyGunPegboardItemConfigRead
import net.minecraft.block.state.IBlockState
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.OpenGlHelper
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer
import net.minecraft.item.ItemBlock
import net.minecraft.item.ItemStack
import net.minecraft.util.EnumFacing
import net.minecraft.util.math.RayTraceResult
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL13
import org.lwjgl.opengl.GL14

/**
 * 挂板 TESR（上游 GunPegboardRenderer 的 1.12 等价：动态逐帧渲染，无 SBM 静态 mesh）。
 *
 * 逐槽渲染物品：上游 DisplayItemTransforms 矩阵链
 * translate(0.5,0.5,0.5)+rotateY(180+facing*90)+translate(x,y,offset)+rotateZ(rotation*45)+scale(0.5)。
 * 发光板恒定满亮度（pack(15,15)）。
 */
@SideOnly(Side.CLIENT)
internal class GunPegboardTileEntityRenderer : TileEntitySpecialRenderer<GunPegboardTileEntity>() {
    private var lastRenderRevision: Int = -1
    private val previousTextureEnv = IntArray(PREVIEW_TEXTURE_ENV.size)
    private val previousTextureColor = BufferUtils.createFloatBuffer(4)
    private val previewTextureColor = BufferUtils.createFloatBuffer(4).apply {
        put(1f).put(1f).put(1f).put(PREVIEW_ALPHA)
        flip()
    }

    override fun render(
        te: GunPegboardTileEntity,
        x: Double,
        y: Double,
        z: Double,
        partialTicks: Float,
        destroyStage: Int,
        alpha: Float,
    ) {
        renderPegboardItems(te, x, y, z)
        lastRenderRevision = te.getRenderRevision()
    }

    private fun renderPegboardItems(te: GunPegboardTileEntity, x: Double, y: Double, z: Double) {
        val world = te.world ?: return
        val pos = te.pos
        val state = world.getBlockState(pos)
        if (state.block !is LegacyGunPegboardBlock) {
            return
        }
        val glowing = (state.block as LegacyGunPegboardBlock).glowing
        val prevLightmapX = OpenGlHelper.lastBrightnessX
        val prevLightmapY = OpenGlHelper.lastBrightnessY
        for (slot in 0 until LegacyGunPegboardSlotHelper.SLOT_COUNT) {
            val stack: ItemStack = te.getItem(slot) ?: continue
            val slotFacing = LegacyGunPegboardSlotHelper.getSlotFacing(state, slot)
            val row = (slot % LegacyGunPegboardSlotHelper.SLOTS_PER_FACE) / LegacyGunPegboardSlotHelper.GRID_SIZE
            val column = slot % LegacyGunPegboardSlotHelper.GRID_SIZE
            GlStateManager.pushMatrix()
            applyTransform(x, y, z, slotFacing, row, column, te.getRotation(slot))
            if (glowing) {
                OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240f, 240f)
            }
            renderPegboardItem(stack)
            GlStateManager.popMatrix()
        }
        val held = Minecraft.getMinecraft().player?.heldItemMainhand
        if (held != null && !held.isEmpty) {
            val slot = previewSlotFor(te, held)
            if (slot >= 0) {
                if (glowing) {
                    OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240f, 240f)
                }
                renderPlacementPreview(state, x, y, z, slot, held)
            }
        }
        if (glowing) {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, prevLightmapX, prevLightmapY)
        }
    }

    /** 上游 DisplayItemTransforms.apply 的 1.12 等价矩阵链：
     * translate(0.5)+rotateY(180 - slotFacing.horizontalIndex*90)+translate(x,y,offset)+rotateZ+scale(0.5)。
     * 折面槽位直接用 slotFacing 旋转（上游无额外变换）；row 0 在底部（上游 y=(row+0.5)/4-0.5）。 */
    private fun applyTransform(
        x: Double,
        y: Double,
        z: Double,
        slotFacing: EnumFacing,
        row: Int,
        column: Int,
        rotation: Int,
    ) {
        val gridSize = LegacyGunPegboardSlotHelper.GRID_SIZE
        val u = (column + 0.5) / gridSize - 0.5
        val v = (row + 0.5) / gridSize - 0.5
        val offset = ITEM_FRAME_ITEM_OFFSET
        GlStateManager.translate(x.toFloat() + 0.5f, y.toFloat() + 0.5f, z.toFloat() + 0.5f)
        GlStateManager.rotate(180f - slotFacing.horizontalIndex * 90f, 0f, 1f, 0f)
        GlStateManager.translate(u.toFloat(), v.toFloat(), offset)
        GlStateManager.rotate(rotation * 45f, 0f, 0f, 1f)
        GlStateManager.scale(0.5f, 0.5f, 0.5f)
    }

    private fun renderPegboardItem(stack: ItemStack) {
        TACZGunItemRenderer.renderMountedItem(stack, scale = 0.55f)
    }

    private fun renderPlacementPreview(
        state: IBlockState,
        x: Double,
        y: Double,
        z: Double,
        slot: Int,
        stack: ItemStack,
    ) {
        val slotFacing = LegacyGunPegboardSlotHelper.getSlotFacing(state, slot)
        val row = (slot % LegacyGunPegboardSlotHelper.SLOTS_PER_FACE) / LegacyGunPegboardSlotHelper.GRID_SIZE
        val column = slot % LegacyGunPegboardSlotHelper.GRID_SIZE
        val activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)
        val depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK)
        val blending = GL11.glGetBoolean(GL11.GL_BLEND)
        val srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB)
        val dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB)
        val srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA)
        val dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA)
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit)
        previousTextureColor.clear()
        GL11.glGetTexEnv(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_COLOR, previousTextureColor)
        for ((index, setting) in PREVIEW_TEXTURE_ENV.withIndex()) {
            previousTextureEnv[index] = GL11.glGetTexEnvi(GL11.GL_TEXTURE_ENV, setting.first)
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, setting.first, setting.second)
        }
        GL11.glTexEnv(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_COLOR, previewTextureColor)
        GlStateManager.pushMatrix()
        try {
            GlStateManager.depthMask(false)
            applyTransform(x, y, z, slotFacing, row, column, 0)
            renderPegboardItem(stack)
        } finally {
            GlStateManager.popMatrix()
            GlStateManager.depthMask(depthWrite)
            GlStateManager.tryBlendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha)
            if (blending) GlStateManager.enableBlend() else GlStateManager.disableBlend()
            GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit)
            for ((index, setting) in PREVIEW_TEXTURE_ENV.withIndex()) {
                GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, setting.first, previousTextureEnv[index])
            }
            GL11.glTexEnv(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_COLOR, previousTextureColor)
            GlStateManager.setActiveTexture(activeTexture)
        }
    }

    override fun isGlobalRenderer(te: GunPegboardTileEntity): Boolean = false

    public companion object {
        /** 上游 ITEM_FRAME_ITEM_OFFSET=0.4375-3/16（物品挂在板面外侧）。 */
        public const val ITEM_FRAME_ITEM_OFFSET: Float = (0.4375f - 3f / 16f)

        /** 放置预览透明度（上游 0.65）。 */
        public const val PREVIEW_ALPHA: Float = 0.65f

        // The vanilla item renderer sets its own draw color. Modulate the sampled alpha so
        // the preview keeps the item's texture cutouts and works for baked and built-in models.
        private val PREVIEW_TEXTURE_ENV = arrayOf(
            GL11.GL_TEXTURE_ENV_MODE to GL13.GL_COMBINE,
            GL13.GL_COMBINE_RGB to GL11.GL_MODULATE,
            GL13.GL_SOURCE0_RGB to GL11.GL_TEXTURE,
            GL13.GL_SOURCE1_RGB to GL13.GL_PREVIOUS,
            GL13.GL_OPERAND0_RGB to GL11.GL_SRC_COLOR,
            GL13.GL_OPERAND1_RGB to GL11.GL_SRC_COLOR,
            GL13.GL_RGB_SCALE to 1,
            GL13.GL_COMBINE_ALPHA to GL11.GL_MODULATE,
            GL13.GL_SOURCE0_ALPHA to GL11.GL_TEXTURE,
            GL13.GL_SOURCE1_ALPHA to GL13.GL_CONSTANT,
            GL13.GL_OPERAND0_ALPHA to GL11.GL_SRC_ALPHA,
            GL13.GL_OPERAND1_ALPHA to GL11.GL_SRC_ALPHA,
            GL11.GL_ALPHA_SCALE to 1,
        )

        /** Use the block hit sent by a normal click, including reach and obstructions. */
        @SideOnly(Side.CLIENT)
        public fun previewSlotFor(te: GunPegboardTileEntity, held: ItemStack): Int {
            val mc = Minecraft.getMinecraft()
            val player = mc.player ?: return -1
            if (player.isSneaking || player.isSpectator) return -1
            val hit = mc.objectMouseOver ?: return -1
            if (hit.typeOfHit != RayTraceResult.Type.BLOCK || hit.blockPos != te.pos) return -1
            if ((held.item as? ItemBlock)?.block is LegacyGunPegboardBlock ||
                !LegacyGunPegboardItemConfigRead.canPlace(held)
            ) return -1
            val world = te.world ?: return -1
            val state = world.getBlockState(te.pos)
            if (state.block !is LegacyGunPegboardBlock) return -1
            val slot = LegacyGunPegboardSlotHelper.getDisplaySlot(state, te.pos, hit)
            if (slot < 0) return -1
            if (te.getItem(slot) != null) return -1
            return slot
        }
    }
}
