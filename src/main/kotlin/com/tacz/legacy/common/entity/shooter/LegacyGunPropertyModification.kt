package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.common.resource.GunCombatData
import com.tacz.legacy.common.resource.LuaSafeCoerce
import org.luaj.vm2.LuaValue
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.common.item.LegacySlotAdapterHelper
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.item.ItemStack

/**
 * B1 / A01：上游 ModernKineticGunItem.modifyProperty（1.2.0 L316-340）等价的
 * 运行期属性动态修改链。
 *
 * 上游语义（子弹构造与命中结算时逐属性执行）：
 * 1. defaultPropertyModification.modify —— 内置修改规则（上游唯一规则：
 *    EXTENDED_MAG 带 `tacz:intrinsic/slug` allow tag 时 BULLET_AMOUNT 强制 1，
 *    该规则在子弹数量消费点 [TACZGunPropertyResolver.resolveBulletAmount] 处接入）；
 * 2. 枪包数据脚本：以**属性 id 为 lua 函数名**，入参 `(api, id, original)`，
 *    返回值经 CoerceLuaToJava 转回 Java 类型；
 * 3. 脚本缺失/未定义/抛错/返回 nil → 回退（上游 Optional 链 + try/catch warn）。
 *
 * 本侧异常安全与一次性日志复用 [GunScriptHooks]（等价上游
 * `"Gun Script" marker warn + 返回 afterDefaultModification`）。
 */
internal object LegacyGunPropertyModification {
    // ------------------------------------------------------------------
    // 上游 GunProperties / GunProperties.RuntimeOnly 的属性 id（= lua 函数名）
    // ------------------------------------------------------------------
    const val DAMAGE = "damage"
    const val ARMOR_IGNORE = "armor_ignore"
    const val HEADSHOT_MULTIPLIER = "head_shot"
    const val KNOCKBACK = "knockback"
    const val EFFECTIVE_RANGE = "effective_range"
    const val PIERCE = "pierce"
    const val BULLET_LIFE = "bullet_life"
    const val BULLET_GRAVITY = "bullet_gravity"
    const val BULLET_FRICTION = "bullet_friction"
    const val IGNITE_ENTITY = "ignite_entity"
    const val IGNITE_ENTITY_TIME = "ignite_entity_time"
    const val IGNITE_BLOCK = "ignite_block"
    const val EXPLODE_ENABLED = "explode_enabled"
    const val EXPLOSION_DAMAGE = "explosion_damage"
    const val EXPLOSION_RADIUS = "explosion_radius"
    const val EXPLOSION_KNOCKBACK = "explosion_knockback"
    const val EXPLOSION_DESTROYS_BLOCK = "explosion_destroys_block"
    const val EXPLOSION_DELAY = "explosion_delay"

    // ------------------------------------------------------------------
    // 缓存属性（上游 AttachmentPropertyManager.postChangeEvent →
    // `modify_cached_property` 统一函数名，入参 (api, id, value)）
    // ------------------------------------------------------------------
    const val MODIFY_CACHED_PROPERTY = "modify_cached_property"

    const val AMMO_SPEED = "ammo_speed"
    const val WEIGHT = "weight_modifier"

    internal class NumericCache(
        val snapshot: TACZRuntimeSnapshot,
        val stack: ItemStack,
        val signature: List<Any?>,
    ) {
        val values = HashMap<String, Pair<Number, Number>>()
    }

    private fun numericCache(holder: ShooterDataHolder, stack: ItemStack, gun: IGun): NumericCache {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val signature = buildList {
            add(gun.getGunId(stack))
            add(gun.getFireMode(stack))
            for (type in AttachmentType.values()) {
                if (type == AttachmentType.NONE) continue
                add(gun.getAttachmentTag(stack, type)?.copy())
                add(LegacySlotAdapterHelper.getSlotAdapter(stack, type))
            }
        }
        val previous = holder.numericPropertyCache
        if (previous != null && previous.snapshot === snapshot && previous.stack === stack &&
            previous.signature == signature) return previous
        return NumericCache(snapshot, stack, signature).also { holder.numericPropertyCache = it }
    }

