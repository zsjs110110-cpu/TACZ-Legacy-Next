package com.tacz.legacy.api

import net.minecraft.entity.ai.attributes.AttributeMap
import net.minecraft.entity.ai.attributes.RangedAttribute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * EV-02：bullet_resistance 属性语义（§33）。
 * AttributeMap/RangedAttribute 是纯 Java 数据结构，无需 world/Bootstrap 即可构造，
 * 这里验证与 LegacyEntityDamageEvent 消费端约定的值域/默认值/幂等行为。
 */
class LegacyModAttributesTest {

    @Test
    fun `attribute default is 0 with clamped range 0 to 1`() {
        val attribute = LegacyModAttributes.BULLET_RESISTANCE
        assertTrue(attribute is RangedAttribute)
        assertEquals(0.0, attribute.defaultValue, 0.0)
        // 1.12 RangedAttribute 无 min/max getter，值域经 clampValue 验证
        assertEquals(0.0, attribute.clampValue(-1.0), 0.0)
        assertEquals(0.5, attribute.clampValue(0.5), 0.0)
        assertEquals(1.0, attribute.clampValue(2.0), 0.0)
    }

    @Test
    fun `registered instance defaults to 0 and clamps modifiers to 1`() {
        val map = AttributeMap()
        val instance = map.registerAttribute(LegacyModAttributes.BULLET_RESISTANCE)
        assertEquals(0.0, instance.attributeValue, 0.0)

        // +0.5 修正 → 抗性 0.5（handler 乘数 0.5）
        instance.applyModifier(RangedAttributeTestHelper.modifier("half", 0.5, 0))
        assertEquals(0.5, instance.attributeValue, 1.0E-6)

        // +2 修正被 RangedAttribute 值域钳制到 1（handler 乘数 0 = 完全免疫）
        instance.removeModifier(RangedAttributeTestHelper.modifier("half", 0.5, 0))
        instance.applyModifier(RangedAttributeTestHelper.modifier("full", 2.0, 0))
        assertEquals(1.0, instance.attributeValue, 1.0E-6)
    }

    @Test
    fun `registerAttribute throws on double registration - ensureRegistered guards first`() {
        // 1.12 vanilla registerAttribute 非幂等（二次注册抛 IllegalArgumentException）——
        // 这正是 LegacyModAttributes.ensureRegistered 先 getEntityAttribute 判空再注册的原因
        //（EntityJoinWorldEvent 每次入世界都会走 ensureRegistered）。
        val map = AttributeMap()
        val first = map.registerAttribute(LegacyModAttributes.BULLET_RESISTANCE)
        // 幂等路径：已有实例时不再调 registerAttribute
        val second = map.getAttributeInstance(LegacyModAttributes.BULLET_RESISTANCE)
            ?: map.registerAttribute(LegacyModAttributes.BULLET_RESISTANCE)
        assertSame(first, second)
        try {
            // 直接二次注册 = 1.12 vanilla 语义抛异常（证明判空前置是必要而非装饰）
            map.registerAttribute(LegacyModAttributes.BULLET_RESISTANCE)
            org.junit.Assert.fail("double registration must throw")
        } catch (_: IllegalArgumentException) {
            // 1.12 vanilla 语义
        }
    }

    @Test
    fun `unregistered map has no instance (upstream null skip semantics)`() {
        val map = AttributeMap()
        // 1.12 AttributeMap.getAttributeInstance(IAttribute) 对未注册属性返回 null
        // ——LegacyEntityDamageEvent.onLivingHurt 的 null 分支 = 不乘。
        assertNull(map.getAttributeInstance(LegacyModAttributes.BULLET_RESISTANCE))
    }
}

/** 测试辅助：构造命名修正（operation 0 = 加算）。 */
private object RangedAttributeTestHelper {
    fun modifier(name: String, amount: Double, operation: Int) =
        net.minecraft.entity.ai.attributes.AttributeModifier(name, amount, operation)
}
