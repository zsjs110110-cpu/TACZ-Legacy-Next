package com.tacz.legacy.api.event

import com.tacz.legacy.api.modifier.Modifier
import net.minecraft.item.ItemStack
import net.minecraftforge.fml.common.eventhandler.Event

/**
 * B1 / A01：配件战斗属性收集完成时触发的事件
 * （上游 api/event/common/AttachmentPropertyEvent.java 等价——公开 API 生态位）。
 *
 * 上游在配件属性**缓存构建时**（换枪/换配件）post 本事件，其他模组可以捕获并追加
 * 自定义的配件属性修改值。本侧无缓存架构（每次发射实时收集），等效接入点是
 * [com.tacz.legacy.common.resource.TACZGunPropertyResolver.collectAttachmentModifiers]
 * 收集完成之后、消费之前——其他模组可以通过 [armorIgnore]/[headShot]/[pierce]/
 * [knockback]/[damage]/[ammoSpeed]/[effectiveRange] 各可变列表直接增删 Modifier。
 *
 * 上游对照：AttachmentPropertyManager.postChangeEvent（1.2.0 L51-73）。
 */
public class AttachmentPropertyEvent(
    /** 触发收集的枪械物品。 */
    public val gunItem: ItemStack,
    /** armor_ignore 属性的 modifier 列表（可变，可直接增删）。 */
    public val armorIgnore: MutableList<Modifier>,
    /** head_shot 属性的 modifier 列表（可变）。 */
    public val headShot: MutableList<Modifier>,
    /** pierce 属性的 modifier 列表（可变）。 */
    public val pierce: MutableList<Modifier>,
    /** knockback 属性的 modifier 列表（可变）。 */
    public val knockback: MutableList<Modifier>,
    /** damage 属性的 modifier 列表（可变）。 */
    public val damage: MutableList<Modifier>,
    /** ammo_speed 属性的 modifier 列表（可变）。 */
    public val ammoSpeed: MutableList<Modifier>,
    /** effective_range 属性的 modifier 列表（可变）。 */
    public val effectiveRange: MutableList<Modifier>,
) : Event()
