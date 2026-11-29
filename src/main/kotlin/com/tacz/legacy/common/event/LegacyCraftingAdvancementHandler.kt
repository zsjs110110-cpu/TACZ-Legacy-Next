package com.tacz.legacy.common.event

import com.tacz.legacy.common.advancement.GunRecipeCraftedTrigger
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.inventory.InventoryCrafting
import net.minecraft.item.crafting.CraftingManager
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.PlayerEvent

/**
 * Bridges ordinary 1.12 crafting to the recipe-ID criterion used by TaCZ advancements.
 */
internal object LegacyCraftingAdvancementHandler {
    @SubscribeEvent
    fun onItemCrafted(event: PlayerEvent.ItemCraftedEvent) {
        val player = event.player as? EntityPlayerMP ?: return
        if (player.world.isRemote) {
            return
        }
        val trigger = GunRecipeCraftedTrigger.get()
        if (!trigger.hasListeners(player)) {
            return
        }
        val matrix = event.craftMatrix as? InventoryCrafting ?: return
        val recipeId = CraftingManager.findMatchingRecipe(matrix, player.world)?.registryName ?: return
        trigger.trigger(player, recipeId)
    }
}
