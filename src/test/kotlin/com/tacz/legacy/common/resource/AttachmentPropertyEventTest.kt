package com.tacz.legacy.common.resource

import com.tacz.legacy.api.event.AttachmentPropertyEvent
import net.minecraft.init.Bootstrap
import net.minecraft.item.ItemStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

/**
 * B1 / A01：AttachmentPropertyEvent 的列表可变性验证
 * （上游 AttachmentPropertyManager.postChangeEvent 生态位等价）。
 *
 * 事件携带的各 modifier 列表必须是**可变**且与收集结果**同引用**——
 * 监听者增删 modifier 直接影响本次发射的属性收集。
 */
class AttachmentPropertyEventTest {
    @Before
    fun setUp() {
        Bootstrap.register()
    }

    @Test
    fun `event carries mutable lists shared with collector`() {
        val armorIgnore = ArrayList<com.tacz.legacy.api.modifier.Modifier>()
        val damage = ArrayList<com.tacz.legacy.api.modifier.Modifier>()
        val event = AttachmentPropertyEvent(
            gunItem = ItemStack(net.minecraft.init.Items.STICK),
            armorIgnore = armorIgnore,
            headShot = ArrayList(),
            pierce = ArrayList(),
            knockback = ArrayList(),
            damage = damage,
            ammoSpeed = ArrayList(),
            effectiveRange = ArrayList(),
        )
        assertSame("event 的列表必须与收集者同引用", armorIgnore, event.armorIgnore)
        assertSame(damage, event.damage)
        // 监听者在事件里追加 modifier → 收集者侧可见
        event.armorIgnore.add(com.tacz.legacy.api.modifier.Modifier(0.5, 0.0, 1.0))
        assertEquals(1, armorIgnore.size)
    }

    // Forge bus 传递性（register→post→listener 收到）不在单测环境验证：
    // 1.12 EventBus 的 ASM 事件分发依赖 LaunchWrapper 运行时，裸 JUnit 里
    // 监听器注册不生效。该链路的活验在游戏内进行（collectAttachmentModifiers
    // 每次射击都会 post，隔离枪包 + 游戏内监听可证）。
}
