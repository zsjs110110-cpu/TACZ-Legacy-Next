package com.tacz.legacy.common.config

import com.tacz.legacy.TACZLegacy
import net.minecraftforge.common.config.Configuration
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent
import net.minecraftforge.fml.relauncher.Side
import java.io.File

internal data class PreloadConfigValues(
    var defaultPackDebug: Boolean = false,
)

/**
 * GUI07：上游 data tag `tacz:interact_key/whitelist` 的 tacz 条目内建默认集。
 *
 * 1.12 没有 block tag 引用语法，vanilla 条目（按钮/门/箱子等）保守不镜像；服务端可用
 * `tacz-server.cfg` 的 InteractKeyWhitelistBlocks 覆盖，或用黑名单关闭个别方块。
 */
internal val DEFAULT_INTERACT_KEY_WHITELIST_BLOCKS: List<String> = listOf(
    "tacz:gun_smith_table",
    "tacz:workbench_a",
    "tacz:workbench_b",
    "tacz:workbench_c",
    "tacz:statue",
    "tacz:gun_pegboard",
    "tacz:glow_gun_pegboard",
    "tacz:gun_display_case",
    "tacz:ammo_storage",
    "tacz:ammo_storage_gold",
    "tacz:ammo_storage_diamond",
)

/** 出厂/空配置回退到内建默认集（老版本配置文件里是空列表，也一并升级）。 */
internal fun resolveInteractKeyWhitelistBlocks(configured: List<String>): List<String> =
    configured.ifEmpty { DEFAULT_INTERACT_KEY_WHITELIST_BLOCKS }

internal data class CommonConfigValues(
    var defaultGunFireSoundDistance: Int = 64,
    var defaultGunSilenceSoundDistance: Int = 16,
    var defaultGunOtherSoundDistance: Int = 16,
    var creativePlayerConsumeAmmo: Boolean = true,
    var autoReloadWhenRespawn: Boolean = false,
    var explosiveAmmoDestroysBlock: Boolean = true,
    var explosiveAmmoFire: Boolean = false,
    var explosiveAmmoKnockBack: Boolean = true,
    var explosiveAmmoVisibleDistance: Int = 192,
    var passThroughBlocks: List<String> = emptyList(),
    var destroyGlass: Boolean = true,
    var teleportDodgeEntityIds: List<String> = listOf(
        "minecraft:enderman",
        "srparasites:sim_enderman",
        "srparasites:sim_endermanhead",
        "srparasites:mar_enderman",
        "srparasites:fer_enderman",
        "mekanism:babyenderman"
    ),
    var igniteBlock: Boolean = true,
    var igniteEntity: Boolean = true,
    var globalBulletSpeedModifier: Double = 2.0,
    var legacyDefaultPackDebug: Boolean = false,
    var targetSoundDistance: Int = 128,
    var serverHitboxOffset: Double = 3.0,
    var serverHitboxLatencyFix: Boolean = true,
    var serverHitboxLatencyMaxSaveMs: Double = 1000.0,
)

