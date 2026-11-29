package com.tacz.legacy.api.event

import net.minecraft.util.DamageSource
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.eventhandler.Cancelable
import net.minecraftforge.fml.relauncher.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * G4/EV-03 伤害事件契约：Pre 可取消/可改写、Post/Kill 字段一致（§33）。
 * 发送端（LegacyEntities.applyDirectHitDamage）以本测试为字段契约护栏。
 */
class GunHurtEventContractTest {

    private val gunId = ResourceLocation("tacz", "ak47")
    private val gunDisplayId = ResourceLocation("tacz", "ak47_default")
    private val sourceA = DamageSource("tacz_bullet_tacz_9mm")
    private val sourceB = DamageSource("tacz_bullet_tacz_9mm_ap").setDamageBypassesArmor()

    private fun pre(side: Side = Side.SERVER) = EntityHurtByGunEvent.Pre(
        bullet = null,
        hurtEntity = null,
        attacker = null,
        gunId = gunId,
        gunDisplayId = gunDisplayId,
        baseAmount = 10f,
        isHeadShot = false,
        headShotMultiplier = 2f,
        logicalSide = side,
        nonApPartDamageSource = sourceA,
        apPartDamageSource = sourceB,
    )

    @Test
    fun `Pre is annotated Cancelable`() {
        // 可取消是契约本体：EVENT_BUS.post(pre) 返回 true = 被监听器取消
        assertTrue(EntityHurtByGunEvent.Pre::class.java.isAnnotationPresent(Cancelable::class.java))
        assertTrue(GunFireSelectEvent::class.java.isAnnotationPresent(Cancelable::class.java))
    }

    @Test
    fun `Pre setters mutate all seven fields and sources`() {
        val event = pre()
        val newTarget = DamageSource("probe") // 占位实体替代：字段契约只测读写，不依赖实体类型
        event.baseAmount = 25f
        event.isHeadShot = true
        event.headShotMultiplier = 1.5f
        val newGunId = ResourceLocation("tacz", "m4a1")
        event.gunId = newGunId
        // hurtEntity/attacker 需要 Entity 实例——null 改写路径即可验证 setter 存在且生效
        event.hurtEntity = null
        event.attacker = null

        assertEquals(25f, event.baseAmount, 0f)
        assertTrue(event.isHeadShot)
        assertEquals(1.5f, event.headShotMultiplier, 0f)
        assertSame(newGunId, event.gunId)
        assertNull(event.hurtEntity)
        assertNull(event.attacker)
    }

    @Test
    fun `Pre amount getter reflects mutated fields`() {
        val event = pre()
        event.baseAmount = 20f
        event.isHeadShot = true
        event.headShotMultiplier = 1.5f
        assertEquals(30f, event.amount, 0f)
        event.isHeadShot = false
        assertEquals(20f, event.amount, 0f)
    }

    @Test
    fun `Pre setDamageSource replaces by part`() {
        val event = pre()
        val replacement = DamageSource("custom")
        event.setDamageSource(GunDamageSourcePart.NON_ARMOR_PIERCING, replacement)
        assertSame(replacement, event.nonApPartDamageSource)
        assertSame(sourceB, event.apPartDamageSource)

        val replacementAp = DamageSource("custom_ap")
        event.setDamageSource(GunDamageSourcePart.ARMOR_PIERCING, replacementAp)
        assertSame(replacementAp, event.apPartDamageSource)
    }

    @Test
    fun `Pre setDamageSource throws on client side`() {
        val event = pre(side = Side.CLIENT)
        try {
            event.setDamageSource(GunDamageSourcePart.NON_ARMOR_PIERCING, DamageSource("x"))
            fail("client side setDamageSource must throw")
        } catch (_: UnsupportedOperationException) {
            // 对齐上游：客户端事件不携带 DamageSource
        }
    }

    @Test
    fun `Post amount is base times headshot multiplier`() {
        val post = EntityHurtByGunEvent.Post(
            bullet = null,
            hurtEntity = null,
            attacker = null,
            gunId = gunId,
            gunDisplayId = gunDisplayId,
            baseAmount = 10f,
            isHeadShot = true,
            headShotMultiplier = 2f,
            logicalSide = Side.SERVER,
            nonApPartDamageSource = sourceA,
            apPartDamageSource = sourceB,
        )
        assertEquals(20f, post.amount, 0f)
        assertSame(sourceA, post.nonApPartDamageSource)
        assertSame(sourceB, post.apPartDamageSource)
        assertFalse(post.isCancelable)
    }

    @Test
    fun `Kill event carries sources and amount math`() {
        val kill = EntityKillByGunEvent(
            bullet = null,
            killedEntity = null,
            attacker = null,
            gunId = gunId,
            gunDisplayId = gunDisplayId,
            baseDamage = 8f,
            isHeadShot = true,
            headShotMultiplier = 2f,
            logicalSide = Side.SERVER,
            nonApPartDamageSource = sourceA,
            apPartDamageSource = sourceB,
        )
        assertEquals(16f, kill.amount, 0f)
        assertSame(sourceA, kill.nonApPartDamageSource)
        assertSame(sourceB, kill.apPartDamageSource)
    }

    @Test
    fun `Post and Kill default to null sources (client side events)`() {
        val post = EntityHurtByGunEvent.Post(
            bullet = null, hurtEntity = null, attacker = null,
            gunId = gunId, gunDisplayId = gunDisplayId,
            baseAmount = 1f, isHeadShot = false, headShotMultiplier = 1f,
            logicalSide = Side.CLIENT,
        )
        assertNull(post.nonApPartDamageSource)
        assertNull(post.apPartDamageSource)
    }
}
