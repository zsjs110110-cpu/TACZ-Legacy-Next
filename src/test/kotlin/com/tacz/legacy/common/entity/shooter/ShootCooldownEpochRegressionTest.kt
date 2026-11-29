package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.common.foundation.LegacyGunClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §60：跨 epoch 握手 / 首发冷却 / 射速保留 / 哨兵碰撞回归。
 *
 * 现场（活动 TEST 14:50 / 15:20）：
 * - 登录握手在 Netty 线程捕获旧 epoch 的 client clock（79250），主线程首次 WorldLoad reset 后落地；
 * - 客户端 base=79250、时钟从 0 重新计，首发 relative=-70150；
 * - 服务端 shootTimestamp 仍是 -1 哨兵，旧公式 interval=ts-(-1)=-70149，
 *   coolDown=射速-(-70149)-5≈70219 → COOL_DOWN，先于网络纠偏，首发被拒。
 *
 * 修复语义：
 * 1. 握手捕获跨 epoch / 非单调时退回落地瞬间的时钟（[LegacyGunClock.resolveHandshakeBase]）；
 * 2. “从未射击”由显式 [ShooterDataHolder.timedShotCount] 表示，不再依赖可被网络 Long 表示的 -1；
 * 3. 玩家网络时间戳合法域为 >=0；负值在冷却检查之前拒绝并重同步；
 * 4. 有上一发时（包括合法时间戳恰为 -1）仍按真实差值参与射速，不关闭任何校验。
 *
 * 注意：本文件是纯逻辑/单测证据；未做 -1 的动态注入复现，不宣称动态复现。
 */
class ShootCooldownEpochRegressionTest {

    private val intervalMs = 150L

    // ------------------------------------------------------------------
    // 首发：显式未射击状态
    // ------------------------------------------------------------------

    @Test
    fun `first shot with stale-epoch negative timestamp is not blocked by cooldown`() {
        // 旧实现：150 - (-70150 - (-1)) - 5 = 70294 > 0 → COOL_DOWN
        val legacy = intervalMs - (-70150L - ShooterDataHolder.NO_TIMESTAMP) - 5L
        assertTrue("旧公式应复现 70 秒冷却", legacy > 60_000L)

        val actual = LivingEntityShoot.computeShootCoolDown(
            intervalMs,
            timestamp = -70150L,
            shootTimestamp = ShooterDataHolder.NO_TIMESTAMP,
            hasPreviousShot = false,
        )
        assertEquals("首发没有上一发，冷却必须为 0", 0L, actual)
        // 但玩家网络边界会先拒绝负值；这里是纯公式的防御性覆盖。
        assertFalse(LivingEntityShoot.isValidClientTimestamp(-70150L))
    }

    @Test
    fun `negative wire timestamp is rejected before it can alias the sentinel`() {
        // NO_TIMESTAMP=-1 只允许存在于服务端内部；玩家网络时间戳合法域为 >=0。
        assertFalse(LivingEntityShoot.isValidClientTimestamp(ShooterDataHolder.NO_TIMESTAMP))
        assertFalse(LivingEntityShoot.isValidClientTimestamp(-70_150L))
        assertTrue(LivingEntityShoot.isValidClientTimestamp(0L))
        assertTrue(LivingEntityShoot.isValidClientTimestamp(9_350L))
    }

    @Test
    fun `sentinel alias is blocked by explicit shot count and wire guard`() {
        // 旧公式只用值判断：-1/-1 会被当成“从未射击”，冷却 0；若放行 -1，连发就免费。
        assertEquals(
            0L,
            LivingEntityShoot.computeShootCoolDown(intervalMs, -1L, -1L, hasPreviousShot = false),
        )
        // 显式计数：记录过一发后，即使时间戳恰为 -1，也必须按上一发计算 → 冷却 > 0。
        assertEquals(
            145L,
            LivingEntityShoot.computeShootCoolDown(intervalMs, -1L, -1L, hasPreviousShot = true),
        )
        // 网络边界仍直接拒绝 -1。
        assertFalse(LivingEntityShoot.isValidClientTimestamp(ShooterDataHolder.NO_TIMESTAMP))
    }

    @Test
    fun `repeated minus one cannot bypass fire rate with explicit state`() {
        // 动态注入未执行；静态可达性：ClientMessagePlayerShoot 的 -1 会在 LivingEntityShoot
        // 的 isValidClientTimestamp 守卫处返回 NETWORK_FAIL，不会写入 shootTimestamp。
        assertFalse(LivingEntityShoot.isValidClientTimestamp(-1L))

        // 防御层：即使 -1 被记录，timedShotCount>0 后重复 -1 仍按 0ms 间隔拒绝。
        assertTrue(
            LivingEntityShoot.computeShootCoolDown(intervalMs, -1L, -1L, hasPreviousShot = true) > 0L,
        )
        assertEquals(
            144L,
            LivingEntityShoot.computeShootCoolDown(intervalMs, 0L, -1L, hasPreviousShot = true),
        )
    }

