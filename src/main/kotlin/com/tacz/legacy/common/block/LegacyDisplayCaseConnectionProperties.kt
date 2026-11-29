package com.tacz.legacy.common.block

import net.minecraftforge.common.property.IUnlistedProperty

/**
 * 展示柜连接 unlisted 属性（common 层）。
 *
 * 这些属性必须定义在 common 侧：`LegacyGunDisplayCaseBlock#createBlockState` 在方块构造期
 * 就要引用它们，而方块会在专用服务器注册。此前常量放在 `client.renderer.model.LegacyDisplayCaseConnection`
 * 中，专用服触发 SideTransformer 拒绝加载客户端类，导致服务器启动即崩溃（T08 专用服实测）。
 */
public object LegacyDisplayCaseConnectionProperties {

    public val CONNECTED_LEFT: IUnlistedProperty<Boolean> = UnlistedBoolean("connected_left")
    public val CONNECTED_RIGHT: IUnlistedProperty<Boolean> = UnlistedBoolean("connected_right")
    public val CONNECTED_UP: IUnlistedProperty<Boolean> = UnlistedBoolean("connected_up")
    public val CONNECTED_DOWN: IUnlistedProperty<Boolean> = UnlistedBoolean("connected_down")

    private class UnlistedBoolean(private val propertyName: String) : IUnlistedProperty<Boolean> {
        override fun getName(): String = propertyName

        // 必须返回装箱类型 java.lang.Boolean（primitive boolean.class 会让 Forge 的 Class.cast 失败）。
        @Suppress("PLATFORM_CLASS_MISMATCH")
        override fun getType(): Class<Boolean> = java.lang.Boolean::class.java as Class<Boolean>

        override fun isValid(value: Boolean?): Boolean = true

        override fun valueToString(value: Boolean?): String = value?.toString() ?: "null"
    }
}