    fun cachedValue(holder: ShooterDataHolder, stack: ItemStack, id: String): LuaValue {
        val gun = IGun.getIGunOrNull(stack) ?: return LuaValue.NIL
        val value = numericCache(holder, stack, gun).values[id]?.second ?: return LuaValue.NIL
        return LuaSafeCoerce.coerce(value)
    }

    fun modifyCached(
        api: TACZGunScriptAPI, holder: ShooterDataHolder, stack: ItemStack,
        gunData: GunCombatData, id: String, original: Number,
    ): Number {
        val func = GunScriptHooks.find(gunData, MODIFY_CACHED_PROPERTY) ?: return original
        val gun = IGun.getIGunOrNull(stack) ?: return original
        val cache = numericCache(holder, stack, gun)
        val previous = cache.values[id]
        if (previous?.first == original) return previous.second
        // Publish the base before calling Lua so a script can read back its current input.
        cache.values[id] = original to original
        val value = GunScriptHooks.run<Number>(gunData, MODIFY_CACHED_PROPERTY, { original }) {
            val result = func.call(LuaSafeCoerce.coerce(api), LuaValue.valueOf(id), LuaSafeCoerce.coerce(original))
            if (!result.isnumber() || !result.todouble().isFinite()) original
            else if (original is Int) result.toint() else result.tofloat().takeIf(Float::isFinite) ?: original
        }
        cache.values[id] = original to value
        return value
    }

    /** 惰性复用脚本 API 上下文（等价 TACZBulletSpreadResolver 的 existingApi ?: create 模式）。 */
    fun resolveApi(
        existing: TACZGunScriptAPI?,
        shooter: net.minecraft.entity.EntityLivingBase,
        dataHolder: ShooterDataHolder,
        gunItem: net.minecraft.item.ItemStack,
    ): TACZGunScriptAPI = existing ?: TACZGunScriptAPI.create(shooter, dataHolder, gunItem)

    // ------------------------------------------------------------------
    // Kotlin 便捷重载：调用侧全部使用原生类型。这里不走 CoerceLuaToJava 的装箱类映射
    // （Kotlin 的 java.lang.Float::class.java 是原生 float.class、javaObjectType 又产生
    // 编译器无法消费的镜像类型），改用 LuaValue 原生判型取值——类型不符时回退原值，
    // 与上游 type.cast 失败走 catch 回退的语义一致。
    // ------------------------------------------------------------------

    fun modifyFloat(api: TACZGunScriptAPI, gunData: GunCombatData, id: String, original: Float): Float {
        val func = GunScriptHooks.find(gunData, id) ?: return original
        return GunScriptHooks.run(gunData, id, { original }) {
            val luaResult = func.call(
                LuaSafeCoerce.coerce(api),
                LuaValue.valueOf(id),
                LuaSafeCoerce.coerce(original),
            )
            if (luaResult.isnumber()) luaResult.tofloat() else original
        }
    }

    fun modifyInt(api: TACZGunScriptAPI, gunData: GunCombatData, id: String, original: Int): Int {
        val func = GunScriptHooks.find(gunData, id) ?: return original
        return GunScriptHooks.run(gunData, id, { original }) {
            val luaResult = func.call(
                LuaSafeCoerce.coerce(api),
                LuaValue.valueOf(id),
                LuaSafeCoerce.coerce(original),
            )
            if (luaResult.isnumber()) luaResult.toint() else original
        }
    }

    fun modifyBoolean(api: TACZGunScriptAPI, gunData: GunCombatData, id: String, original: Boolean): Boolean {
        val func = GunScriptHooks.find(gunData, id) ?: return original
        return GunScriptHooks.run(gunData, id, { original }) {
            val luaResult = func.call(
                LuaSafeCoerce.coerce(api),
                LuaValue.valueOf(id),
                LuaSafeCoerce.coerce(original),
            )
            if (luaResult.isboolean()) luaResult.toboolean() else original
        }
    }
}
