package com.tacz.legacy.common.network

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.entity.shooter.RemoteEntityStateSync
import com.tacz.legacy.common.network.message.client.*
import com.tacz.legacy.common.network.message.event.*
import net.minecraft.entity.Entity
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraftforge.fml.common.network.NetworkRegistry
import net.minecraftforge.fml.common.network.simpleimpl.IMessage
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper
import net.minecraftforge.fml.relauncher.Side

/**
 * 基于 1.12.2 SimpleNetworkWrapper 的网络管理器。
 * 注册所有战斗/枪械相关的 C2S 和 S2C 消息。
 */
public object TACZNetworkHandler {

    /**
     * 网络协议版本（施工图 S8 / D-27，上游 VERSION="1.0.14" Forge SimpleChannel 内建版本协商先例）。
     *
     * **只在网络线格式或消息注册布局变化时 bump**，与 mod 版本号无关。两端不一致时在登录期
     * 双向校验断开（见 [ServerMessageProtocolVersion] / [ClientMessageProtocolVersion]；
     * 上游是 Forge 握手期拒绝，1.12 无内建机制，登录期等价属 A 类平台适配）。
     *
     * `-Dtacz.protocolVersionOverride=...` 系统属性仅供**测试模拟版本不匹配**使用，生产不设。
     */
    @JvmField
    public val PROTOCOL_VERSION: String =
        System.getProperty("tacz.protocolVersionOverride") ?: "1.1.4"

    @JvmField
    public val CHANNEL: SimpleNetworkWrapper = NetworkRegistry.INSTANCE.newSimpleChannel(TACZLegacy.MOD_ID)
    private var packetId: Int = 0

