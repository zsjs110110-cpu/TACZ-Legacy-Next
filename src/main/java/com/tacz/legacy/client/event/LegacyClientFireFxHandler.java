package com.tacz.legacy.client.event;

import com.tacz.legacy.api.event.GunFireEvent;
import com.tacz.legacy.client.model.functional.MuzzleFlashRender;
import net.minecraft.entity.EntityLivingBase;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;

/**
 * CL12（对齐上游 FirstPersonRenderGunEvent.onGunFire 客户端分支）：
 * 客户端侧 GunFireEvent（本机玩家 + ServerMessageGunFire 广播的远端玩家）→
 * 按实体记录第三人称开火时间戳（MuzzleFlashRender.TP_SHOOT_TIMESTAMPS），
 * 使附着在枪口骨骼上的火光对任意射手可见。
 *
 * <p>渲染端不订阅 RenderLivingEvent（1.12.2 该事件类泛型上界引用混淆 vanilla 名，
 * 源码编译不可解析）；TEISR 通过 {@link MuzzleFlashRender#findRecentShotEntity(ItemStack)}
 * 用"渲染中的栈实例 === 实体主手栈实例"引用匹配定位射手（远端实体的渲染栈即其
 * 同步 inventory 里的同一实例）。</p>
 */
@SideOnly(Side.CLIENT)
public final class LegacyClientFireFxHandler {

    public LegacyClientFireFxHandler() {
    }

    @SubscribeEvent
    public static void onGunFire(GunFireEvent event) {
        if (event.getLogicalSide() != Side.CLIENT) {
            return;
        }
        if (event.isCanceled()) {
            return;
        }
        if (event.getShooter() instanceof EntityLivingBase) {
            // CL12：任意射手（本机 F5 + 远端玩家）的第三人称开火时间戳
            MuzzleFlashRender.onEntityShoot((EntityLivingBase) event.getShooter());
        }
    }
}