internal data class ClientConfigValues(
    var holdToAim: Boolean = true,
    var holdToCrawl: Boolean = true,
    var autoReload: Boolean = false,
    var enableLaserFadeOut: Boolean = true,
    var gunLodRenderDistance: Int = 0,
    var renderMuzzleSmoke: Boolean = true,
    var staticItemGunVbo: Boolean = true,
    var renderCreativePackSidebar: Boolean = true,
    var hitParticleEnable: Boolean = true,
    var experimentalScopeLens: Boolean = true,
    var scopeThermalEnable: Boolean = true,
    var hitExtraParticleEnable: Boolean = true,
    var hitParticleMaxDistance: Int = 64,
    var bulletHoleParticleLife: Int = 400,
    var bulletHoleParticleFadeThreshold: Double = 0.98,
    var crosshairType: String = "DOT_1",
    var hitMarkerStartPosition: Double = 4.0,
    var headShotDebugHitbox: Boolean = false,
    var gunHudEnable: Boolean = true,
    var killAmountEnable: Boolean = true,
    var killAmountDurationSecond: Double = 3.0,
    var targetRenderDistance: Int = 128,
    var firstPersonBulletTracerEnable: Boolean = true,
    var disableInteractHudText: Boolean = false,
    var damageCounterResetTime: Int = 2000,
    var disableMovementAttributeFov: Boolean = true,
    /** DATA-16：持枪第一人称原版受伤倾斜倍率（上游 GunHurtBobMultiplier，0 禁用、1 原版）。 */
    var gunHurtBobMultiplier: Float = 0.1f,
    var enableTaczIdInTooltip: Boolean = true,
    // 兼容层 ③：审查/回归用的回滚开关（默认全开，行为与之前一致）
    var enableCameraRecoil: Boolean = true,
    var enableIronZoomFovFallback: Boolean = true,
    var blockEntityTranslucent: Boolean = false,
    var screenDistanceCoefficient: Double = 1.33,
    var zoomSensitivityBaseMultiplier: Double = 1.0,
    // S7 基线补齐（上游 1.2.0 配置键，默认值抄上游）：
    var autoSelectGunSmithTableFilter: Boolean = true,
    var enableLazyClientAssetLoad: Boolean = true,
    var firstPersonAnimationSoundTracking: Boolean = false,
    /** CL17：第三人称副手/快捷栏挂身枪渲染（上游 DISABLE_THIRD_PERSON_OFFHAND_AND_HOTBAR_GUN_RENDER 的取反）。 */
    var renderThirdPersonOffhandAndHotbarGun: Boolean = true,
)

internal data class ServerConfigValues(
    var interactKeyWhitelistBlocks: List<String> = DEFAULT_INTERACT_KEY_WHITELIST_BLOCKS,
    var interactKeyWhitelistEntities: List<String> = emptyList(),
    var interactKeyBlacklistBlocks: List<String> = emptyList(),
    var interactKeyBlacklistEntities: List<String> = emptyList(),
    var enableTableFilter: Boolean = true,
    var serverShootNetworkCheck: Boolean = true,
    var serverShootCooldownCheck: Boolean = true,
    var damageBaseMultiplier: Double = 1.0,
    var armorIgnoreBaseMultiplier: Double = 1.0,
    var headShotBaseMultiplier: Double = 1.0,
    var weightSpeedMultiplier: Double = 0.015,
    var headShotAabb: List<String> = emptyList(),
    var ammoBoxStackSize: Int = 3,
    var enableCrawl: Boolean = true,
    // 施工图 S0.2：上游 1.2.0 SyncConfig/GunConfig/AmmoConfig 新增键，默认值抄上游。
    // 这些是服务端权威键，经 ServerMessageSyncConfig 下发（1.12 Forge 不自动同步 config）。
    var enableCrawlWithoutGun: Boolean = true,
    var crawlMaxUpAngle: Double = 45.0,
    var crawlMaxDownAngle: Double = 30.0,
    var useHipFireInaccuracyWhileAirborne: Boolean = false,
    var enableGunSoundAnger: Boolean = true,
    var gunSoundNeutralMobAngerDistance: Int = 24,
    var gunSoundHostileMobAngerDistance: Int = 32,
    var maxGunSoundMobAngerDistance: Int = 64,
    var ignoreTeamFriendlyFire: Boolean = false,
    var destroyBlocks: List<String> = listOf("#forge:glass", "#forge:glass_panes"),
    var destroyBlockHardnessThreshold: Double = 1.0,
    var enableBulletDamageIgnoreList: Boolean = false,
    var bulletDamageIgnoreList: List<String> = listOf("minecraft:painting", "minecraft:item_frame", "minecraft:glow_item_frame"),
    var bulletHitBlockEffectSendDistance: Int = 128,
    var gunPegboardWhitelistItems: List<String> = emptyList(),
    var clientGunPackDownloadUrls: List<String> = emptyList(),
    var gunPegboardBlacklistItems: List<String> = emptyList(),
)

internal enum class ServerToggleKey(
    internal val translationKey: String,
) {
    DEFAULT_TABLE_LIMIT("commands.tacz.config.default_table_limit"),
    SERVER_SHOOT_NETWORK_CHECK("commands.tacz.config.server_shoot_network_check"),
    SERVER_SHOOT_COOLDOWN_CHECK("commands.tacz.config.server_shoot_cooldown_check"),
}

