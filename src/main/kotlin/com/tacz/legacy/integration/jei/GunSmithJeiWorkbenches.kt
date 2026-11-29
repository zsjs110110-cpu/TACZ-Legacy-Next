package com.tacz.legacy.integration.jei

import com.tacz.legacy.common.application.gunsmith.LegacyGunSmithingRuntime
import com.tacz.legacy.common.block.entity.GunSmithTableTileEntity
import com.tacz.legacy.common.item.LegacyItems
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.item.ItemStack
import net.minecraft.util.ResourceLocation

internal object GunSmithJeiWorkbenches {
    val shellItems get() = listOf(
        LegacyItems.GUN_SMITH_TABLE,
        LegacyItems.WORKBENCH_A,
        LegacyItems.WORKBENCH_B,
        LegacyItems.WORKBENCH_C,
    )

    fun catalystsByBlockId(snapshot: TACZRuntimeSnapshot): Map<ResourceLocation, List<ItemStack>> {
        val catalysts = linkedMapOf<ResourceLocation, MutableList<ItemStack>>()
        for (item in shellItems) {
            val shellId = requireNotNull(item.registryName)
            val ids = TACZGunPackPresentation.sortedBlocksForItem(snapshot, shellId).map { it.id }
                .ifEmpty { listOf(GunSmithTableTileEntity.resolveWorkbenchBlockId(shellId, snapshot)) }
            for (id in ids) {
                val stack = ItemStack(item)
                item.setBlockId(stack, id)
                catalysts.getOrPut(id, ::mutableListOf).add(stack)
            }
        }
        return catalysts
    }

    fun visibleRecipeIds(blockId: ResourceLocation, snapshot: TACZRuntimeSnapshot): List<ResourceLocation> =
        LegacyGunSmithingRuntime.visibleRecipes(
            blockId = blockId,
            selectedTab = null,
            selectedNamespaces = emptySet(),
            searchText = "",
            heldStack = ItemStack.EMPTY,
            byHandOnly = false,
            snapshot = snapshot,
        ).map { it.id }
}
