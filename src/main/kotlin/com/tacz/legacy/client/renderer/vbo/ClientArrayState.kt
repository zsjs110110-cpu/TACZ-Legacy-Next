package com.tacz.legacy.client.renderer.vbo

/**
 * CL22：GL client array 状态跟踪器。
 *
 * 审计发现：`LegacyGunVboCache.draw` 旧实现把三个 `glEnableClientState` 视为一个原子块，
 * 只有三个全部成功后才置 `statesEnabled=true`——中间某个 enable 抛异常时，已启用的数组
 * 不会被 finally 关闭；三个 disable 共用一个 try，首项异常会跳过后两项。
 *
 * 本类逐个记录成功启用的 state，任一 enable 抛异常时已启用项仍可被 `disableAll` 恢复；
 * `disableAll` 对每一项独立 try，单项失败不影响其余项。通过 [ClientArrayOps] 注入，
 * 可在无 GL 上下文的单测里做部分 enable/disable 失败的故障注入。
 */
internal interface ClientArrayOps {
    fun enable(state: Int)
    fun disable(state: Int)
}

internal class ClientArrayState(private val ops: ClientArrayOps) {
    private val enabled = ArrayList<Int>(3)

    /** 已成功启用的 state（按启用顺序），供故障注入断言。 */
    internal fun enabledStates(): List<Int> = enabled.toList()

    /**
     * 逐个启用并记录。若第 N 个 enable 抛异常，前 N-1 个仍留在 enabled 中，
     * 由调用方 finally 的 [disableAll] 恢复；异常继续向上抛给 draw 的 catch。
     */
    fun enableAll(vararg states: Int) {
        for (state in states) {
            ops.enable(state)
            enabled.add(state)
        }
    }

    /** 逐项独立 disable；单项失败只吞掉该项，其余项继续恢复。 */
    fun disableAll() {
        for (index in enabled.indices.reversed()) {
            try {
                ops.disable(enabled[index])
            } catch (_: Throwable) {
            }
        }
        enabled.clear()
    }
}
