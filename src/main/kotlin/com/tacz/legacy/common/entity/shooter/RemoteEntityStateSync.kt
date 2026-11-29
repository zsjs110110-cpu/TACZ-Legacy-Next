package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.common.network.TACZNetworkHandler
import com.tacz.legacy.common.network.message.event.ServerMessageUpdateEntityData
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.nbt.NBTTagCompound
import net.minecraftforge.event.entity.player.PlayerEvent
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.PlayerEvent as FmlPlayerEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import java.util.WeakHashMap

/**
 * 远端实体枪械表现状态同步主单（施工图 SUP-05/06 + EV-06）。
 *
 * 上游等价物：`entity.sync` 包（SyncedEntityData/DataHolder/DataEntry）与
 * `event/SyncedEntityDataEvent`（StartTracking 初态 / ServerTick END 脏广播 /
 * EntityJoinLevel 自初态 / Clone 持久化）。本侧不需要独立 synced 层：
 * LivingEntityMixin 已为每个实体注入 [ShooterDataHolder]，客户端远端实体 holder
 * 默认全零——缺的是"把这些值搬到远端客户端"。
 *
 * 与上游的等价关系与有意差异（详见回复文档 §32 / UPSTREAM-DIFF）：
 * - 变化检测：上游在 setValue 写点判 equals 标脏；本侧 holder 字段散写无漏斗，
 *   等价实现 = 每 tick 快照 diff（值变才发包，ServerTick END 统一发送，时序一致）。
 * - 初态时序：上游在 StartTracking 事件内即时发送（1.20 ServerEntity 保证 spawn 包
 *   先行）；1.12.2 无此保证 → 初态入队、ServerTick END 统一补发（天然晚于本 tick
 *   的 spawn 包），行为等价且规避时序风险。
 * - 追踪集合：上游 PacketDistributor.TRACKING_ENTITY；旧 `sendToTrackingEntity` =
 *   sendToAllAround(128) 半径近似（视距 >8 区块会漏）。本单用 StartTracking/
 *   StopTracking（与 vanilla 同源事件）维护真实追踪注册表。
 * - 字段集：上游 8 个 ALL key；本侧 5+1（AimProgress/IsAiming/IsBolting/SprintTime/
 *   ReloadType/IsCrawling）。shoot/melee/draw 冷却长整型不入集：值为服务端 tick
 *   epoch 计算量，远端 holder 无法复现，且当前客户端对远端实体无消费点。
 * - self 不回写：本地玩家客户端 holder 兼任预测状态（LegacyClientPlayerGunBridge），
 *   广播回写本地玩家会与预测打架（上游有独立 LocalPlayerDataHolder 预测层故无此冲突）；
 *   IsCrawling 维持既有"服务端权威纠正"契约（无逐 tick 预测冲突，见原实现注释）。
 * - join/重生/跨维度自初态：上游 EntityJoinLevelEvent 给本人发初态；本侧玩家实体
 *   重建（重登/重生/跨维度）时服务端 holder 同样是全新默认值（mixin `<init>`），
 *   无状态可恢复，故不设自初态路径，仅做清册防跨维度串线。
 */
public object RemoteEntityStateSync {

    private val logger = org.apache.logging.log4j.LogManager.getLogger("TACZLegacy.Sync")

    // ---------------------------------------------------------------------
    // 纯快照层（单测直接驱动，不依赖 MC world）
    // ---------------------------------------------------------------------

