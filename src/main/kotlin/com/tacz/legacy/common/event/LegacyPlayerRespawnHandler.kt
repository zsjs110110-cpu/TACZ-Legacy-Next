package com.tacz.legacy.common.event

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.entity.shooter.TACZGunScriptAPI
import com.tacz.legacy.common.resource.GunDataAccessor
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.PlayerEvent

/**
 * EV-01：重生自动换弹，对齐上游 `event/PlayerRespawnEvent:14–43`。
 *
 * - 仅当 `common.AutoReloadWhenRespawn=true` 时执行（默认 false，与上游一致）；
 * - 遍历主背包 36 格（上游 `inventory.items`）里的枪；
 * - 背包直读（`reload.type=inventory`）跳过——换弹不改变其弹药来源；
 * - `fuel` 类型只消耗 1 个供弹物品，成功消耗后补满；其它类型消耗多少补多少；
 * - 创造模式不消耗，直接补满。
 */
internal object LegacyPlayerRespawnHandler {

    @SubscribeEvent
    fun onPlayerRespawn(event: PlayerEvent.PlayerRespawnEvent) {
        if (!LegacyConfigManager.common.autoReloadWhenRespawn) {
            return
        }
        val player = event.player
        if (player.world.isRemote) {
            return
        }
        val dataHolder = IGunOperator.fromLivingEntity(player).getDataHolder()
        val inventory = player.inventory.mainInventory
        for (slot in 0 until inventory.size) {
            val stack = inventory[slot]
            if (stack.isEmpty) {
                continue
            }
            val iGun = stack.item as? IGun ?: continue
            val gunData = GunDataAccessor.getGunData(iGun.getGunId(stack)) ?: continue
            val reloadType = gunData.reloadType
            if (reloadType.equals("inventory", ignoreCase = true)) {
                continue
            }
            val api = TACZGunScriptAPI.create(player, dataHolder, stack)
            val neededAmmo = api.getNeededAmmoAmount()
            if (neededAmmo <= 0) {
                continue
            }
            if (player.isCreative) {
                api.putAmmoInMagazine(neededAmmo)
            } else {
                val isFuel = reloadType.equals("fuel", ignoreCase = true)
                val consumed = api.consumeAmmoFromPlayer(if (isFuel) 1 else neededAmmo)
                api.putAmmoInMagazine(if (isFuel) neededAmmo * consumed else consumed)
            }
        }
    }
}
