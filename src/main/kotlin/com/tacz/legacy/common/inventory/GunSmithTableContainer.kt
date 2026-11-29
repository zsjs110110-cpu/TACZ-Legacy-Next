package com.tacz.legacy.common.inventory

import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime
import com.tacz.legacy.common.block.entity.GunSmithTableTileEntity
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.InventoryPlayer
import net.minecraft.inventory.Container
import net.minecraft.inventory.Slot
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.BlockPos
import net.minecraft.world.World

internal class GunSmithTableContainer(
    private val playerInventory: InventoryPlayer,
    private val world: World,
    val blockPos: BlockPos,
) : Container() {
    val blockId: ResourceLocation = (world.getTileEntity(blockPos) as? GunSmithTableTileEntity)?.resolvedBlockId() ?: DefaultAssets.DEFAULT_BLOCK_ID

    /** JEI transfer 排队的配方选中请求（实例级，对齐上游 requestedRecipeId）。 */
    private var requestedRecipeId: ResourceLocation? = null

    init {
        addHiddenPlayerInventory(playerInventory)
    }

    override fun canInteractWith(playerIn: EntityPlayer): Boolean {
        val tile = world.getTileEntity(blockPos) as? GunSmithTableTileEntity ?: return false
        return tile.resolvedBlockId() == blockId && playerIn.getDistanceSq(blockPos.x + 0.5, blockPos.y + 0.5, blockPos.z + 0.5) <= 64.0
    }

    override fun transferStackInSlot(playerIn: EntityPlayer, index: Int): ItemStack = ItemStack.EMPTY

    /** 配方能否被该工作台选中：配方存在且其 tab 在工作台的配方分组里（对齐上游 canSelectRecipe）。 */
    fun canSelectRecipe(recipeId: ResourceLocation): Boolean = canSelectRecipeForBlock(blockId, recipeId)

    /** JEI transfer 排队的配方选中请求（对齐上游 requestRecipeSelection，工作台界面在重建时消费）。 */
    fun requestRecipeSelection(recipeId: ResourceLocation) {
        requestedRecipeId = recipeId
    }

    /** 取出并清空排队的选中请求（对齐上游 consumeRecipeSelection）。 */
    fun consumeRecipeSelection(): ResourceLocation? = requestedRecipeId.also { requestedRecipeId = null }

    private fun addHiddenPlayerInventory(inventory: InventoryPlayer) {
        for (row in 0 until 3) {
            for (column in 0 until 9) {
                addSlotToContainer(Slot(inventory, column + row * 9 + 9, HIDDEN_SLOT_X, HIDDEN_SLOT_Y))
            }
        }
        for (column in 0 until 9) {
            addSlotToContainer(Slot(inventory, column, HIDDEN_SLOT_X, HIDDEN_SLOT_Y))
        }
    }

    internal companion object {
        private const val HIDDEN_SLOT_X: Int = -2000
        private const val HIDDEN_SLOT_Y: Int = -2000

        /** canSelectRecipe 的纯逻辑（不依赖 World/BlockPos，供单测直接验证）。
         *  复用 isVisibleForWorkbench（tab 分组 + recipe filter 的完整语义，与工作台界面所见一致）；
         *  未知 blockId 走 tabsForBlock 的 fallback tabs（本侧既有设计，宽松可选——登记 §10）。 */
        internal fun canSelectRecipeForBlock(blockId: ResourceLocation, recipeId: ResourceLocation): Boolean {
            val recipe = LegacyGunSmithingRuntime.recipes()[recipeId] ?: return false
            return LegacyGunSmithingRuntime.isVisibleForWorkbench(recipe, blockId)
        }
    }
}
