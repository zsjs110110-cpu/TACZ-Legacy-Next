package com.tacz.legacy.common.config

/**
 * 服务端权威配置在客户端的快照（施工图 S0.2）。
 *
 * 1.20 上游靠 ForgeConfigSpec 登录自动同步；1.12 Forge 没有该机制（A 类平台适配），
 * 由 [com.tacz.legacy.common.network.message.event.ServerMessageSyncConfig] 在登录与
 * `/tacz reload` 时下发。单人游戏客户端与服务端同 JVM，直接在客户端世界加载时
 * [copyFromLocalServer] 填本地值，不等网络包。
 *
 * 客户端行为一律读本 holder；服务端读 [LegacyConfigManager.server]。
 * 默认值与上游 1.2.0 逐位一致（SyncConfig/GunConfig/AmmoConfig）。
 */
public object SyncedConfigHolder {
    @JvmField public var enableCrawl: Boolean = true
    @JvmField public var enableCrawlWithoutGun: Boolean = true
    @JvmField public var crawlMaxUpAngle: Double = 45.0
    @JvmField public var crawlMaxDownAngle: Double = 30.0
    @JvmField public var useHipFireInaccuracyWhileAirborne: Boolean = false
    @JvmField public var enableGunSoundAnger: Boolean = true
    @JvmField public var gunSoundNeutralMobAngerDistance: Int = 24
    @JvmField public var gunSoundHostileMobAngerDistance: Int = 32
    @JvmField public var maxGunSoundMobAngerDistance: Int = 64
    @JvmField public var ignoreTeamFriendlyFire: Boolean = false
    @JvmField public var destroyBlocks: List<String> = listOf("#forge:glass", "#forge:glass_panes")
    @JvmField public var destroyBlockHardnessThreshold: Double = 1.0
    @JvmField public var enableBulletDamageIgnoreList: Boolean = false
    @JvmField public var bulletDamageIgnoreList: List<String> =
        listOf("minecraft:painting", "minecraft:item_frame", "minecraft:glow_item_frame")
    @JvmField public var bulletHitBlockEffectSendDistance: Int = 128
    @JvmField public var gunPegboardWhitelistItems: List<String> = emptyList()
    @JvmField public var gunPegboardBlacklistItems: List<String> = emptyList()

    /** 是否已拿到权威值（单人本地拷贝或专用服同步包）。未拿到前消费方应按默认值行为。 */
    @JvmField public var populated: Boolean = false

    @JvmStatic
    public fun copyFromLocalServer() {
        val s = LegacyConfigManager.server
        enableCrawl = s.enableCrawl
        enableCrawlWithoutGun = s.enableCrawlWithoutGun
        crawlMaxUpAngle = s.crawlMaxUpAngle
        crawlMaxDownAngle = s.crawlMaxDownAngle
        useHipFireInaccuracyWhileAirborne = s.useHipFireInaccuracyWhileAirborne
        enableGunSoundAnger = s.enableGunSoundAnger
        gunSoundNeutralMobAngerDistance = s.gunSoundNeutralMobAngerDistance
        gunSoundHostileMobAngerDistance = s.gunSoundHostileMobAngerDistance
        maxGunSoundMobAngerDistance = s.maxGunSoundMobAngerDistance
        ignoreTeamFriendlyFire = s.ignoreTeamFriendlyFire
        destroyBlocks = s.destroyBlocks
        destroyBlockHardnessThreshold = s.destroyBlockHardnessThreshold
        enableBulletDamageIgnoreList = s.enableBulletDamageIgnoreList
        bulletDamageIgnoreList = s.bulletDamageIgnoreList
        bulletHitBlockEffectSendDistance = s.bulletHitBlockEffectSendDistance
        gunPegboardWhitelistItems = s.gunPegboardWhitelistItems
        gunPegboardBlacklistItems = s.gunPegboardBlacklistItems
        populated = true
    }
}