internal object LegacyConfigManager {
    internal const val CONFIG_SUBDIR: String = "tacz"
    internal const val PRELOAD_FILE_NAME: String = "tacz-pre.cfg"
    internal const val COMMON_FILE_NAME: String = "tacz-common.cfg"
    internal const val CLIENT_FILE_NAME: String = "tacz-client.cfg"
    internal const val SERVER_FILE_NAME: String = "tacz-server.cfg"

    internal val preload: PreloadConfigValues = PreloadConfigValues()
    internal val common: CommonConfigValues = CommonConfigValues()
    internal val client: ClientConfigValues = ClientConfigValues()
    internal val server: ServerConfigValues = ServerConfigValues()

    private var baseConfigDirectory: File? = null
    private var modConfigDirectory: File? = null
    private var gameDirectory: File? = null
    private var lastLoadedSide: Side = Side.SERVER

    private var preloadConfig: Configuration? = null
    private var commonConfig: Configuration? = null
    private var clientConfig: Configuration? = null
    private var serverConfig: Configuration? = null

    internal fun loadPreloadConfig(configDirectory: File): Unit {
        baseConfigDirectory = configDirectory
        modConfigDirectory = File(configDirectory, CONFIG_SUBDIR).apply { mkdirs() }
        val cfg = Configuration(File(modConfigDirectory, PRELOAD_FILE_NAME))
        preloadConfig = cfg
        try {
            cfg.load()
            cfg.addCustomCategoryComment(
                "gunpack",
                "When enabled, the mod will not try to overwrite the default pack under .minecraft/tacz.\n" +
                    "Since 1.0.4, the overwriting only runs when the client or dedicated server starts."
            )
            preload.defaultPackDebug = cfg.getBoolean(
                "DefaultPackDebug",
                "gunpack",
                false,
                "When enabled, the default exported gun pack will not be overwritten.",
            )
        } finally {
            if (cfg.hasChanged()) {
                cfg.save()
            }
        }
    }

    internal fun loadMainConfigs(event: FMLPreInitializationEvent): Unit {
        val configDir = modConfigDirectory ?: File(event.modConfigurationDirectory, CONFIG_SUBDIR).apply { mkdirs() }
        modConfigDirectory = configDir
        baseConfigDirectory = event.modConfigurationDirectory
        gameDirectory = event.modConfigurationDirectory.parentFile
        lastLoadedSide = event.side

        loadCommonConfig(Configuration(File(configDir, COMMON_FILE_NAME)))
        loadClientConfig(Configuration(File(configDir, CLIENT_FILE_NAME)), event.side)
        loadServerConfig(Configuration(File(configDir, SERVER_FILE_NAME)))
        syncDerivedViews()
    }

    internal fun reloadAll(): Unit {
        val baseDir = baseConfigDirectory ?: return
        loadPreloadConfig(baseDir)
        loadCommonConfig(Configuration(File(requireNotNull(modConfigDirectory), COMMON_FILE_NAME)))
        loadClientConfig(Configuration(File(requireNotNull(modConfigDirectory), CLIENT_FILE_NAME)), lastLoadedSide)
        loadServerConfig(Configuration(File(requireNotNull(modConfigDirectory), SERVER_FILE_NAME)))
        syncDerivedViews()
    }

    internal fun shouldOverwriteDefaultPack(): Boolean = !preload.defaultPackDebug

    internal fun setOverwriteEnabled(enabled: Boolean): Unit {
        preload.defaultPackDebug = !enabled
        val cfg = preloadConfig ?: return
        cfg.get("gunpack", "DefaultPackDebug", false).set(!enabled)
        cfg.save()
    }

    internal fun applyServerToggle(key: ServerToggleKey, enabled: Boolean): Unit {
        when (key) {
            ServerToggleKey.DEFAULT_TABLE_LIMIT -> server.enableTableFilter = enabled
            ServerToggleKey.SERVER_SHOOT_NETWORK_CHECK -> server.serverShootNetworkCheck = enabled
            ServerToggleKey.SERVER_SHOOT_COOLDOWN_CHECK -> server.serverShootCooldownCheck = enabled
        }
        val cfg = serverConfig ?: return
        when (key) {
            ServerToggleKey.DEFAULT_TABLE_LIMIT -> cfg.get("misc", "EnableDefaultGunSmithTableFilter", true).set(enabled)
            ServerToggleKey.SERVER_SHOOT_NETWORK_CHECK -> cfg.get("misc", "ServerShootNetworkCheck", true).set(enabled)
            ServerToggleKey.SERVER_SHOOT_COOLDOWN_CHECK -> cfg.get("misc", "ServerShootCooldownCheck", true).set(enabled)
        }
        cfg.save()
    }

