package com.tacz.legacy.client.foundation

import com.tacz.legacy.common.config.SyncedConfigHolder
import com.tacz.legacy.common.foundation.LegacyGunClock
import net.minecraft.client.Minecraft
import net.minecraftforge.event.world.WorldEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent

/**
 * [LegacyGunClock] 的客户端订阅端（施工图 S0.1）。
 * 暂停时不推进；跨世界重置 epoch；单人世界加载时本地拷贝配置快照（S0.2）。
 */
public object LegacyGunClockHooks {
    private var hadWorld: Boolean = false

    @SubscribeEvent
    public fun onClientTick(event: TickEvent.ClientTickEvent) {
        if (event.phase != TickEvent.Phase.END) {
            return
        }
        LegacyGunClock.tickOnce(Minecraft.getMinecraft().isGamePaused)
    }

    @SubscribeEvent
    public fun onWorldLoad(event: WorldEvent.Load) {
        if (!event.world.isRemote || hadWorld) {
            // 复核 §11：换维度也会触发 WorldEvent.Load；epoch 只按"会话"重置，
            // 否则跨维度时客户端时基归零而服务端 base 不变，相对时间戳跳变触发重握手风暴。
            return
        }
        hadWorld = true
        LegacyGunClock.reset()
        if (Minecraft.getMinecraft().isIntegratedServerRunning) {
            SyncedConfigHolder.copyFromLocalServer()
        }
    }

    @SubscribeEvent
    public fun onDisconnect(event: net.minecraftforge.fml.common.network.FMLNetworkEvent.ClientDisconnectionFromServerEvent) {
        hadWorld = false
        LegacyGunClock.reset()
    }
}
