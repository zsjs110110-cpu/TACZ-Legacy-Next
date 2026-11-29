package com.tacz.legacy.api.entity

/**
 * 换弹状态，与上游 TACZ ReloadState 行为一致。
 *
 * getCountDown() = 上游语义：NOT_RELOADING 恒返回 -1，其余返回剩余毫秒；
 * 原始计时值单独保存在 [rawCountDown]（经 setCountDown 写入）。
 */
public class ReloadState(
    public var stateType: StateType = StateType.NOT_RELOADING,
    private var rawCountDown: Long = NOT_RELOADING_COUNTDOWN,
) {
    public constructor(src: ReloadState) : this(src.stateType, src.rawCountDown)

    /** 上游 ReloadState#getCountDown：NOT_RELOADING 时固定 -1。 */
    public fun getCountDown(): Long {
        return if (stateType == StateType.NOT_RELOADING) NOT_RELOADING_COUNTDOWN else rawCountDown
    }

    public fun setCountDown(countDown: Long) {
        rawCountDown = countDown
    }

    /** @deprecated 保留别名以免破坏既有调用；语义与 [getCountDown] 一致。 */
    @Deprecated("Use getCountDown()", ReplaceWith("getCountDown()"))
    public fun getEffectiveCountDown(): Long = getCountDown()

    public fun isReloading(): Boolean = stateType.isReloading()
    public fun isReloadingEmpty(): Boolean = stateType.isReloadingEmpty()
    public fun isReloadingTactical(): Boolean = stateType.isReloadingTactical()
    public fun isReloadFinishing(): Boolean = stateType.isReloadFinishing()

    override fun equals(other: Any?): Boolean {
        if (other !is ReloadState) return false
        return other.stateType == stateType && other.rawCountDown == rawCountDown
    }

    override fun hashCode(): Int = 31 * stateType.hashCode() + rawCountDown.hashCode()

    public enum class StateType {
        NOT_RELOADING,
        EMPTY_RELOAD_FEEDING,
        EMPTY_RELOAD_FINISHING,
        TACTICAL_RELOAD_FEEDING,
        TACTICAL_RELOAD_FINISHING;

        public fun isReloadingEmpty(): Boolean =
            this == EMPTY_RELOAD_FEEDING || this == EMPTY_RELOAD_FINISHING

        public fun isReloadingTactical(): Boolean =
            this == TACTICAL_RELOAD_FEEDING || this == TACTICAL_RELOAD_FINISHING

        public fun isReloading(): Boolean = isReloadingEmpty() || isReloadingTactical()

        public fun isReloadFinishing(): Boolean =
            this == EMPTY_RELOAD_FINISHING || this == TACTICAL_RELOAD_FINISHING
    }

    public companion object {
        public const val NOT_RELOADING_COUNTDOWN: Long = -1L
    }
}