    /** 上游 DataHolder/DataEntry 的本地等价：纯值快照，逐字段 equals。 */
    public class StateSnapshot(
        @JvmField public val aimProgress: Float,
        @JvmField public val isAiming: Boolean,
        @JvmField public val isBolting: Boolean,
        @JvmField public val sprintTimeS: Float,
        @JvmField public val reloadType: Int,
        @JvmField public val isCrawling: Boolean,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is StateSnapshot) return false
            return aimProgress == other.aimProgress
                && isAiming == other.isAiming
                && isBolting == other.isBolting
                && sprintTimeS == other.sprintTimeS
                && reloadType == other.reloadType
                && isCrawling == other.isCrawling
        }

        override fun hashCode(): Int {
            var result = aimProgress.hashCode()
            result = 31 * result + isAiming.hashCode()
            result = 31 * result + isBolting.hashCode()
            result = 31 * result + sprintTimeS.hashCode()
            result = 31 * result + reloadType
            result = 31 * result + isCrawling.hashCode()
            return result
        }
    }

    /** 从 holder 捕获当前同步态。 */
    public fun capture(holder: ShooterDataHolder): StateSnapshot = StateSnapshot(
        aimProgress = holder.aimingProgress,
        isAiming = holder.isAiming,
        isBolting = holder.isBolting,
        sprintTimeS = holder.sprintTimeS,
        reloadType = holder.reloadStateType.ordinal,
        isCrawling = holder.isCrawling,
    )

    /**
     * 返回发生变化的键（上游 gatherDirty 等价）。
     * prev 为 null 视为全量变化（初态语义）。
     */
    public fun changedKeys(prev: StateSnapshot?, next: StateSnapshot): List<String> {
        if (prev == null) return ALL_KEYS.toList()
        val keys = ArrayList<String>(ALL_KEYS.size)
        if (prev.aimProgress != next.aimProgress) keys += ServerMessageUpdateEntityData.TAG_AIM_PROGRESS
        if (prev.isAiming != next.isAiming) keys += ServerMessageUpdateEntityData.TAG_IS_AIMING
        if (prev.isBolting != next.isBolting) keys += ServerMessageUpdateEntityData.TAG_IS_BOLTING
        if (prev.sprintTimeS != next.sprintTimeS) keys += ServerMessageUpdateEntityData.TAG_SPRINT_TIME
        if (prev.reloadType != next.reloadType) keys += ServerMessageUpdateEntityData.TAG_RELOAD_TYPE
        if (prev.isCrawling != next.isCrawling) keys += ServerMessageUpdateEntityData.TAG_CRAWLING
        return keys
    }

    /** 把指定键的快照值写入 NBT（发送端）。
     * 键集必须与 [ServerMessageUpdateEntityData] Handler 的读取端一致。 */
    public fun writeTag(tag: NBTTagCompound, snapshot: StateSnapshot, keys: Collection<String>) {
        if (ServerMessageUpdateEntityData.TAG_AIM_PROGRESS in keys) {
            tag.setFloat(ServerMessageUpdateEntityData.TAG_AIM_PROGRESS, snapshot.aimProgress)
        }
        if (ServerMessageUpdateEntityData.TAG_IS_AIMING in keys) {
            tag.setBoolean(ServerMessageUpdateEntityData.TAG_IS_AIMING, snapshot.isAiming)
        }
        if (ServerMessageUpdateEntityData.TAG_IS_BOLTING in keys) {
            tag.setBoolean(ServerMessageUpdateEntityData.TAG_IS_BOLTING, snapshot.isBolting)
        }
        if (ServerMessageUpdateEntityData.TAG_SPRINT_TIME in keys) {
            tag.setFloat(ServerMessageUpdateEntityData.TAG_SPRINT_TIME, snapshot.sprintTimeS)
        }
        if (ServerMessageUpdateEntityData.TAG_RELOAD_TYPE in keys) {
            tag.setInteger(ServerMessageUpdateEntityData.TAG_RELOAD_TYPE, snapshot.reloadType)
        }
        if (ServerMessageUpdateEntityData.TAG_CRAWLING in keys) {
            tag.setBoolean(ServerMessageUpdateEntityData.TAG_CRAWLING, snapshot.isCrawling)
        }
    }

    /** 全量键集（初态发送顺序）。 */
    public val ALL_KEYS: List<String> = listOf(
        ServerMessageUpdateEntityData.TAG_AIM_PROGRESS,
        ServerMessageUpdateEntityData.TAG_IS_AIMING,
        ServerMessageUpdateEntityData.TAG_IS_BOLTING,
        ServerMessageUpdateEntityData.TAG_SPRINT_TIME,
        ServerMessageUpdateEntityData.TAG_RELOAD_TYPE,
        ServerMessageUpdateEntityData.TAG_CRAWLING,
    )

    // ---------------------------------------------------------------------
    // 运行时状态（仅服务端主线程访问；事件全部来自 server 侧）
    // ---------------------------------------------------------------------

    /** 每实体上次已同步快照（弱键：实体回收后条目随之可清）。 */
    private val lastSynced = WeakHashMap<Entity, StateSnapshot>()

    /** 本 tick 有状态差异、待 tick END 广播的实体。 */
    private val dirtyEntities = HashSet<Entity>()

    /** StartTracking 产生的初态请求（同 tick 内 END 补发）。 */
    private val pendingInitial = HashMap<Entity, MutableSet<EntityPlayerMP>>()

    /** 真实追踪注册表（与 vanilla EntityTrackerEntry.trackingPlayers 同源事件维护）。 */
    private val trackingPlayers = WeakHashMap<Entity, MutableSet<EntityPlayerMP>>()

    /** 供 [TACZNetworkHandler.sendToTrackingEntity] 使用的真实追踪集合。
     * 发送前按维度过滤：注册表若残留跨维度玩家（StopTracking 时序不确定的防御），
     * 不得把 A 维度的实体状态包发到 B 维度——1.12 entity ID 跨维度复用，客户端会
     * 按当前世界 getEntityByID 解析到错误实体。 */
    public fun getTrackingPlayers(entity: Entity): Set<EntityPlayerMP> {
        val players = trackingPlayers[entity] ?: return emptySet()
        if (players.isEmpty()) return emptySet()
        val matched = players.filter { it.world === entity.world && it.dimension == entity.dimension }
        return if (matched.isEmpty()) emptySet() else LinkedHashSet(matched)
    }

    /** 服务端每 tick（LivingUpdateEvent）调用：快照 diff，值变才标脏。 */
    public fun onLivingUpdate(entity: EntityLivingBase, holder: ShooterDataHolder) {
        if (entity.world.isRemote) return
        val next = capture(holder)
        val prev = lastSynced[entity]
        if (prev != next) {
            dirtyEntities.add(entity)
        }
        // 不在此处落账 lastSynced：发送方（tick END）以实际发送的快照落账，
        // 同 tick 内 A→B→A 的抖动在 END 时 diff 为空，天然不发包。
    }

    /** ServerTickEvent.END：先补初态，再广播脏变化。 */
    public fun onServerTickEnd() {
        // 1) 初态：本 tick 世界阶段产生的 StartTracking。此时 spawn 包必然已入队
        //    （EntityTracker.tick 在世界 tick 内、ServerTick END 之前），客户端按包序
        //    先建实体、再应用初态。
        if (pendingInitial.isNotEmpty()) {
            for ((entity, players) in pendingInitial) {
                val living = entity as? EntityLivingBase ?: continue
                val snapshot = capture(IGunOperator.fromLivingEntity(living).getDataHolder())
                val tag = NBTTagCompound()
                writeTag(tag, snapshot, ALL_KEYS)
                val message = ServerMessageUpdateEntityData(entity.entityId, tag)
                var sent = 0
                for (player in players) {
                    if (player.world === entity.world && player.dimension == entity.dimension) {
                        TACZNetworkHandler.sendToPlayer(message, player)
                        sent++
                    }
                }
                if (sent > 0) {
                    if (entity is net.minecraft.entity.player.EntityPlayer) {
                        // 玩家初态是低频事件（仅多人新进入追踪范围），INFO 可作双客户端验收取证。
                        logger.info("RemoteStateSync initial state -> player {} ({} keys, {} trackers)", entity.name, ALL_KEYS.size, sent)
                    } else {
                        logger.debug("RemoteStateSync initial state -> entity {} ({} trackers)", entity.entityId, sent)
                    }
                }
                lastSynced[entity] = snapshot
            }
            pendingInitial.clear()
        }

        // 2) 变化广播：只发变化的键（上游 gatherDirty 语义）。
        if (dirtyEntities.isNotEmpty()) {
            for (entity in dirtyEntities) {
                val living = entity as? EntityLivingBase ?: continue
                val next = capture(IGunOperator.fromLivingEntity(living).getDataHolder())
                val keys = changedKeys(lastSynced[entity], next)
                if (keys.isEmpty()) continue
                val tag = NBTTagCompound()
                writeTag(tag, next, keys)
                val message = ServerMessageUpdateEntityData(entity.entityId, tag)
                val players = getTrackingPlayers(entity)
                for (player in players) {
                    TACZNetworkHandler.sendToPlayer(message, player)
                }
                lastSynced[entity] = next
            }
            dirtyEntities.clear()
        }
    }

    // ---------------------------------------------------------------------
    // 事件接线（CommonProxy 注册；1.12 两事件总线合一）
    // ---------------------------------------------------------------------

    @SubscribeEvent
    public fun onStartTracking(event: PlayerEvent.StartTracking) {
        val target = event.target as? EntityLivingBase ?: return
        val player = event.entityPlayer as? EntityPlayerMP ?: return
        if (target.world.isRemote) return
        trackingPlayers.getOrPut(target, ::LinkedHashSet).add(player)
        pendingInitial.getOrPut(target, ::LinkedHashSet).add(player)
    }

    @SubscribeEvent
    public fun onStopTracking(event: PlayerEvent.StopTracking) {
        val target = event.target ?: return
        val player = event.entityPlayer as? EntityPlayerMP ?: return
        trackingPlayers[target]?.remove(player)
        pendingInitial[target]?.remove(player)
    }

    /** 登出：从所有追踪集合与初态队列移除，防泄漏。 */
    @SubscribeEvent
    public fun onPlayerLoggedOut(event: FmlPlayerEvent.PlayerLoggedOutEvent) {
        val player = event.player as? EntityPlayerMP ?: return
        purgePlayer(player)
    }

    /** 跨维度：清册防御（旧维度实体的追踪关系已随换维失效）。 */
    @SubscribeEvent
    public fun onPlayerChangedDimension(event: FmlPlayerEvent.PlayerChangedDimensionEvent) {
        val player = event.player as? EntityPlayerMP ?: return
        purgePlayer(player)
    }

    private fun purgePlayer(player: EntityPlayerMP) {
        for (set in trackingPlayers.values) set.remove(player)
        for (set in pendingInitial.values) set.remove(player)
        pendingInitial.entries.removeAll { it.value.isEmpty() }
    }

    /** 测试与关服清理辅助：清空全部运行时状态。 */
    public fun clearForTest() {
        lastSynced.clear()
        dirtyEntities.clear()
        pendingInitial.clear()
        trackingPlayers.clear()
    }
}