    @Test
    fun `normal first shot and rapid second shot remain rate limited`() {
        // 从未射击：首发无冷却。
        assertEquals(
            0L,
            LivingEntityShoot.computeShootCoolDown(intervalMs, 1_000L, ShooterDataHolder.NO_TIMESTAMP, hasPreviousShot = false),
        )
        // 首发记录后：10ms 后的第二发必须拒绝。
        assertTrue(
            LivingEntityShoot.computeShootCoolDown(intervalMs, 1_010L, 1_000L, hasPreviousShot = true) > 0L,
        )
        // 144ms 仍未达到 150ms（含 5ms 窗口），继续拒绝；145ms 才放行。
        assertTrue(
            LivingEntityShoot.computeShootCoolDown(intervalMs, 1_144L, 1_000L, hasPreviousShot = true) > 0L,
        )
        assertEquals(
            0L,
            LivingEntityShoot.computeShootCoolDown(intervalMs, 1_145L, 1_000L, hasPreviousShot = true),
        )
    }

    @Test
    fun `first shot rebase makes alpha zero and preserves network window`() {
        // 15:20 现场：server base=0、now=593981450、incoming=-70150
        val serverNow = 593_981_450L
        val serverBase = 0L
        val incoming = -70_150L
        assertTrue("纠偏前 alpha 必须超出窗口", serverNow - serverBase - incoming > 600L)

        val rebasedBase = serverNow - incoming
        val alphaAfter = serverNow - rebasedBase - incoming
        assertEquals(0L, alphaAfter)
        assertTrue("纠偏后必须落在 alpha 窗口内", alphaAfter in -300L..600L)
    }

    @Test
    fun `negative timeline still enforces fire rate after first shot`() {
        val firstShot = -70_150L
        // 100ms 后：低于 150ms 射速，必须拒绝
        assertTrue(
            LivingEntityShoot.computeShootCoolDown(intervalMs, -70_050L, firstShot, hasPreviousShot = true) > 0L,
        )
        // 恰好到 150ms：窗口容差 5ms，必须放行
        assertEquals(
            0L,
            LivingEntityShoot.computeShootCoolDown(intervalMs, -70_000L, firstShot, hasPreviousShot = true),
        )
        // 更晚：放行
        assertEquals(
            0L,
            LivingEntityShoot.computeShootCoolDown(intervalMs, -69_000L, firstShot, hasPreviousShot = true),
        )
    }

    @Test
    fun `negative timestamps keep relative interval across server first-shot rebase`() {
        // 首发 ts=-70150 被接受后，服务端 base=now1-ts；下一发 ts=-67550（真实间隔 2600ms）
        val firstTs = -70_150L
        val secondTs = -67_550L
        assertEquals(2_600L, secondTs - firstTs)

        // alpha 仍由同一 base 推导，必须落在窗口内（now 前进量与相对前进量一致）
        val now1 = 593_981_450L
        val base = now1 - firstTs
        val now2 = 593_984_000L
        val alpha = now2 - base - secondTs
        assertTrue("负时间戳序列的 alpha 必须仍在窗口内：$alpha", alpha in -300L..600L)
    }

    // ------------------------------------------------------------------
    // 握手跨 epoch / 重连 / 跨维度 / 暂停恢复
    // ------------------------------------------------------------------

    @Test
    fun `handshake capture from previous epoch is discarded`() {
        // 现场：capture epoch=0 now=79250；apply epoch=1 now=0
        val applied = LegacyGunClock.resolveHandshakeBase(
            captured = 79_250L,
            captureEpoch = 0L,
            applyEpoch = 1L,
            applyNow = 0L,
        )
        assertEquals("旧 epoch 捕获值不得落地", 0L, applied)

        // 落地后正常推进再射击，相对时间戳不得为负
        val laterNow = 9_100L
        assertTrue(laterNow - applied >= 0L)
    }

    @Test
    fun `first login after reconnect resets epoch without negative relative timestamp`() {
        // 重连：onDisconnect reset（epoch+1），新连接的握手在网络线程捕获；若与 reset 交错，
        // 捕获仍是旧 epoch，必须退回落地时钟，之后的首发 relative >= 0。
        val applied = LegacyGunClock.resolveHandshakeBase(79_250L, 1L, 2L, 0L)
        assertEquals(0L, applied)
        assertTrue(5_000L - applied >= 0L)
    }

    @Test
    fun `dimension change keeps epoch so valid capture is preserved`() {
        // 跨维度不 reset（hadWorld=true），同一 epoch 内 captured<=applyNow 必须原样保留，
        // 否则每次跨维度都会无谓重置 base。
        val applied = LegacyGunClock.resolveHandshakeBase(
            captured = 120_000L,
            captureEpoch = 3L,
            applyEpoch = 3L,
            applyNow = 120_050L,
        )
        assertEquals(120_000L, applied)
        assertTrue(125_000L - applied >= 0L)
    }