    internal fun getModConfigDirectory(): File? = modConfigDirectory

    internal fun getGameDirectory(): File? = gameDirectory

    @JvmStatic
    fun isLaserFadeOutEnabledForJava(): Boolean = client.enableLaserFadeOut

    /** 兼容层 ③：F6 的标量 fov 兜底开关（Java 侧调用入口）。 */
    @JvmStatic
    fun isIronZoomFovFallbackEnabled(): Boolean = client.enableIronZoomFovFallback

    private fun loadCommonConfig(cfg: Configuration): Unit {
        commonConfig = cfg
        try {
            cfg.load()
            common.defaultGunFireSoundDistance = cfg.getInt(
                "DefaultGunFireSoundDistance", "gun", 64, 0, Int.MAX_VALUE,
                "The default fire sound range (block)."
            )
            common.defaultGunSilenceSoundDistance = cfg.getInt(
                "DefaultGunSilenceSoundDistance", "gun", 16, 0, Int.MAX_VALUE,
                "The silencer default fire sound range (block)."
            )
            common.defaultGunOtherSoundDistance = cfg.getInt(
                "DefaultGunOtherSoundDistance", "gun", 16, 0, Int.MAX_VALUE,
                "The range (block) of other gun sounds, reloading sounds, etc."
            )
            common.creativePlayerConsumeAmmo = cfg.getBoolean(
                "CreativePlayerConsumeAmmo", "gun", true,
                "Whether or not the player will consume ammo in creative mode."
            )
            common.autoReloadWhenRespawn = cfg.getBoolean(
                "AutoReloadWhenRespawn", "gun", false,
                "Auto reload all guns in the player inventory after respawn."
            )

            common.explosiveAmmoDestroysBlock = cfg.getBoolean(
                "ExplosiveAmmoDestroysBlock", "ammo", true,
                "Warning: Ammo with explosive properties can break blocks."
            )
            common.explosiveAmmoFire = cfg.getBoolean(
                "ExplosiveAmmoFire", "ammo", false,
                "Warning: Ammo with explosive properties can set surroundings on fire."
            )
            common.explosiveAmmoKnockBack = cfg.getBoolean(
                "ExplosiveAmmoKnockBack", "ammo", true,
                "Ammo with explosive properties can add knockback effect."
            )
            common.explosiveAmmoVisibleDistance = cfg.getInt(
                "ExplosiveAmmoVisibleDistance", "ammo", 192, 0, Int.MAX_VALUE,
                "The distance at which the explosion effect can be seen."
            )
            common.teleportDodgeEntityIds = cfg.getStringList(
                "TeleportDodgeEntityIds", "ammo",
                arrayOf(
                    "minecraft:enderman",
                    "srparasites:sim_enderman",
                    "srparasites:sim_endermanhead",
                    "srparasites:mar_enderman",
                    "srparasites:fer_enderman",
                    "mekanism:babyenderman"
                ),
                "Entity IDs that dodge indirect damage. Bullets bypass this for listed entities."
            ).toList()
            common.passThroughBlocks = cfg.getStringList(
                "PassThroughBlocks", "ammo", emptyArray(),
                "Those blocks that the ammo can pass through."
            ).toList()
            common.destroyGlass = cfg.getBoolean(
                "DestroyGlass", "ammo", true,
                "Whether a ammo can break glass."
            )
            common.igniteBlock = cfg.getBoolean(
                "IgniteBlock", "ammo", true,
                "Whether ammo can ignite blocks."
            )
            common.igniteEntity = cfg.getBoolean(
                "IgniteEntity", "ammo", true,
                "Whether ammo can ignite entities."
            )
            common.globalBulletSpeedModifier = cfg.getFloat(
                "GlobalBulletSpeedModifier", "ammo", 2.0f, 0.01f, 20.0f,
                "Global bullet speed modifier."
            ).toDouble()

            common.legacyDefaultPackDebug = cfg.getBoolean(
                "DefaultPackDebug", "other", false,
                "Deprecated: now move to .minecraft/tacz/tacz-pre.cfg or config/tacz/tacz-pre.cfg."
            )
            common.targetSoundDistance = cfg.getInt(
                "TargetSoundDistance", "other", 128, 0, Int.MAX_VALUE,
                "The farthest sound distance of the target, including minecarts type."
            )
            common.serverHitboxOffset = cfg.getFloat(
                "ServerHitboxOffset", "other", 3.0f, -Float.MAX_VALUE, Float.MAX_VALUE,
                "DEV: Server hitbox offset."
            ).toDouble()
            common.serverHitboxLatencyFix = cfg.getBoolean(
                "ServerHitboxLatencyFix", "other", true,
                "Server hitbox latency fix."
            )
            common.serverHitboxLatencyMaxSaveMs = cfg.getFloat(
                "ServerHitboxLatencyMaxSaveMs", "other", 1000.0f, 250.0f, Float.MAX_VALUE,
                "The maximum latency (in milliseconds) for the server hitbox latency fix saved."
            ).toDouble()
        } finally {
            if (cfg.hasChanged()) {
                cfg.save()
            }
        }
    }

