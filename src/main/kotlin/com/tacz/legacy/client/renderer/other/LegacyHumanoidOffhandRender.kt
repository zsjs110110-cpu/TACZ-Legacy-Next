package com.tacz.legacy.client.renderer.other

import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.client.renderer.item.TACZGunItemRenderer
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay
import com.tacz.legacy.client.resource.pojo.display.gun.LayerGunShow
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.item.LegacyRuntimeTooltipSupport
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderHelper
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraftforge.client.event.RenderPlayerEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * CL17：第三人称副手/快捷栏挂身枪渲染。
 *
 * 对齐上游 `HumanoidOffhandRender`（1.2.0）：
 * - 副手：始终按 display 的 `offhand_show` 位姿渲染（`offhand_show: false` 关闭）；
 * - 快捷栏：仅当 display 的 `hotbar_show` 显式包含该槽位时渲染，跳过当前选中槽；
 * - 关闭开关：`client.RenderThirdPersonOffhandAndHotbarGun`（上游
 *   `DISABLE_THIRD_PERSON_OFFHAND_AND_HOTBAR_GUN_RENDER` 的取反，默认开）。
 *
 * 1.12 没有 `ItemInHandLayer` 的 TAIL 注入点，这里在 `RenderPlayerEvent.Post`
 * 重建 `RenderLivingBase#doRender` 的模型空间：
 * translate(x,y,z) → rotate(180-bodyYaw) → scale(-1,-1,1) → scale(0.9375)
 * → translate(0,-1.501,0)，再套上游 `LayerGunShow` 的 pos/rotate/scale。
 * 死亡/睡觉实体的 `applyRotations` 额外旋转未复刻：这两种姿态下跳过挂身渲染，
 * 避免把枪画到错误位置（正常站立/移动/潜行/游泳不受影响）。
 */
@SideOnly(Side.CLIENT)
internal object LegacyHumanoidOffhandRender {

    private const val BODY_SCALE = 0.9375f
    private const val MODEL_Y_OFFSET = -1.501f
    private const val PIXEL = 1.0f / 16.0f

    @SubscribeEvent
    fun onRenderPlayerPost(event: RenderPlayerEvent.Post) {
        if (!LegacyConfigManager.client.renderThirdPersonOffhandAndHotbarGun) {
            return
        }
        val player = event.entity as? EntityPlayer ?: return
        // 死亡/睡觉时 RenderPlayer.applyRotations 有额外旋转，本实现未复刻，跳过而不是画错
        if (!player.isEntityAlive || player.isPlayerSleeping) {
            return
        }
        val partialTicks = event.partialRenderTick
        val bodyYaw = interpolateRotation(player.prevRenderYawOffset, player.renderYawOffset, partialTicks)

        GlStateManager.pushMatrix()
        GlStateManager.enableRescaleNormal()
        RenderHelper.enableStandardItemLighting()
        try {
            GlStateManager.translate(event.x, event.y, event.z)
            GlStateManager.rotate(180.0f - bodyYaw, 0.0f, 1.0f, 0.0f)
            GlStateManager.scale(-1.0f, -1.0f, 1.0f)
            GlStateManager.scale(BODY_SCALE, BODY_SCALE, BODY_SCALE)
            GlStateManager.translate(0.0f, MODEL_Y_OFFSET, 0.0f)

            renderOffhandGun(player)
            renderHotbarGuns(player)
        } finally {
            RenderHelper.disableStandardItemLighting()
            GlStateManager.disableRescaleNormal()
            GlStateManager.popMatrix()
        }
    }

    private fun renderOffhandGun(player: EntityPlayer) {
        val stack = player.heldItemOffhand
        if (stack.isEmpty) return
        val iGun = stack.item as? IGun ?: return
        val display = resolveDisplay(stack, iGun) ?: return
        val show = display.offhandShow ?: return
        if (!show.isVisible) return
        renderGunItem(stack, show)
    }

    private fun renderHotbarGuns(player: EntityPlayer) {
        val inventory = player.inventory
        for (slot in 0 until 9) {
            if (slot == inventory.currentItem) {
                continue
            }
            val stack = inventory.getStackInSlot(slot)
            if (stack.isEmpty) continue
            val iGun = stack.item as? IGun ?: continue
            val display = resolveDisplay(stack, iGun) ?: continue
            val shows = display.hotbarShow
            if (shows.isNullOrEmpty()) continue
            val show = shows[slot.toString()] ?: continue
            if (!show.isVisible) continue
            renderGunItem(stack, show)
        }
    }

    private fun resolveDisplay(stack: ItemStack, iGun: IGun): GunDisplay? {
        // API-07：物品级 GunDisplayId 覆盖与第一人称/HUD 同源
        val displayId = LegacyRuntimeTooltipSupport.resolveGunDisplayId(stack, iGun) ?: return null
        return TACZClientAssetManager.getGunDisplay(displayId)
    }

    private fun renderGunItem(stack: ItemStack, show: LayerGunShow) {
        val pos = show.pos
        val rotate = show.rotate
        val scale = show.scale
        GlStateManager.pushMatrix()
        try {
            GlStateManager.translate(-pos.x() * PIXEL, 1.5f - pos.y() * PIXEL, pos.z() * PIXEL)
            GlStateManager.scale(-scale.x(), -scale.y(), scale.z())
            // 上游四元数为 z(roll)→y(yaw)→x(pitch)；GL 后乘顺序即 z、y、x
            GlStateManager.rotate(rotate.z(), 0.0f, 0.0f, 1.0f)
            GlStateManager.rotate(rotate.y(), 0.0f, 1.0f, 0.0f)
            GlStateManager.rotate(rotate.x(), 1.0f, 0.0f, 0.0f)
            TACZGunItemRenderer.renderMountedItem(stack)
        } finally {
            GlStateManager.popMatrix()
        }
    }

    private fun interpolateRotation(from: Float, to: Float, partialTicks: Float): Float {
        var delta = to - from
        while (delta < -180.0f) delta += 360.0f
        while (delta >= 180.0f) delta -= 360.0f
        return from + partialTicks * delta
    }
}