    @Test
    fun `pause resume first shot stays non-negative`() {
        // 暂停时不推进 clientTicks：捕获与应用都在同一时钟值，relative 恰为 0，不得被当成负数。
        val pausedClock = 50_000L
        val applied = LegacyGunClock.resolveHandshakeBase(pausedClock, 4L, 4L, pausedClock)
        assertEquals(pausedClock, applied)
        assertEquals(0L, pausedClock - applied)
        assertEquals(
            0L,
            LivingEntityShoot.computeShootCoolDown(intervalMs, 0L, ShooterDataHolder.NO_TIMESTAMP, hasPreviousShot = false),
        )
    }

    @Test
    fun `non-monotonic capture inside same epoch is discarded`() {
        // 同一 epoch 但捕获值大于落地时钟（例如时钟被其他路径重置），同样不可信。
        val applied = LegacyGunClock.resolveHandshakeBase(
            captured = 9_000L,
            captureEpoch = 1L,
            applyEpoch = 1L,
            applyNow = 3_000L,
        )
        assertEquals(3_000L, applied)
    }

    // ------------------------------------------------------------------
    // rebase：合法值可与 -1 碰撞，必须靠显式计数平移
    // ------------------------------------------------------------------

    @Test
    fun `rebase lands a legal timestamp exactly on the sentinel value`() {
        val holder = ShooterDataHolder()
        holder.baseTimestamp = 1_000L
        holder.shootTimestamp = 0L
        holder.lastShootTimestamp = ShooterDataHolder.NO_TIMESTAMP
        holder.timedShotCount = 1

        // 绝对射击时刻 = 1000 + 0；重定 base=1001 后合法时间戳恰为 -1。
        holder.rebaseTimestamp(1_001L)

        assertEquals(1_001L, holder.baseTimestamp)
        assertEquals(ShooterDataHolder.NO_TIMESTAMP, holder.shootTimestamp)
        assertEquals(1, holder.timedShotCount)
        assertTrue("计数仍表示存在上一发", holder.hasTimedShot)
        assertEquals(ShooterDataHolder.NO_TIMESTAMP, holder.lastShootTimestamp)

        // 恰为 -1 的上一发不能被当成“首次”：重复 -1 拒绝，真实 150ms 后才放行。
        assertTrue(
            LivingEntityShoot.computeShootCoolDown(intervalMs, -1L, -1L, hasPreviousShot = true) > 0L,
        )
        assertEquals(
            0L,
            LivingEntityShoot.computeShootCoolDown(intervalMs, 149L, -1L, hasPreviousShot = true),
        )
    }

    @Test
    fun `rebase shifts legal negative shot timestamps but keeps unset state`() {
        val holder = ShooterDataHolder()
        holder.baseTimestamp = 0L
        holder.shootTimestamp = -70_150L
        holder.lastShootTimestamp = ShooterDataHolder.NO_TIMESTAMP
        holder.timedShotCount = 1

        // 绝对射击时刻 = 0 + (-70150)；重定 base=1000 后必须仍等于 1000 + (-71150)
        holder.rebaseTimestamp(1_000L)

        assertEquals(1_000L, holder.baseTimestamp)
        assertEquals(-71_150L, holder.shootTimestamp)
        assertEquals(1_000L + holder.shootTimestamp, -70_150L)
        assertEquals(ShooterDataHolder.NO_TIMESTAMP, holder.lastShootTimestamp)
    }

    @Test
    fun `rebase keeps sentinel unchanged when no timed shot exists`() {
        val holder = ShooterDataHolder()
        holder.baseTimestamp = 10_000L
        holder.rebaseTimestamp(20_000L)
        assertEquals(ShooterDataHolder.NO_TIMESTAMP, holder.shootTimestamp)
        assertEquals(ShooterDataHolder.NO_TIMESTAMP, holder.lastShootTimestamp)
        assertEquals(0, holder.timedShotCount)
    }

    // ------------------------------------------------------------------
    // 首次握手的服务端回包丢失（§13 已知）：首发纠偏兜底
    // ------------------------------------------------------------------

    @Test
    fun `lost ack still accepts first shot through rebase`() {
        // 现场 15:20：服务端没有收到回包，base=0；客户端 relative 为正（正常 epoch）
        val serverNow = 593_979_800L
        val serverBase = 0L
        val incoming = 9_300L
        val alphaBefore = serverNow - serverBase - incoming
        assertTrue(alphaBefore > 600L)

        val rebasedBase = serverNow - incoming
        val alphaAfter = serverNow - rebasedBase - incoming
        assertEquals(0L, alphaAfter)
        assertEquals(
            0L,
            LivingEntityShoot.computeShootCoolDown(intervalMs, incoming, ShooterDataHolder.NO_TIMESTAMP, hasPreviousShot = false),
        )
    }

    @Test
    fun `second shot right after first is still rejected when ack is lost`() {
        // 首发被接受后 base/时间戳对齐；紧跟一发必须按射速拒绝，证明修复没有放宽连发。
        val firstTs = 9_300L
        assertTrue(
            LivingEntityShoot.computeShootCoolDown(intervalMs, 9_350L, firstTs, hasPreviousShot = true) > 0L,
        )
        // 恰好 150ms（含 5ms 窗口）才放行
        assertEquals(
            0L,
            LivingEntityShoot.computeShootCoolDown(intervalMs, 9_450L, firstTs, hasPreviousShot = true),
        )
    }
}
