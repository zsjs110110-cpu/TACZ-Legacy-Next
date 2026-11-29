package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.entity.ReloadState
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import net.minecraft.entity.EntityLivingBase
import net.minecraft.nbt.NBTTagCompound
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * S2C: 同步某个实体的通用附加数据（NBT）。
 *
 * 上游用该包同步实体的瞄准/趴下/换弹等表现状态。线格式用 NBT 作载体，
 * 避免以后每加一种状态就再改一次协议（注册顺序即 packetId，本包 = 31，只能追加不可插队）。
 *
 * 审计 B6-1：当前承载 `isCrawling`。趴下状态的三个消费点里，镜头后座
 * （`TACZCameraRecoilHandler`）与动画状态机（`GunAnimationStateContext`）读的是**客户端**
 * 实体 holder，而状态只在服务端翻转，因此必须由本包回传，否则那两处恒为 false。
 *
 * SUP-05/06（2026-11-14）：扩展承载远端表现状态 AimProgress/IsAiming/IsBolting/
 * SprintTime/ReloadType（发送端 = `RemoteEntityStateSync`，StartTracking 初态 + 每 tick
 * 快照 diff 广播）。本地玩家只接收趴下纠正和标注了当前快捷栏槽位的权威换弹状态。
 */
public class ServerMessageUpdateEntityData() : IMessage {
    private var entityId: Int = 0
    private var data: NBTTagCompound = NBTTagCompound()

    public constructor(entityId: Int, data: NBTTagCompound) : this() {
        this.entityId = entityId
        this.data = data
    }

    override fun fromBytes(buf: ByteBuf) {
        entityId = buf.readInt()
        data = ByteBufUtils.readTag(buf) ?: NBTTagCompound()
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeInt(entityId)
        ByteBufUtils.writeTag(buf, data)
    }

    public class Handler : IMessageHandler<ServerMessageUpdateEntityData, IMessage?> {
        override fun onMessage(message: ServerMessageUpdateEntityData, ctx: MessageContext): IMessage? {
            val mc = Minecraft.getMinecraft()
            mc.addScheduledTask {
                // 实体状态只能在客户端主线程读写；实体不存在或已换成非生物都安全返回。
                val world = mc.world ?: return@addScheduledTask
                val entity = world.getEntityByID(message.entityId) as? EntityLivingBase ?: return@addScheduledTask
                val data = message.data
                if (data.hasKey(TAG_CRAWLING, NBT_TYPE_BYTE)) {
                    // 服务端是权威值：本地预测可以先置位，收到本包后以服务端状态纠正
                    // （例如 can_crawl=false 的枪，服务端会强制站起并把 false 回传）。
                    IGunOperator.fromLivingEntity(entity).getDataHolder().isCrawling = data.getBoolean(TAG_CRAWLING)
                }
                // 表现状态（SUP-05/06）：远端实体的瞄准/拉栓/冲刺/换弹态。
                // 换弹由服务端推进，其余表现键只同步观察者。
                val reloadMatchesSlot = entity !== mc.player ||
                    (data.hasKey(TAG_RELOAD_SLOT, NBT_TYPE_INT) && data.getInteger(TAG_RELOAD_SLOT) == mc.player.inventory.currentItem)
                if (reloadMatchesSlot && data.hasKey(TAG_RELOAD_TYPE, NBT_TYPE_INT)) {
                    val holder = IGunOperator.fromLivingEntity(entity).getDataHolder()
                    val state = ReloadState.StateType.values().getOrNull(data.getInteger(TAG_RELOAD_TYPE))
                    if (state != null) {
                        holder.reloadStateType = state
                        // The server advances this state; a local script must never consume ammunition for it.
                        holder.reloadTimestamp = -1L
                        holder.serverReloadRemaining = if (data.hasKey(TAG_RELOAD_REMAINING, NBT_TYPE_LONG)) {
                            data.getLong(TAG_RELOAD_REMAINING)
                        } else ReloadState.NOT_RELOADING_COUNTDOWN
                    }
                }
                if (entity !== mc.player) {
                    val holder = IGunOperator.fromLivingEntity(entity).getDataHolder()
                    if (data.hasKey(TAG_AIM_PROGRESS, NBT_TYPE_FLOAT)) {
                        holder.aimingProgress = data.getFloat(TAG_AIM_PROGRESS)
                    }
                    if (data.hasKey(TAG_IS_AIMING, NBT_TYPE_BYTE)) {
                        holder.isAiming = data.getBoolean(TAG_IS_AIMING)
                    }
                    if (data.hasKey(TAG_IS_BOLTING, NBT_TYPE_BYTE)) {
                        holder.isBolting = data.getBoolean(TAG_IS_BOLTING)
                    }
                    if (data.hasKey(TAG_SPRINT_TIME, NBT_TYPE_FLOAT)) {
                        holder.sprintTimeS = data.getFloat(TAG_SPRINT_TIME)
                    }

                }
            }
            return null
        }
    }

    public companion object {
        internal const val TAG_RELOAD_SLOT = "ReloadSlot"
        internal const val TAG_RELOAD_REMAINING = "ReloadRemaining"
        /** NBT 键：趴下状态 */
        public const val TAG_CRAWLING: String = "IsCrawling"
        /** NBT 键：瞄准进度（0..1，SUP-05） */
        public const val TAG_AIM_PROGRESS: String = "AimProgress"
        /** NBT 键：是否瞄准中（SUP-05） */
        public const val TAG_IS_AIMING: String = "IsAiming"
        /** NBT 键：是否拉栓中（SUP-05） */
        public const val TAG_IS_BOLTING: String = "IsBolting"
        /** NBT 键：持枪冲刺时长（SUP-05） */
        public const val TAG_SPRINT_TIME: String = "SprintTime"
        /** NBT 键：换弹状态 ordinal（ReloadState.StateType，SUP-05） */
        public const val TAG_RELOAD_TYPE: String = "ReloadType"
        private const val NBT_TYPE_BYTE: Int = 1
        private const val NBT_TYPE_INT: Int = 3
        private const val NBT_TYPE_LONG: Int = 4
        private const val NBT_TYPE_FLOAT: Int = 5
    }
}
