package com.tacz.legacy.common.foundation

import net.minecraft.world.World
import net.minecraftforge.fml.common.FMLCommonHandler

/**
 * 暂停感知的枪械时基（上游 `GunTime` 的 1.12 等价物，施工图 S0.1）。
 *
 * 上游用 SBM 的 AnimationClock 跟随单机暂停；1.12.2 没有该机制：
 * - 客户端时基 = client tick 计数 × 50ms，只在未暂停的 `ClientTickEvent.END` 推进
 *   （订阅在 [com.tacz.legacy.common.foundation.LegacyGunClockHooks]）；
 * - 服务端时基 = `world.totalWorldTime` × 50ms（单人暂停时集成服停 tick，天然暂停感知）。
 *
 * 两侧 epoch 不同没关系：登录握手（SyncBaseTimestamp）各自记录"本地 now"作 base，
 * 协议里传的是相对时长；暂停造成的漂移由既有 alpha ±300/600ms 重握手兜底。
 *
 * 边界（刻意保留墙钟）：HUD 命中标记/击杀计数、改装界面变换动画、FocusedSmoke 探针——
 * 它们是 UI 反馈或测量工具，不属于"枪械动画与冷却"的统一范围。
 */
public object LegacyGunClock {
    public const val MILLIS_PER_TICK: Long = 50L

    private val clientClockLock = Any()

    public data class ClientSnapshot(public val timestamp: Long, public val epoch: Long)

    /** One coherent clock/epoch sample across Netty and the client thread. */
    @JvmStatic
    public fun clientSnapshot(): ClientSnapshot = synchronized(clientClockLock) {
        ClientSnapshot(clientTicks * MILLIS_PER_TICK, epoch)
    }

    private var clientTicks: Long = 0L
    private var epoch: Long = 0L

    @JvmStatic
    public fun clientNowMillis(): Long = synchronized(clientClockLock) { clientTicks * MILLIS_PER_TICK }

    /** 时基失效代数（CL09）：每次 [reset] 递增——弹壳等持有相对时间戳的消费者用它判"旧世界残留"。 */
    @JvmStatic
    public fun currentEpoch(): Long = synchronized(clientClockLock) { epoch }

    @JvmStatic
    public fun serverNowMillis(world: World): Long = world.totalWorldTime * MILLIS_PER_TICK

    /** Use the clock of the logical side that owns the action and its timestamps. */
    @JvmStatic
    public fun actionNowMillis(world: World): Long =
        if (world.isRemote) clientNowMillis() else serverNowMillis(world)

    /** 调度器默认时基：拿得到服务端世界就用世界 tick，拿不到（单测/早期）退回墙钟。 */
    @JvmStatic
    public fun serverNowMillisOrWall(): Long {
        val server = FMLCommonHandler.instance().minecraftServerInstance
        return if (server != null) server.entityWorld.totalWorldTime * MILLIS_PER_TICK else System.currentTimeMillis()
    }

    @JvmStatic
    public fun reset() {
        synchronized(clientClockLock) {
            clientTicks = 0L
            epoch++
        }
    }

    /** 纯逻辑入口，单测直接驱动；事件订阅只是把它接到客户端 tick 上。 */
    @JvmStatic
    public fun tickOnce(paused: Boolean) {
        synchronized(clientClockLock) {
            if (!paused) clientTicks++
        }
    }

    /**
     * 握手捕获值的主线程落地策略（§60 跨 epoch 首发回归）。
     *
     * 登录期 [ServerMessageSyncBaseTimestamp] 的捕获发生在 Netty 线程，可能早于主线程
     * 首次 `WorldEvent.Load` 的 [reset]。旧 epoch 的捕获值若在 reset 后落地成 base，
     * 之后所有相对时间戳都会变成负数（实测 base=79250、relative=-70150），
     * 服务端首发冷却被算成 70 秒。因此：
     * - 捕获 epoch 与落地 epoch 不一致 → 跨 epoch，弃用捕获值；
     * - 捕获值大于当前时钟 → 非单调，同样是旧 epoch/异常时钟，弃用；
     * - 其余情况保持原值（同一 epoch 的正常握手语义不变）。
     *
     * 弃用时退回 `applyNow`（主线程此刻的时钟），等价于把握手延后到落地瞬间，
     * 不改变协议方向，也不放宽服务端的 alpha 网络校验。
     */
    @JvmStatic
    public fun resolveHandshakeBase(captured: Long, captureEpoch: Long, applyEpoch: Long, applyNow: Long): Long {
        if (captureEpoch != applyEpoch || captured > applyNow) {
            return applyNow
        }
        return captured
    }
}