    private fun loadClientConfig(cfg: Configuration, side: Side): Unit {
        clientConfig = cfg
        try {
            cfg.load()
            client.holdToAim = cfg.getBoolean("HoldToAim", "key", true, "Hold right mouse button to aim.")
            client.holdToCrawl = cfg.getBoolean("HoldToCrawl", "key", true, "Hold the crawl button to crawl.")
            client.autoReload = cfg.getBoolean("AutoReload", "key", false, "Try to reload automatically when the gun is empty.")

            client.enableLaserFadeOut = cfg.getBoolean("EnableLaserFadeOut", "render", true, "Apply fade-out effect on the laser beam.")
            client.gunLodRenderDistance = cfg.getInt("GunLodRenderDistance", "render", 0, 0, Int.MAX_VALUE, "How far to display the LOD model, 0 means always display.")
    client.renderMuzzleSmoke = cfg.getBoolean("RenderMuzzleSmoke", "render", true, "Whether or not to render the renew (particle) muzzle smoke. Disable this if translucent smoke has issues with shaders.")
            client.staticItemGunVbo = cfg.getBoolean("EnableStaticItemGunVbo", "render", true, "Experimental VBO rendering for third-person held guns. Falls back to immediate mode on GL errors or when disabled.")
        client.renderCreativePackSidebar = cfg.getBoolean("RenderCreativePackSidebar", "render", true, "Show the per-content-pack filter sidebar on TaCZ creative tabs.")
            client.hitParticleEnable = cfg.getBoolean("HitParticleEnable", "render", true, "Whether or not to spawn hit particles (bullet hole / block debris).")
            client.hitExtraParticleEnable = cfg.getBoolean("HitExtraParticleEnable", "render", true, "Whether or not to spawn display-configured extra hit particles. Disabling this keeps the basic block hit particles.")
            client.hitParticleMaxDistance = cfg.getInt("HitParticleMaxDistance", "render", 64, 0, Int.MAX_VALUE, "The farthest distance to spawn extra hit particles, 0 means always spawn.")
            client.experimentalScopeLens = cfg.getBoolean("EnableExperimentalScopeLens", "render", true, "Experimental screen-space scope lens pass (distortion / aberration / vignette / tint / night & thermal vision).")
            // S7 基线补齐（上游 1.2.0 配置键，默认值抄上游）：
            client.autoSelectGunSmithTableFilter = cfg.getBoolean("AutoSelectGunSmithTableFilter", "render", true, "Whether or not to automatically select the gun smith table's held item filter when opening it with a gun, attachment or ammo in main hand.")
            client.enableLazyClientAssetLoad = cfg.getBoolean("EnableLazyClientAssetLoad", "render", true, "Upstream builds heavy client assets on demand; 1.12 loads everything eagerly, so this key is recorded for config compatibility and has no effect.")
            client.firstPersonAnimationSoundTracking = cfg.getBoolean("FirstPersonAnimationSoundTracking", "render", false, "Use a non-relative entity-tracking world sound source for first-person animation keyframe sounds. Recorded for config compatibility; 1.12 uses its own sound positioning.")
            client.renderThirdPersonOffhandAndHotbarGun = cfg.getBoolean("RenderThirdPersonOffhandAndHotbarGun", "render", true, "Render holstered guns on other players' bodies (offhand_show / hotbar_show from gun display) in third person.")
            client.scopeThermalEnable = cfg.getBoolean("EnableScopeThermal", "render", true, "Whether thermal scope vision modes are allowed. Disabling this makes thermal scopes fall back to normal vision.")
            client.bulletHoleParticleLife = cfg.getInt("BulletHoleParticleLife", "render", 400, 0, Int.MAX_VALUE, "The existence time of bullet hole particles, in tick.")
            client.bulletHoleParticleFadeThreshold = cfg.getFloat("BulletHoleParticleFadeThreshold", "render", 0.98f, 0.0f, 1.0f, "The threshold for fading out when rendering bullet hole particles.").toDouble()
            client.crosshairType = cfg.getString("CrosshairType", "render", "DOT_1", "The crosshair when holding a gun.")
            client.hitMarkerStartPosition = cfg.getFloat("HitMarketStartPosition", "render", 4.0f, -1024.0f, 1024.0f, "The starting position of the hit marker.").toDouble()
            client.headShotDebugHitbox = cfg.getBoolean("HeadShotDebugHitbox", "render", false, "Whether or not to display the head shot hitbox.")
            client.gunHudEnable = cfg.getBoolean("GunHUDEnable", "render", true, "Whether or not to display the gun HUD.")
            client.killAmountEnable = cfg.getBoolean("KillAmountEnable", "render", true, "Whether or not to display the kill amount.")
            client.killAmountDurationSecond = cfg.getFloat("KillAmountDurationSecond", "render", 3.0f, 0.0f, Float.MAX_VALUE, "The duration of the kill amount, in second.").toDouble()
            client.targetRenderDistance = cfg.getInt("TargetRenderDistance", "render", 128, 0, Int.MAX_VALUE, "The farthest render distance of the target, including minecarts type.")
            client.firstPersonBulletTracerEnable = cfg.getBoolean("FirstPersonBulletTracerEnable", "render", true, "Whether or not to render first person bullet trail.")
            client.disableInteractHudText = cfg.getBoolean("DisableInteractHudText", "render", false, "Disable the interact HUD text in the center of the screen.")
            client.damageCounterResetTime = cfg.getInt("DamageCounterResetTime", "render", 2000, 10, Int.MAX_VALUE, "Max time the damage counter will reset.")
            client.disableMovementAttributeFov = cfg.getBoolean("DisableMovementAttributeFov", "render", true, "Disable the FOV effect from the movement speed attribute while holding a gun.")
            client.gunHurtBobMultiplier = cfg.getFloat("GunHurtBobMultiplier", "render", 0.1f, 0.0f, 1.0f, "First-person vanilla hurt tilt multiplier while holding a gun in the main hand. 0 disables it, 1 preserves vanilla strength.")
            client.enableTaczIdInTooltip = cfg.getBoolean("EnableTaczIdInTooltip", "render", true, "Enable the display of the TACZ ID in the tooltip when advanced tooltip is enabled.")
            client.enableCameraRecoil = cfg.getBoolean("EnableCameraRecoil", "render", true, "Apply recoil to the player camera. Disable to A/B test recoil changes.")
            client.enableIronZoomFovFallback = cfg.getBoolean("EnableIronZoomFovFallback", "render", true, "Use the scalar fov fallback for iron sights. Disable to A/B test FOV handling.")
            client.blockEntityTranslucent = cfg.getBoolean("EnableBlockEntityTranslucent", "render", false, "Enable translucent block-entity rendering.")

            client.screenDistanceCoefficient = cfg.getFloat("ScreenDistanceCoefficient", "Zoom", 1.33f, 0.0f, 3.0f, "Screen distance coefficient for zoom.").toDouble()
            client.zoomSensitivityBaseMultiplier = cfg.getFloat("ZoomSensitivityBaseMultiplier", "Zoom", 1.0f, 0.0f, 2.0f, "Zoom sensitivity base multiplier.").toDouble()
        } catch (t: Throwable) {
            TACZLegacy.logger.warn("Failed to load ${side.name.lowercase()} config, using defaults.", t)
        } finally {
            if (cfg.hasChanged()) {
                cfg.save()
            }
        }
    }

