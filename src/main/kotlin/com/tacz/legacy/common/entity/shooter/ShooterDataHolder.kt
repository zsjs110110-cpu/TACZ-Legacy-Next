package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.api.entity.ReloadState
import net.minecraft.item.ItemStack
import java.util.function.Supplier

/**
 * 每个 LivingEntity 持有的枪械操作状态数据。
 * 与上游 TACZ ShooterDataHolder 字段一致。
 */
public class ShooterDataHolder {
    public companion object {
        /**
         * 旧版“从未射击”哨兵。§60 起合法相对时间戳可以为负，且 rebase 可以把合法值平移到
         * 恰好 -1；因此它**不再是唯一的未初始化状态**。运行期判断以 [timedShotCount] 为准，
         * 该值只用于字段默认值和脚本/兼容语义。
         */
        public const val NO_TIMESTAMP: Long = -1L
    }

    // S0 时基改为 tick 后，base 必须与同 epoch：默认 0 表示"尚未握手"。
    @JvmField public var baseTimestamp: Long = 0L
    @JvmField public var shootTimestamp: Long = NO_TIMESTAMP
    @JvmField public var lastShootTimestamp: Long = NO_TIMESTAMP

    /**
     * 已成功记录的时间戳射击数（服务端成功射击 / 客户端本地发射）。
     * 用显式状态区分“从未射击”和“合法时间戳恰好等于 -1”：-1 是网络可表达的 Long，
     * 不能作为唯一未初始化判据。0 = 从未射击；1 = 只有当前 shootTimestamp；>=2 = 上一发也有效。
     */
    @JvmField public var timedShotCount: Int = 0

    /** 是否有可参与冷却/网络校验的当前射击时间戳。 */
    public val hasTimedShot: Boolean get() = timedShotCount > 0

    /** 是否有可参与 rebase 的上一发时间戳。 */
    public val hasLastTimedShot: Boolean get() = timedShotCount > 1
    @JvmField public var meleeTimestamp: Long = -1L
    @JvmField public var meleePrepTickCount: Int = -1
    @JvmField public var drawTimestamp: Long = -1L
    @JvmField public var boltTimestamp: Long = -1L
    @JvmField public var isBolting: Boolean = false
    @JvmField public var aimingProgress: Float = 0f
    @JvmField public var aimingTimestamp: Long = -1L
    @JvmField public var isAiming: Boolean = false
    @JvmField public var reloadTimestamp: Long = -1L
    internal var serverReloadRemaining = ReloadState.NOT_RELOADING_COUNTDOWN
    @JvmField public var reloadStateType: ReloadState.StateType = ReloadState.StateType.NOT_RELOADING
    @JvmField public var currentGunItem: Supplier<ItemStack>? = null
    /** 最近一次 draw 时的“快捷栏槽位|枪械 ID”签名，用于服务端检测切枪 */
    @JvmField public var drawnGunSignature: String? = null
    @JvmField public var currentPutAwayTimeS: Float = 0f
    @JvmField public var sprintTimeS: Float = 0f
    @JvmField public var sprintTimestamp: Long = -1L
    @JvmField public var knockbackStrength: Double = -1.0
    @JvmField public var shootCount: Int = 0
    @JvmField public var isCrawling: Boolean = false
    @JvmField public var heatTimestamp: Long = -1L
    @JvmField public var chargeProgress: Float = 0f
    /** S3.5（对齐上游 LocalPlayerDataHolder#isCharging）：客户端蓄力射击路径每 tick 重算并维护。 */
    @JvmField public var isCharging: Boolean = false
    @JvmField public var scriptData: Any? = null
    internal var numericPropertyCache: LegacyGunPropertyModification.NumericCache? = null
    /** 客户端专有：主动卸弹后抑制自动换弹，直到下一次切枪/换弹/射击（对齐上游 autoReloadSuppressed）。 */
    @JvmField public var autoReloadSuppressed: Boolean = false

    /**
     * 审计 §16（§15.4 根因）：握手重定 base 时，已存的相对时间戳必须随 epoch 平移，
     * 否则新相对时间从 0 起算而 shootTimestamp 停在旧 epoch，冷却 = 射速间隔 + 旧值，
     * 表现为 reload 后数分钟无法射击。上游用墙钟绝对时间天然免疫；tick epoch 下须显式迁移。
     * 只迁移相对 base 的字段；draw/bolt/aiming/heat 是绝对 tick 时基、reload/melee 是墙钟，均不受影响。
     */
    public fun rebaseTimestamp(newBase: Long) {
        val delta = baseTimestamp - newBase
        // 用显式计数而不是值比较：合法时间戳可能恰为 -1，仍必须随 base 平移。
        if (timedShotCount > 0) shootTimestamp += delta
        if (timedShotCount > 1) lastShootTimestamp += delta
        baseTimestamp = newBase
    }

    public fun initialData() {
        shootTimestamp = NO_TIMESTAMP
        lastShootTimestamp = NO_TIMESTAMP
        timedShotCount = 0
        meleeTimestamp = -1L
        meleePrepTickCount = -1
        drawTimestamp = -1L
        boltTimestamp = -1L
        isBolting = false
        aimingProgress = 0f
        aimingTimestamp = -1L
        isAiming = false
        reloadTimestamp = -1L
        serverReloadRemaining = ReloadState.NOT_RELOADING_COUNTDOWN
        reloadStateType = ReloadState.StateType.NOT_RELOADING
        sprintTimeS = 0f
        sprintTimestamp = -1L
        shootCount = 0
        // 切枪/收枪后不保留趴下状态，避免新枪 can_crawl=false 时仍处于趴下判定
        isCrawling = false
        heatTimestamp = -1L
        chargeProgress = 0f
        isCharging = false
        scriptData = null
        numericPropertyCache = null
        autoReloadSuppressed = false
    }
}
