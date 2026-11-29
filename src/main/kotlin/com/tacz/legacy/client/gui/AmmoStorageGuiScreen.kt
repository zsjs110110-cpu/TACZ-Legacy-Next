package com.tacz.legacy.client.gui

import com.tacz.legacy.common.inventory.AmmoStorageContainer
import com.tacz.legacy.common.inventory.LegacyAmmoStorageAction
import com.tacz.legacy.common.network.ClientMessageAmmoStorageClick
import net.minecraft.client.resources.I18n
import com.tacz.legacy.common.network.TACZNetworkHandler
import net.minecraft.client.gui.Gui
import net.minecraft.client.gui.inventory.GuiContainer
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.RenderHelper
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.inventory.Container
import net.minecraft.inventory.IInventory
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import org.lwjgl.input.Mouse

/**
 * S5.3：弹药库界面（上游 AmmoStorageScreen 的 1.12.2 等价）。
 *
 * 用原版 generic_54 纹理拼接：顶 17px + 状态带 26px（1px 拉伸）+ 3 行槽 + 底 96px。
 * 容量满度条三段色 + 条目右下角缩写数量标签 + 虚拟条目点击（shift=快搬/右=半取/左=整取）。
 */
internal class AmmoStorageGuiScreen(
    container: AmmoStorageContainer,
    playerInventory: IInventory,
) : GuiContainer(container as Container) {

    private val menu: AmmoStorageContainer = container
    private var virtualClickButton = -1

    init {
        xSize = 176
        ySize = 114 + AmmoStorageContainer.STORAGE_ROWS * 18 + AmmoStorageContainer.STATUS_HEIGHT
    }

    override fun drawGuiContainerBackgroundLayer(partialTicks: Float, mouseX: Int, mouseY: Int) {
        GlStateManager.color(1f, 1f, 1f, 1f)
        mc.textureManager.bindTexture(CONTAINER_LOCATION)
        val storageHeight = AmmoStorageContainer.STORAGE_ROWS * 18 + 17 + AmmoStorageContainer.STATUS_HEIGHT
        // 顶部 17px
        drawTexturedModalRect(guiLeft, guiTop, 0, 0, xSize, 17)
        // 状态带 26px：用 1px 高（v=7）纵向拉伸
        for (i in 0 until AmmoStorageContainer.STATUS_HEIGHT) {
            drawTexturedModalRect(guiLeft, guiTop + 17 + i, 0, 7, xSize, 1)
        }
        // 3 行槽
        drawTexturedModalRect(guiLeft, guiTop + 17 + AmmoStorageContainer.STATUS_HEIGHT, 0, 17, xSize, AmmoStorageContainer.STORAGE_ROWS * 18)
        // 底部 96px
        drawTexturedModalRect(guiLeft, guiTop + storageHeight, 0, 126, xSize, 96)
        renderCapacity()
        // 条目渲染
        val entries = menu.getEntries()
        RenderHelper.enableGUIStandardItemLighting()
        for (i in entries.indices) {
            val entry = entries[i]
            val x = guiLeft + AmmoStorageContainer.INVENTORY_X + i % AmmoStorageContainer.STORAGE_COLUMNS * 18
            val y = guiTop + AmmoStorageContainer.STORAGE_Y + i / AmmoStorageContainer.STORAGE_COLUMNS * 18
            itemRender.renderItemAndEffectIntoGUI(entry.sample, x, y)
            renderSizeLabel(x, y, formatCount(entry.count))
        }
        RenderHelper.disableStandardItemLighting()
        // 悬停高亮
        val hovered = getVirtualCell(mouseX, mouseY)
        if (hovered >= 0) {
            val x = guiLeft + AmmoStorageContainer.INVENTORY_X + hovered % AmmoStorageContainer.STORAGE_COLUMNS * 18
            val y = guiTop + AmmoStorageContainer.STORAGE_Y + hovered / AmmoStorageContainer.STORAGE_COLUMNS * 18
            GlStateManager.disableLighting()
            GlStateManager.disableDepth()
            GlStateManager.colorMask(true, true, true, false)
            drawGradientRect(x, y, x + 16, y + 16, -0x807F80, -0x807F80)
            GlStateManager.colorMask(true, true, true, true)
            GlStateManager.enableLighting()
            GlStateManager.enableDepth()
        }
    }

    override fun drawScreen(mouseX: Int, mouseY: Int, partialTicks: Float) {
        drawDefaultBackground()
        super.drawScreen(mouseX, mouseY, partialTicks)
        renderAmmoTooltip(mouseX, mouseY)
    }

    private fun renderAmmoTooltip(mouseX: Int, mouseY: Int) {
        // 状态带 tooltip
        if (isPointInRegion(8, 17, 160, 21, mouseX, mouseY)) {
            drawHoveringText(
                listOf(
                    I18n.format("gui.tacz.ammo_storage.capacity_detail", menu.getUsedStacks(), menu.getCapacityStacks()),
                    I18n.format("gui.tacz.ammo_storage.free_capacity", maxOf(0, menu.getCapacityStacks() - menu.getUsedStacks())),
                ),
                mouseX, mouseY,
            )
            return
        }
        val cell = getVirtualCell(mouseX, mouseY)
        val entries = menu.getEntries()
        if (cell in entries.indices && draggedStack().isEmpty) {
            val entry = entries[cell]
            val tooltip = ArrayList<String>(entry.sample.getTooltip(mc.player, if (mc.gameSettings.advancedItemTooltips) net.minecraft.client.util.ITooltipFlag.TooltipFlags.ADVANCED else net.minecraft.client.util.ITooltipFlag.TooltipFlags.NORMAL))
            tooltip.add(
                I18n.format("gui.tacz.ammo_storage.count", entry.count)
                    .replace('&', '\u00a7'),
            )
            val remainingLine = I18n.format("gui.tacz.ammo_storage.remaining", entry.remainingCapacity)
            tooltip.add(if (entry.remainingCapacity == 0L) "\u00a7c$remainingLine" else "\u00a77$remainingLine")
            drawHoveringText(tooltip, mouseX, mouseY)
        }
    }

    override fun mouseClicked(mouseX: Int, mouseY: Int, mouseButton: Int) {
        val cell = getVirtualCell(mouseX, mouseY)
        if (cell >= 0 && (mouseButton == 0 || mouseButton == 1)) {
            val entryId = if (cell < menu.getEntries().size) menu.getEntries()[cell].id else -1
            val action = if (isShiftKeyDown()) {
                LegacyAmmoStorageAction.QUICK_MOVE
            } else if (mouseButton == 1) {
                LegacyAmmoStorageAction.PICKUP_HALF
            } else {
                LegacyAmmoStorageAction.PICKUP
            }
            TACZNetworkHandler.sendToServer(ClientMessageAmmoStorageClick(menu.windowId, entryId, action))
            virtualClickButton = mouseButton
            return
        }
        super.mouseClicked(mouseX, mouseY, mouseButton)
    }

    override fun mouseClickMove(mouseX: Int, mouseY: Int, clickedMouseButton: Int, timeSinceLastClick: Long) {
        if (virtualClickButton >= 0) {
            return
        }
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick)
    }

    override fun mouseReleased(mouseX: Int, mouseY: Int, state: Int) {
        if (state == virtualClickButton) {
            virtualClickButton = -1
            return
        }
        super.mouseReleased(mouseX, mouseY, state)
    }

    private fun getVirtualCell(mouseX: Int, mouseY: Int): Int {
        for (cell in 0 until AmmoStorageContainer.STORAGE_SLOT_COUNT) {
            val x = AmmoStorageContainer.INVENTORY_X + cell % AmmoStorageContainer.STORAGE_COLUMNS * 18
            val y = AmmoStorageContainer.STORAGE_Y + cell / AmmoStorageContainer.STORAGE_COLUMNS * 18
            if (isPointInRegion(x, y, 16, 16, mouseX, mouseY)) {
                return cell
            }
        }
        return -1
    }

    private fun renderCapacity() {
        val font = fontRenderer
        val capacity = I18n.format("gui.tacz.ammo_storage.capacity", menu.getUsedStacks(), menu.getCapacityStacks())
        val types = I18n.format("gui.tacz.ammo_storage.types", menu.getEntries().size, AmmoStorageContainer.STORAGE_SLOT_COUNT)
        font.drawStringWithShadow(
            capacity,
            (guiLeft + 8).toFloat(), (guiTop + 18).toFloat(), 0x404040,
        )
        val typesColor = if (menu.getEntries().size == AmmoStorageContainer.STORAGE_SLOT_COUNT) 0xAA3030 else 0x404040
        font.drawStringWithShadow(
            types,
            (guiLeft + xSize - 8 - font.getStringWidth(types)).toFloat(), (guiTop + 18).toFloat(), typesColor,
        )
        val x = guiLeft + 8
        val y = guiTop + 31
        val fullness = if (menu.getCapacityStacks() <= 0) 0.0
        else minOf(1.0, menu.getUsedStacks().toDouble() / menu.getCapacityStacks())
        val color = when {
            fullness >= 1.0 -> 0xFFC45A48.toInt()
            fullness >= 0.75 -> 0xFFD7A744.toInt()
            else -> 0xFF65A85C.toInt()
        }
        Gui.drawRect(x, y, x + 160, y + 6, 0xFF373737.toInt())
        Gui.drawRect(x + 1, y + 1, x + 159, y + 5, 0xFF777777.toInt())
        Gui.drawRect(x + 1, y + 1, x + 1 + Math.round(158 * fullness).toInt(), y + 5, color)
    }

    private fun formatCount(count: Long): String = when {
        count >= 1_000_000_000L -> formatCompact(count, 1_000_000_000L, "b")
        count >= 1_000_000L -> formatCompact(count, 1_000_000L, "m")
        count >= 1_000L -> formatCompact(count, 1_000L, "k")
        else -> count.toString()
    }

    private fun formatCompact(count: Long, unit: Long, suffix: String): String {
        val whole = count / unit
        val decimal = count % unit / (unit / 10)
        return if (decimal == 0L || whole >= 10) "$whole$suffix" else "$whole.$decimal$suffix"
    }

    private fun renderSizeLabel(x: Int, y: Int, text: String) {
        val scale = 0.666f
        GlStateManager.pushMatrix()
        GlStateManager.disableDepth()
        GlStateManager.translate(0f, 0f, 200f)
        GlStateManager.scale(scale, scale, 1f)
        fontRenderer.drawStringWithShadow(
            text,
            ((x + 17 - fontRenderer.getStringWidth(text) * scale) / scale),
            ((y + 12) / scale),
            0xFFFFFFFF.toInt(),
        )
        GlStateManager.popMatrix()
        GlStateManager.enableDepth()
    }

    private fun draggedStack(): ItemStack = menu.getCarriedStack()

    companion object {
        private val CONTAINER_LOCATION = ResourceLocation("textures/gui/container/generic_54.png")
    }
}
