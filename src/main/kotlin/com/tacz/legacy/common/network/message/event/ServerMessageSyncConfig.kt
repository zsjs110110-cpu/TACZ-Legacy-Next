package com.tacz.legacy.common.network.message.event

import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.config.SyncedConfigHolder
import io.netty.buffer.ByteBuf
import net.minecraft.client.Minecraft
import net.minecraftforge.fml.common.network.ByteBufUtils
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext

/**
 * S2C: 服务端权威配置快照（施工图 S0.2，A 类平台适配：1.12 Forge 不自动同步 config）。
 *
 * 登录与 `/tacz reload` 时下发；客户端在主线程写入 [SyncedConfigHolder]。
 * 首字节是格式版本：读侧不匹配就丢弃并记日志（真正的协议版本协商在 S8 做）。
 * 字段顺序即协议，追加字段必须 bump [FORMAT_VERSION]。
 */
public class ServerMessageSyncConfig() : IMessage {
    internal var formatVersion: Int = FORMAT_VERSION
    internal var bools: BooleanArray = BooleanArray(6)
    internal var doubles: DoubleArray = DoubleArray(3)
    internal var ints: IntArray = IntArray(4)
    internal var lists: Array<List<String>> = Array(4) { emptyList() }

    override fun fromBytes(buf: ByteBuf) {
        formatVersion = buf.readByte().toInt()
        if (formatVersion != FORMAT_VERSION) {
            return
        }
        bools = BooleanArray(6) { buf.readBoolean() }
        doubles = DoubleArray(3) { buf.readDouble() }
        ints = IntArray(4) { buf.readInt() }
        lists = Array(4) {
            val size = buf.readInt().coerceIn(0, MAX_LIST_ENTRIES)
            List(size) { ByteBufUtils.readUTF8String(buf) }
        }
    }

    override fun toBytes(buf: ByteBuf) {
        buf.writeByte(FORMAT_VERSION)
        bools.forEach(buf::writeBoolean)
        doubles.forEach(buf::writeDouble)
        ints.forEach(buf::writeInt)
        lists.forEach { list ->
            buf.writeInt(list.size)
            list.forEach { ByteBufUtils.writeUTF8String(buf, it) }
        }
    }

    private fun applyToHolder() {
        val h = SyncedConfigHolder
        h.enableCrawl = bools[0]
        h.enableCrawlWithoutGun = bools[1]
        h.useHipFireInaccuracyWhileAirborne = bools[2]
        h.enableGunSoundAnger = bools[3]
        h.ignoreTeamFriendlyFire = bools[4]
        h.enableBulletDamageIgnoreList = bools[5]
        h.crawlMaxUpAngle = doubles[0]
        h.crawlMaxDownAngle = doubles[1]
        h.destroyBlockHardnessThreshold = doubles[2]
        h.gunSoundNeutralMobAngerDistance = ints[0]
        h.gunSoundHostileMobAngerDistance = ints[1]
        h.maxGunSoundMobAngerDistance = ints[2]
        h.bulletHitBlockEffectSendDistance = ints[3]
        h.destroyBlocks = lists[0]
        h.bulletDamageIgnoreList = lists[1]
        h.gunPegboardWhitelistItems = lists[2]
        h.gunPegboardBlacklistItems = lists[3]
        h.populated = true
    }

    public class Handler : IMessageHandler<ServerMessageSyncConfig, IMessage?> {
        override fun onMessage(message: ServerMessageSyncConfig, ctx: MessageContext): IMessage? {
            if (message.formatVersion != FORMAT_VERSION) {
                com.tacz.legacy.TACZLegacy.logger.warn(
                    "Ignored gun config sync with format version {} (expected {})",
                    message.formatVersion, FORMAT_VERSION,
                )
                return null
            }
            Minecraft.getMinecraft().addScheduledTask { message.applyToHolder() }
            return null
        }
    }

    public companion object {
        private const val FORMAT_VERSION: Int = 1
        private const val MAX_LIST_ENTRIES: Int = 4096

        @JvmStatic
        public fun fromCurrent(): ServerMessageSyncConfig {
            val s = LegacyConfigManager.server
            val msg = ServerMessageSyncConfig()
            msg.bools = booleanArrayOf(
                s.enableCrawl, s.enableCrawlWithoutGun, s.useHipFireInaccuracyWhileAirborne,
                s.enableGunSoundAnger, s.ignoreTeamFriendlyFire, s.enableBulletDamageIgnoreList,
            )
            msg.doubles = doubleArrayOf(s.crawlMaxUpAngle, s.crawlMaxDownAngle, s.destroyBlockHardnessThreshold)
            msg.ints = intArrayOf(
                s.gunSoundNeutralMobAngerDistance, s.gunSoundHostileMobAngerDistance,
                s.maxGunSoundMobAngerDistance, s.bulletHitBlockEffectSendDistance,
            )
            msg.lists = arrayOf(s.destroyBlocks, s.bulletDamageIgnoreList, s.gunPegboardWhitelistItems, s.gunPegboardBlacklistItems)
            return msg
        }
    }
}
