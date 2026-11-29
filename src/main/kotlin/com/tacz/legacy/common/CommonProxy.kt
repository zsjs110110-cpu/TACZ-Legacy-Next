package com.tacz.legacy.common

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.block.entity.LegacyBlockEntities
import com.tacz.legacy.common.event.GunPackSyncHandler
import com.tacz.legacy.common.event.LegacyAmmoStorageInteractionHandler
import com.tacz.legacy.common.event.LegacyCraftingAdvancementHandler
import com.tacz.legacy.common.event.LegacyEntityDamageEvent
import com.tacz.legacy.common.event.LegacyGunDisplayInteractionHandler
import com.tacz.legacy.common.event.LegacyGunSoundAngerHandler
import com.tacz.legacy.common.event.LegacyMissingMappingHandler
import com.tacz.legacy.common.event.LegacyPlayerRespawnHandler
import com.tacz.legacy.common.event.LootInjectionHandler
import com.tacz.legacy.common.event.PreventGunLeftClickHandler
import com.tacz.legacy.common.entity.shooter.RemoteEntityStateSync
import com.tacz.legacy.common.foundation.FocusedSmokeRuntime
import com.tacz.legacy.common.gui.LegacyGuiHandler
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.registry.BlockRegisterer
import com.tacz.legacy.common.registry.EntityRegisterer
import com.tacz.legacy.common.registry.ItemRegisterer
import com.tacz.legacy.common.registry.SoundRegisterer
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.util.math.BlockPos
import net.minecraft.world.World
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.network.NetworkRegistry

internal open class CommonProxy {
    init {
        MinecraftForge.EVENT_BUS.register(BlockRegisterer)
        MinecraftForge.EVENT_BUS.register(ItemRegisterer)
        MinecraftForge.EVENT_BUS.register(EntityRegisterer)
        MinecraftForge.EVENT_BUS.register(SoundRegisterer)
        MinecraftForge.EVENT_BUS.register(LegacyMissingMappingHandler)
        MinecraftForge.EVENT_BUS.register(PreventGunLeftClickHandler)
        // EV-04：潜行卸弹药箱必须在 1.12 sneak-bypass 判定前拦截（RightClickBlock）
        MinecraftForge.EVENT_BUS.register(LegacyAmmoStorageInteractionHandler)
        // EV-05：展示柜/挂板左键取物（LeftClickBlock）
        MinecraftForge.EVENT_BUS.register(LegacyGunDisplayInteractionHandler)
        MinecraftForge.EVENT_BUS.register(ShooterTickHandler)
        // 施工图 SUP-05/06：远端表现状态同步（StartTracking 初态/追踪注册表/脏广播）
        MinecraftForge.EVENT_BUS.register(RemoteEntityStateSync)
        // 施工图 EV-02：子弹抗性属性（join 注册）+ LivingHurtEvent @LOW 伤害乘法
        MinecraftForge.EVENT_BUS.register(LegacyEntityDamageEvent)
        // EV-01：重生自动换弹（AutoReloadWhenRespawn）
        MinecraftForge.EVENT_BUS.register(LegacyPlayerRespawnHandler)
        MinecraftForge.EVENT_BUS.register(FocusedSmokeRuntime)
        // 兼容层 ③ C13：枪包战利品注入（LootTableLoadEvent）
        MinecraftForge.EVENT_BUS.register(LootInjectionHandler)
        // 兼容层 ③ C2：玩家登录时同步枪包数据
        MinecraftForge.EVENT_BUS.register(GunPackSyncHandler)
        // 施工图 S2.1：枪声仇恨（GunFireEvent @LOWEST，服务端）
        MinecraftForge.EVENT_BUS.register(LegacyGunSoundAngerHandler)
        // S7 审计 §24：普通合成 → 挂板染色成就的 recipe_crafted 触发桥
        MinecraftForge.EVENT_BUS.register(LegacyCraftingAdvancementHandler)
    }

    internal open fun preInit(): Unit {
        LegacyBlockEntities.registerAll()
        TACZNetworkHandler.init()
        NetworkRegistry.INSTANCE.registerGuiHandler(TACZLegacy, LegacyGuiHandler)
        // S7（§9.3 advancements 基线补齐）：注册四个自定义进度触发器（上游默认包 advancement 引用）。
        com.tacz.legacy.common.advancement.TargetHitTrigger.register()
        com.tacz.legacy.common.advancement.GunRefitTrigger.register()
        com.tacz.legacy.common.advancement.GunRecipeCraftedTrigger.register()
        com.tacz.legacy.common.advancement.DisplayGunPlacedTrigger.register()
        com.tacz.legacy.common.advancement.LegacyPlayerKilledEntityTrigger.register()
    }

    internal open fun init(): Unit {
        // S5.3 审计 §22 补齐：弹药库升级（保留 BlockEntityTag）与挂板染色（上游 crafting/ 两配方）。
        com.tacz.legacy.common.item.LegacyAmmoStorageUpgradeRecipe.registerAll()
        com.tacz.legacy.common.item.LegacyGunPegboardDyeRecipe.registerAll()
    }

    internal open fun postInit(): Unit = Unit

    /**
     * 枪包在 `/tacz reload` 后重建客户端资产的回调。
     * 服务端（专用服）无客户端，默认空实现；由 ClientProxy 覆盖，在客户端主线程重建模型/贴图/脚本。
     */
    internal open fun onGunPackReloaded(): Unit = Unit

    internal open fun createClientGuiElement(id: Int, player: EntityPlayer, world: World, pos: BlockPos): Any? = null
}
