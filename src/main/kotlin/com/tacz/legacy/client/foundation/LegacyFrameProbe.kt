package com.tacz.legacy.client.foundation

import com.tacz.legacy.TACZLegacy
import net.minecraft.client.Minecraft
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly

/**
 * S4.2 frame-time 探针（TACZ_PROBE=frameprobe 开启，与 S0 sounddebug 同机制）：
 * 每 2 秒打一行当前 fps，供 VBO 开/关的活环境性能对比（施工图 S4.2 验收项）。
 */
@SideOnly(Side.CLIENT)
public object LegacyFrameProbe {
    private const val LOG_INTERVAL_MS = 2000L

    private val enabled: Boolean =
        System.getenv("TACZ_PROBE")?.split(',')?.any { it.trim().equals("frameprobe", ignoreCase = true) } == true

    private var nextLogAt: Long = 0L

    @SubscribeEvent
    public fun onRenderTick(event: TickEvent.RenderTickEvent) {
        if (!enabled || event.phase != TickEvent.Phase.END) {
            return
        }
        val now = System.currentTimeMillis()
        if (now < nextLogAt) {
            return
        }
        nextLogAt = now + LOG_INTERVAL_MS
        val mc = Minecraft.getMinecraft()
        val fps = Minecraft.getDebugFPS()
        val world = if (mc.world != null) "in-world" else "menu"
        // 只打日志：不往聊天栏打印，避免污染 VBO 开/关的逐位截图对照
        TACZLegacy.logger.info("[FrameProbe] fps={} ({})", fps, world)
    }
}