    /**
     * 注册顺序即协议 ID（SimpleNetworkWrapper 按 `registerMessage` 的调用顺序自增 discriminator，
     * **C2S/S2C 共用同一个计数器**），两端必须完全一致。S8 起有登录期版本协商
     * （[PROTOCOL_VERSION]），但注册布局不一致的混版本仍会在 FML 层以 unknown packet 直接踢开
     * （协商消息本身也读不出来），所以布局纪律不变。
     *
     * 因此新增消息时：
     * 1. 只能**追加**到对应分组的末尾（注意：往 C2S 末尾追加会把后续 S2C 的 ID 整体后移）；
     * 2. 禁止重排序、禁止删除已有注册（会让后面所有包的 ID 前移一位，混版本必炸）；
     * 3. 修改已有包的 `toBytes` 时，`fromBytes` 必须能读旧格式（参考 `ServerMessageRefreshRefitScreen`
     *    用 `readableBytes() >= 4` 兜住"旧版空包"）。
     */
    public fun init() {
        // Client -> Server
        registerC2S<ClientMessageGunSmithCraft>()
        registerC2S<ClientMessageRefitGun>()
        registerC2S<ClientMessageRefitGunCreative>()
        registerC2S<ClientMessageUnloadAttachment>()
        registerC2S<ClientMessageLaserColor>()
        registerC2S<ClientMessagePlayerShoot>()
        registerC2S<ClientMessagePlayerReload>()
        registerC2S<ClientMessagePlayerCancelReload>()
        registerC2S<ClientMessagePlayerAim>()
        registerC2S<ClientMessagePlayerBolt>()
        registerC2S<ClientMessagePlayerDraw>()
        registerC2S<ClientMessagePlayerMelee>()
        registerC2S<ClientMessagePlayerFireSelect>()
        registerC2S<ClientMessageSyncBaseTimestamp>()

        // 注意：注册顺序即 packetId，新增 C2S 包只能追加在本块末尾，禁止插队/重排/删除，
        // 否则后续所有包 ID 会整体偏移，两端协议不一致时会出现 "unknown packet"。
        // 当前按顺序分配：ClientMessagePlayerCrawl = 14，ClientMessagePlayerZoom = 15。
        registerC2S<ClientMessagePlayerCrawl>()
        registerC2S<ClientMessagePlayerZoom>()
        // 施工图 S2.2：主动卸弹（ALT+R）。注册顺序即 packetId，只能追加。
        registerC2S<ClientMessagePlayerUnloadGun>()
        // 施工图 S8（D-27）：网络协议版本协商的客户端回执。注册顺序即 packetId，只能追加（当前 = 17）。
        registerC2S<ClientMessageProtocolVersion>()
        // 施工图 S5.3：弹药库虚拟条目点击（容器内交互上行）。只能追加（当前 = 18）。
        registerC2S<ClientMessageAmmoStorageClick>()
        // RES-03/G10：设置/清除附件变体（variant 全链）。只能追加（当前 = 19）。
        registerC2S<ClientMessageSetAttachmentVariant>()
        // RES-04/G10：设置/清除槽位适配器。只能追加（当前 = 20）。
        registerC2S<ClientMessageSetSlotAdapter>()

        // Server -> Client (events)
        registerS2C(ServerMessageGunShoot.Handler::class.java, ServerMessageGunShoot::class.java)
        registerS2C(ServerMessageReload.Handler::class.java, ServerMessageReload::class.java)
        registerS2C(ServerMessageMelee.Handler::class.java, ServerMessageMelee::class.java)
        registerS2C(ServerMessageSound.Handler::class.java, ServerMessageSound::class.java)
        registerS2C(ServerMessageGunFire.Handler::class.java, ServerMessageGunFire::class.java)
        registerS2C(ServerMessageGunDraw.Handler::class.java, ServerMessageGunDraw::class.java)
        registerS2C(ServerMessageGunFireSelect.Handler::class.java, ServerMessageGunFireSelect::class.java)
        registerS2C(ServerMessageGunHurt.Handler::class.java, ServerMessageGunHurt::class.java)
        registerS2C(ServerMessageGunKill.Handler::class.java, ServerMessageGunKill::class.java)
        registerS2C(ServerMessageRefreshRefitScreen.Handler::class.java, ServerMessageRefreshRefitScreen::class.java)
        registerS2C(ServerMessageSyncBaseTimestamp.Handler::class.java, ServerMessageSyncBaseTimestamp::class.java)
        registerS2C(ServerMessageBulletHitBlock.Handler::class.java, ServerMessageBulletHitBlock::class.java)
        // 兼容层 ③ C2：枪包数据同步（分片）
        registerS2C(ServerMessageSyncGunPack.Handler::class.java, ServerMessageSyncGunPack::class.java)

        // 注意：注册顺序即 packetId（C2S/S2C 共用同一个自增计数），新增 S2C 包只能追加在本块末尾，
        // 禁止插队/重排/删除，否则后续所有包 ID 会整体偏移，两端协议不一致时会出现 "unknown packet"。
        // 当前分片/状态/配置包 ID（S5 追加 C2S 弹药库点击后整体再 +1，审计 §22 逐注册核对）：
        // SyncGunPack = 31，SwapItem = 32，LevelUp = 33，UpdateEntityData = 34，SyncConfig = 35，
        // GunUnload = 36，GunFirePost = 37，GunFinishReload = 38。
        registerS2C(ServerMessageSwapItem.Handler::class.java, ServerMessageSwapItem::class.java)
        registerS2C(ServerMessageLevelUp.Handler::class.java, ServerMessageLevelUp::class.java)
        registerS2C(ServerMessageUpdateEntityData.Handler::class.java, ServerMessageUpdateEntityData::class.java)
        registerS2C(ServerMessageSyncConfig.Handler::class.java, ServerMessageSyncConfig::class.java)
        // 施工图 S2.2/S2.5：卸弹成功音效、开火后置事件、换弹结束事件。只能追加。
        registerS2C(ServerMessageGunUnload.Handler::class.java, ServerMessageGunUnload::class.java)
        registerS2C(ServerMessageGunFirePost.Handler::class.java, ServerMessageGunFirePost::class.java)
        registerS2C(ServerMessageGunFinishReload.Handler::class.java, ServerMessageGunFinishReload::class.java)
        // 施工图 S8（D-27）：网络协议版本协商（服务端登录时下发）。只能追加（当前 = 39）。
        registerS2C(ServerMessageProtocolVersion.Handler::class.java, ServerMessageProtocolVersion::class.java)
        // 施工图 S5.3：弹药库内容下发（容器打开/变化时推送）。只能追加（当前 = 40）。
        registerS2C(ServerMessageAmmoStorageContents.Handler::class.java, ServerMessageAmmoStorageContents::class.java)
        // 追加在整张表之后，保持所有已有 discriminator 不变。
        registerC2S<ClientMessageInstallVirtualAttachment>()
    }

