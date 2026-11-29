package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.api.entity.ReloadState
import com.tacz.legacy.common.network.message.event.ServerMessageUpdateEntityData
import io.netty.buffer.Unpooled
import net.minecraft.nbt.NBTTagCompound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SUP-05/06 远端状态同步主单：快照/diff 纯函数与消息 NBT 载体回归。
 * 发送端（RemoteEntityStateSync.writeTag）与读取端（ServerMessageUpdateEntityData.Handler）
 * 的键契约以本测试为护栏：任一侧改键名/类型必须同步改另一侧。
 */
class RemoteEntityStateSyncTest {

    private fun holder(
        aimProgress: Float = 0f,
        isAiming: Boolean = false,
        isBolting: Boolean = false,
        sprintTimeS: Float = 0f,
        reloadType: ReloadState.StateType = ReloadState.StateType.NOT_RELOADING,
        isCrawling: Boolean = false,
    ): ShooterDataHolder = ShooterDataHolder().apply {
        aimingProgress = aimProgress
        this.isAiming = isAiming
        this.isBolting = isBolting
        this.sprintTimeS = sprintTimeS
        this.reloadStateType = reloadType
        this.isCrawling = isCrawling
    }

    private fun keySet(keys: List<String>) = keys.toSet()

    // ---- 键契约护栏 ----

    @Test
    fun `ALL_KEYS matches the message tag constants exactly`() {
        val expected = setOf(
            ServerMessageUpdateEntityData.TAG_AIM_PROGRESS,
            ServerMessageUpdateEntityData.TAG_IS_AIMING,
            ServerMessageUpdateEntityData.TAG_IS_BOLTING,
            ServerMessageUpdateEntityData.TAG_SPRINT_TIME,
            ServerMessageUpdateEntityData.TAG_RELOAD_TYPE,
            ServerMessageUpdateEntityData.TAG_CRAWLING,
        )
        assertEquals(expected, keySet(RemoteEntityStateSync.ALL_KEYS))
        // 六个键名互不冲突（NBT 单值键，重名会互相覆盖）
        assertEquals(6, RemoteEntityStateSync.ALL_KEYS.size)
    }

    // ---- capture ----

    @Test
    fun `capture reads all six holder fields`() {
        val snapshot = RemoteEntityStateSync.capture(
            holder(
                aimProgress = 0.75f,
                isAiming = true,
                isBolting = true,
                sprintTimeS = 1.5f,
                reloadType = ReloadState.StateType.TACTICAL_RELOAD_FEEDING,
                isCrawling = true,
            )
        )
        assertEquals(0.75f, snapshot.aimProgress, 0f)
        assertTrue(snapshot.isAiming)
        assertTrue(snapshot.isBolting)
        assertEquals(1.5f, snapshot.sprintTimeS, 0f)
        assertEquals(ReloadState.StateType.TACTICAL_RELOAD_FEEDING.ordinal, snapshot.reloadType)
        assertTrue(snapshot.isCrawling)
    }

    // ---- changedKeys（上游 gatherDirty 等价） ----

    @Test
    fun `changedKeys from null returns full key set (initial state semantics)`() {
        val keys = RemoteEntityStateSync.changedKeys(null, RemoteEntityStateSync.capture(holder()))
        assertEquals(keySet(RemoteEntityStateSync.ALL_KEYS), keySet(keys))
    }

    @Test
    fun `changedKeys with identical snapshots is empty (no packet)`() {
        val prev = RemoteEntityStateSync.capture(holder(aimProgress = 0.5f, isAiming = true))
        val next = RemoteEntityStateSync.capture(holder(aimProgress = 0.5f, isAiming = true))
        assertTrue(RemoteEntityStateSync.changedKeys(prev, next).isEmpty())
    }

    @Test
    fun `changedKeys reports exactly the changed key per field`() {
        val base = RemoteEntityStateSync.capture(holder())
        mapOf(
            RemoteEntityStateSync.capture(holder(aimProgress = 0.4f)) to ServerMessageUpdateEntityData.TAG_AIM_PROGRESS,
            RemoteEntityStateSync.capture(holder(isAiming = true)) to ServerMessageUpdateEntityData.TAG_IS_AIMING,
            RemoteEntityStateSync.capture(holder(isBolting = true)) to ServerMessageUpdateEntityData.TAG_IS_BOLTING,
            RemoteEntityStateSync.capture(holder(sprintTimeS = 2f)) to ServerMessageUpdateEntityData.TAG_SPRINT_TIME,
            RemoteEntityStateSync.capture(holder(reloadType = ReloadState.StateType.EMPTY_RELOAD_FEEDING)) to ServerMessageUpdateEntityData.TAG_RELOAD_TYPE,
            RemoteEntityStateSync.capture(holder(isCrawling = true)) to ServerMessageUpdateEntityData.TAG_CRAWLING,
        ).forEach { (next, expectedKey) ->
            val keys = RemoteEntityStateSync.changedKeys(base, next)
            assertEquals("单字段变化应只报一个键", listOf(expectedKey), keys)
        }
    }

    @Test
    fun `changedKeys reports multiple keys when multiple fields change`() {
        val base = RemoteEntityStateSync.capture(holder())
        val next = RemoteEntityStateSync.capture(holder(isAiming = true, isBolting = true))
        val keys = keySet(RemoteEntityStateSync.changedKeys(base, next))
        assertEquals(
            setOf(ServerMessageUpdateEntityData.TAG_IS_AIMING, ServerMessageUpdateEntityData.TAG_IS_BOLTING),
            keys,
        )
    }

