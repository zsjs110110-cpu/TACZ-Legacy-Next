package com.tacz.legacy.client.event

import com.tacz.legacy.client.foundation.TACZAsciiFontHelper
import com.tacz.legacy.common.block.LegacyGunDisplayCaseBlock
import net.minecraft.client.Minecraft
import net.minecraft.util.EnumHand
import net.minecraft.util.text.translation.I18n
import net.minecraftforge.client.event.RenderGameOverlayEvent
import net.minecraftforge.event.entity.player.PlayerInteractEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent

/**
 * GUI07（上游 DisplayCaseLockHintOverlay + GunDisplayCaseClientInteractionEvent 的 1.12 等价）：
 * 空手（非潜行）右键展示柜 → 屏幕中央下方（+32px）显示锁状态提示文案，40 tick 后消失。
 * 只补 UI 反馈，不改方块的实际权限逻辑（onBlockActivated 不动）。
 *
 * <p>上游在 InputEvent（键盘 use + 鼠标 use）挂钩；1.12 用 {@link PlayerInteractEvent.RightClickBlock}
 * 等价触发（本来就在方块激活前、对被吞掉的点击同样触发），并限定主手空手+非潜行。</p>
 */
internal object LegacyDisplayCaseLockHint {
    /** 上游 DISPLAY_TICKS = 40。 */
    private const val DISPLAY_TICKS: Int = 40

    /** 上游 Y_OFFSET = 32（中央下方）。 */
    private const val Y_OFFSET: Int = 32

    private const val YELLOW: Int = 0xFFFF55

    private const val KEY_LOCKED_HINT: String = "gui.tacz.display_case.locked_hint"
    private const val KEY_UNLOCKED_HINT: String = "gui.tacz.display_case.unlocked_hint"

    private var message: String = ""
    private var ticksRemaining: Int = 0

    public fun show(text: String) {
        message = text
        ticksRemaining = DISPLAY_TICKS
    }

    /** 按展示柜当前锁态给提示（文案带 shift+use 组合键）。 */
    public fun showForState(locked: Boolean) {
        val mc = Minecraft.getMinecraft()
        val chord = buildChord(mc.gameSettings.keyBindSneak.displayName, mc.gameSettings.keyBindUseItem.displayName)
        show(I18n.translateToLocalFormatted(if (locked) KEY_LOCKED_HINT else KEY_UNLOCKED_HINT, chord))
    }

    /** 上游 showHintForTarget 的触发条件：空手、非潜行、右键目标为展示柜。 */
    @SubscribeEvent
    public fun onRightClickBlock(event: PlayerInteractEvent.RightClickBlock) {
        if (!event.world.isRemote) {
            return
        }
        if (event.hand != EnumHand.MAIN_HAND || !event.itemStack.isEmpty || event.entityPlayer.isSneaking) {
            return
        }
        val state = event.world.getBlockState(event.pos)
        if (state.block !is LegacyGunDisplayCaseBlock) {
            return
        }
        showForState(state.getValue(LegacyGunDisplayCaseBlock.LOCKED))
    }

    /** 上游 onClientTick：END 阶段递减，40 tick 后消失。 */
    @SubscribeEvent
    public fun onClientTick(event: TickEvent.ClientTickEvent) {
        if (event.phase == TickEvent.Phase.END && ticksRemaining > 0) {
            ticksRemaining--
        }
    }

    @SubscribeEvent
    public fun onRenderOverlay(event: RenderGameOverlayEvent.Post) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL || ticksRemaining <= 0) {
            return
        }
        val mc = Minecraft.getMinecraft()
        if (mc.gameSettings.hideGUI || mc.player == null || mc.world == null) {
            return
        }
        val width = event.resolution.scaledWidth
        val height = event.resolution.scaledHeight
        val x = (width - TACZAsciiFontHelper.getStringWidth(mc.fontRenderer, message)) / 2f
        val y = height / 2f + Y_OFFSET
        TACZAsciiFontHelper.drawString(mc.fontRenderer, message, x, y, YELLOW, false)
    }

    /** 上游 createHint 的组合键串："shift + use"（1.12：keyBindSneak + keyBindUseItem）。 */
    internal fun buildChord(sneakKey: String, useKey: String): String = "$sneakKey + $useKey"
}