    /**
     * 发送消息到指定玩家。
     */
    @JvmStatic
    public fun sendToPlayer(msg: IMessage, player: EntityPlayerMP) {
        CHANNEL.sendTo(msg, player)
    }

    /**
     * 发送消息到追踪指定实体的所有玩家（不含实体自身如果是玩家）。
     *
     * SUP-06（2026-11-14）：改为真实追踪集合（RemoteEntityStateSync 注册表，
     * StartTracking/StopTracking 事件维护，与 vanilla EntityTrackerEntry 同源）。
     * 旧实现 sendToAllAround(128) 是半径近似：视距 >8 区块时范围外的追踪者漏收。
     * 注册表未覆盖（极早期/实体刚生成、tracker 尚未更新）时退回半径 128 近似，
     * 保持既有投递语义不回归。调用方如需实体自身也收到（crawl 纠正语义），
     * 仍需按既有模式显式补发 sendToPlayer。
     */
    @JvmStatic
    public fun sendToTrackingEntity(msg: IMessage, entity: Entity) {
        val players = RemoteEntityStateSync.getTrackingPlayers(entity)
        if (players.isNotEmpty()) {
            for (player in players) {
                CHANNEL.sendTo(msg, player)
            }
            return
        }
        val point = NetworkRegistry.TargetPoint(
            entity.world.provider.dimension,
            entity.posX,
            entity.posY,
            entity.posZ,
            128.0,
        )
        CHANNEL.sendToAllAround(msg, point)
    }

    /** Use exact tracking recipients and send one copy to the player owning the action. */
    internal fun sendToTrackingEntityAndSelf(msg: IMessage, entity: Entity) {
        for (player in RemoteEntityStateSync.getTrackingPlayers(entity)) {
            if (player !== entity) sendToPlayer(msg, player)
        }
        if (entity is EntityPlayerMP) sendToPlayer(msg, entity)
    }

    /**
     * 发送消息到指定位置附近的所有客户端。
     */
    @JvmStatic
    public fun sendToAllAround(msg: IMessage, dimension: Int, x: Double, y: Double, z: Double, range: Double) {
        CHANNEL.sendToAllAround(msg, NetworkRegistry.TargetPoint(dimension, x, y, z, range))
    }

    /**
     * 发送消息到指定维度内的所有客户端。
     */
    @JvmStatic
    public fun sendToDimension(msg: IMessage, dimension: Int) {
        CHANNEL.sendToDimension(msg, dimension)
    }

    /**
     * 发送消息到服务端。
     */
    @JvmStatic
    public fun sendToServer(msg: IMessage) {
        CHANNEL.sendToServer(msg)
    }

    private inline fun <reified T> registerC2S() where T : IMessage, T : IMessageHandler<T, IMessage?> {
        CHANNEL.registerMessage(T::class.java, T::class.java, packetId++, Side.SERVER)
    }

    private fun <REQ : IMessage> registerS2C(
        handlerClass: Class<out IMessageHandler<REQ, IMessage?>>,
        messageClass: Class<REQ>,
    ) {
        CHANNEL.registerMessage(handlerClass, messageClass, packetId++, Side.CLIENT)
    }
}