    // ---- writeTag ----

    @Test
    fun `writeTag writes all keys with correct values and types`() {
        val snapshot = RemoteEntityStateSync.capture(
            holder(
                aimProgress = 1f,
                isAiming = true,
                isBolting = false,
                sprintTimeS = 0.25f,
                reloadType = ReloadState.StateType.EMPTY_RELOAD_FINISHING,
                isCrawling = true,
            )
        )
        val tag = NBTTagCompound()
        RemoteEntityStateSync.writeTag(tag, snapshot, RemoteEntityStateSync.ALL_KEYS)
        assertEquals(1f, tag.getFloat(ServerMessageUpdateEntityData.TAG_AIM_PROGRESS), 0f)
        assertTrue(tag.getBoolean(ServerMessageUpdateEntityData.TAG_IS_AIMING))
        assertFalse(tag.getBoolean(ServerMessageUpdateEntityData.TAG_IS_BOLTING))
        assertEquals(0.25f, tag.getFloat(ServerMessageUpdateEntityData.TAG_SPRINT_TIME), 0f)
        assertEquals(ReloadState.StateType.EMPTY_RELOAD_FINISHING.ordinal, tag.getInteger(ServerMessageUpdateEntityData.TAG_RELOAD_TYPE))
        assertTrue(tag.getBoolean(ServerMessageUpdateEntityData.TAG_CRAWLING))
        // 全量 6 键都写入
        assertEquals(6, tag.keySet.size)
    }

    @Test
    fun `writeTag with partial keys only writes those keys (dirty broadcast)`() {
        val snapshot = RemoteEntityStateSync.capture(holder(aimProgress = 0.9f, isCrawling = true))
        val tag = NBTTagCompound()
        RemoteEntityStateSync.writeTag(tag, snapshot, listOf(ServerMessageUpdateEntityData.TAG_AIM_PROGRESS))
        assertTrue(tag.hasKey(ServerMessageUpdateEntityData.TAG_AIM_PROGRESS))
        // 未变化的键不出现（上游 gatherDirty 只发脏条目）
        assertFalse(tag.hasKey(ServerMessageUpdateEntityData.TAG_IS_AIMING))
        assertFalse(tag.hasKey(ServerMessageUpdateEntityData.TAG_CRAWLING))
    }

    // ---- 消息 NBT 载体往返（toBytes/fromBytes 兼容既有 IsCrawling-only 旧格式） ----

    @Test
    fun `message round-trips full state tag`() {
        val snapshot = RemoteEntityStateSync.capture(
            holder(
                aimProgress = 0.5f,
                isAiming = true,
                isBolting = true,
                sprintTimeS = 1f,
                reloadType = ReloadState.StateType.TACTICAL_RELOAD_FINISHING,
                isCrawling = true,
            )
        )
        val tag = NBTTagCompound()
        RemoteEntityStateSync.writeTag(tag, snapshot, RemoteEntityStateSync.ALL_KEYS)
        val message = ServerMessageUpdateEntityData(77, tag)
        val buf = Unpooled.buffer()
        message.toBytes(buf)
        val decoded = ServerMessageUpdateEntityData()
        decoded.fromBytes(buf)
        // entityId 与 data 为私有属性，反射校验（与既有 S2C 序列化测试同模式）
        val entityIdField = ServerMessageUpdateEntityData::class.java.getDeclaredField("entityId")
        entityIdField.isAccessible = true
        assertEquals(77, entityIdField.getInt(decoded))
        val dataField = ServerMessageUpdateEntityData::class.java.getDeclaredField("data")
        dataField.isAccessible = true
        val roundTripped = dataField.get(decoded) as NBTTagCompound
        assertEquals(0.5f, roundTripped.getFloat(ServerMessageUpdateEntityData.TAG_AIM_PROGRESS), 0f)
        assertTrue(roundTripped.getBoolean(ServerMessageUpdateEntityData.TAG_IS_AIMING))
        assertTrue(roundTripped.getBoolean(ServerMessageUpdateEntityData.TAG_IS_BOLTING))
        assertEquals(1f, roundTripped.getFloat(ServerMessageUpdateEntityData.TAG_SPRINT_TIME), 0f)
        assertEquals(ReloadState.StateType.TACTICAL_RELOAD_FINISHING.ordinal, roundTripped.getInteger(ServerMessageUpdateEntityData.TAG_RELOAD_TYPE))
        assertTrue(roundTripped.getBoolean(ServerMessageUpdateEntityData.TAG_CRAWLING))
    }

    @Test
    fun `message round-trips legacy crawling-only tag (old sender compat)`() {
        val tag = NBTTagCompound()
        tag.setBoolean(ServerMessageUpdateEntityData.TAG_CRAWLING, true)
        val message = ServerMessageUpdateEntityData(9, tag)
        val buf = Unpooled.buffer()
        message.toBytes(buf)
        val decoded = ServerMessageUpdateEntityData()
        decoded.fromBytes(buf)
        val dataField = ServerMessageUpdateEntityData::class.java.getDeclaredField("data")
        dataField.isAccessible = true
        val roundTripped = dataField.get(decoded) as NBTTagCompound
        assertTrue(roundTripped.getBoolean(ServerMessageUpdateEntityData.TAG_CRAWLING))
        assertFalse(roundTripped.hasKey(ServerMessageUpdateEntityData.TAG_AIM_PROGRESS))
    }
}