    private fun loadServerConfig(cfg: Configuration): Unit {
        serverConfig = cfg
        try {
            cfg.load()
            server.interactKeyWhitelistBlocks = resolveInteractKeyWhitelistBlocks(
                cfg.getStringList(
                    "InteractKeyWhitelistBlocks", "interact_key", DEFAULT_INTERACT_KEY_WHITELIST_BLOCKS.toTypedArray(),
                    "These whitelist blocks can be interacted with when the interact key is pressed. " +
                        "Empty list falls back to the built-in defaults (upstream tacz:interact_key/whitelist tacz entries)."
                ).toList(),
            )
            server.interactKeyWhitelistEntities = cfg.getStringList(
                "InteractKeyWhitelistEntities", "interact_key", emptyArray(),
                "These whitelist entities can be interacted with when the interact key is pressed."
            ).toList()
            server.interactKeyBlacklistBlocks = cfg.getStringList(
                "InteractKeyBlacklistBlocks", "interact_key", emptyArray(),
                "These blacklist blocks cannot be interacted with when the interact key is pressed."
            ).toList()
            server.interactKeyBlacklistEntities = cfg.getStringList(
                "InteractKeyBlacklistEntities", "interact_key", emptyArray(),
                "These blacklist entities cannot be interacted with when the interact key is pressed."
            ).toList()

            server.damageBaseMultiplier = cfg.getFloat(
                "DamageBaseMultiplier", "base_multiplier", 1.0f, 0.0f, Float.MAX_VALUE,
                "All base damage numbers are multiplied by this factor."
            ).toDouble()
            server.armorIgnoreBaseMultiplier = cfg.getFloat(
                "ArmorIgnoreBaseMultiplier", "base_multiplier", 1.0f, 0.0f, Float.MAX_VALUE,
                "All armor ignore damage numbers are multiplied by this factor."
            ).toDouble()
            server.headShotBaseMultiplier = cfg.getFloat(
                "HeadShotBaseMultiplier", "base_multiplier", 1.0f, 0.0f, Float.MAX_VALUE,
                "All head shot damage numbers are multiplied by this factor."
            ).toDouble()
            server.weightSpeedMultiplier = cfg.getFloat(
                "WeightSpeedMultiplier", "base_multiplier", 0.015f, -1.0f, Float.MAX_VALUE,
                "Movement speed decrease per kg of weight."
            ).toDouble()

            server.headShotAabb = cfg.getStringList(
                "HeadShotAABB", "misc", emptyArray(),
                "The entity head hitbox during headshots. Format: modid:entity [x1, y1, z1, x2, y2, z2]"
            ).toList()
            server.ammoBoxStackSize = cfg.getInt(
                "AmmoBoxStackSize", "misc", 3, 1, Int.MAX_VALUE,
                "The maximum stack size of ammo that the ammo box can hold."
            )
            server.enableCrawl = cfg.getBoolean(
                "EnableCrawl", "misc", true,
                "Whether or not players are allowed to use the crawl feature."
            )
            server.enableCrawlWithoutGun = cfg.getBoolean(
                "EnableCrawlWithoutGun", "misc", true,
                "Allow crawling without holding a gun (upstream default true)."
            )
            server.crawlMaxUpAngle = cfg.getFloat(
                "CrawlMaxUpAngle", "misc", 45.0f, 0.0f, 90.0f,
                "Maximum upward look angle in degrees while crawling."
            ).toDouble()
            server.crawlMaxDownAngle = cfg.getFloat(
                "CrawlMaxDownAngle", "misc", 30.0f, 0.0f, 90.0f,
                "Maximum downward look angle in degrees while crawling."
            ).toDouble()
            server.useHipFireInaccuracyWhileAirborne = cfg.getBoolean(
                "UseHipFireInaccuracyWhileAirborne", "misc", false,
                "Use hip-fire inaccuracy instead of ADS inaccuracy while airborne."
            )
            server.enableGunSoundAnger = cfg.getBoolean(
                "EnableGunSoundAnger", "misc", true,
                "Gunshots anger nearby mobs unless a silencer is installed."
            )
            server.gunSoundNeutralMobAngerDistance = cfg.getInt(
                "GunSoundNeutralMobAngerDistance", "misc", 24, 0, 64,
                "Base anger radius for neutral mobs."
            )
            server.gunSoundHostileMobAngerDistance = cfg.getInt(
                "GunSoundHostileMobAngerDistance", "misc", 32, 0, 64,
                "Base anger radius for hostile mobs."
            )
            server.maxGunSoundMobAngerDistance = cfg.getInt(
                "MaxGunSoundMobAngerDistance", "misc", 64, 1, 64,
                "Hard cap of the anger radius after multipliers."
            )
            server.ignoreTeamFriendlyFire = cfg.getBoolean(
                "IgnoreTeamFriendlyFire", "misc", false,
                "Bullets pass through teammates without consuming pierce."
            )
            server.destroyBlocks = cfg.getStringList(
                "DestroyBlocks", "misc", arrayOf("#forge:glass", "#forge:glass_panes"),
                "Blocks bullets can destroy; # prefix means ore dictionary / tag."
            ).toList()
            server.destroyBlockHardnessThreshold = cfg.getFloat(
                "DestroyBlockHardnessThreshold", "misc", 1.0f, 0.0f, Float.MAX_VALUE,
                "Only blocks with hardness below this threshold can be destroyed."
            ).toDouble()
            server.enableBulletDamageIgnoreList = cfg.getBoolean(
                "EnableBulletDamageIgnoreList", "misc", false,
                "Enable the bullet damage ignore list."
            )
            server.bulletDamageIgnoreList = cfg.getStringList(
                "BulletDamageIgnoreList", "misc",
                arrayOf("minecraft:painting", "minecraft:item_frame", "minecraft:glow_item_frame"),
                "Entities bullets ignore when the ignore list is enabled."
            ).toList()
            server.bulletHitBlockEffectSendDistance = cfg.getInt(
                "BulletHitBlockEffectSendDistance", "misc", 128, 0, Int.MAX_VALUE,
                "Max distance for sending block hit effects to clients."
            )
            server.gunPegboardWhitelistItems = cfg.getStringList(
                "GunPegboardWhitelistItems", "misc", emptyArray(),
                "Items allowed on pegboards; empty means allow all."
            ).toList()
            server.gunPegboardBlacklistItems = cfg.getStringList(
                "GunPegboardBlacklistItems", "misc", emptyArray(),
                "Items never allowed on pegboards."
            ).toList()
            server.enableTableFilter = cfg.getBoolean(
                "EnableDefaultGunSmithTableFilter", "misc", true,
                "Enable the recipe limit of the default gunsmith table or not."
            )
            // S7 基线补齐（上游 1.2.0 配置键；上游已标记 Deprecated. Use vanilla server resource pack）。
            server.clientGunPackDownloadUrls = cfg.getStringList(
                "ClientGunPackDownloadUrls", "misc", emptyArray(),
                "Deprecated. Use vanilla server resource pack. Recorded for config compatibility."
            ).toList()
            server.serverShootNetworkCheck = cfg.getBoolean(
                "ServerShootNetworkCheck", "misc", true,
                "Do server-side network checks while shooting or not."
            )
            server.serverShootCooldownCheck = cfg.getBoolean(
                "ServerShootCooldownCheck", "misc", true,
                "Do server-side shoot cooldown checks or not."
            )
        } finally {
            if (cfg.hasChanged()) {
                cfg.save()
            }
        }
    }

    private fun syncDerivedViews(): Unit {
        HeadShotAabbConfigRead.reload(server.headShotAabb)
        InteractKeyConfigRead.reload(
            blockWhitelist = server.interactKeyWhitelistBlocks,
            entityWhitelist = server.interactKeyWhitelistEntities,
            blockBlacklist = server.interactKeyBlacklistBlocks,
            entityBlacklist = server.interactKeyBlacklistEntities,
        )
        // S5.3 审计 §22：挂板白/黑名单此前无调用点（配置键死键），随派生视图统一刷新。
        com.tacz.legacy.common.item.LegacyGunPegboardItemConfigRead.init()
    }
}
