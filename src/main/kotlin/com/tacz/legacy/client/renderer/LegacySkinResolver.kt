package com.tacz.legacy.client.renderer

import com.mojang.authlib.GameProfile
import com.mojang.authlib.minecraft.MinecraftProfileTexture
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.DefaultPlayerSkin
import net.minecraft.client.resources.SkinManager
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import java.util.concurrent.ConcurrentHashMap

/**
 * 按玩家名解析皮肤（target 命名靶子 / 靶车头颅）。
 *
 * 1.12.2 没有 1.20 的 UUIDUtil+DefaultPlayerSkin 组合，这里：
 * - 先用离线 UUID 的默认皮肤占位，保证首帧可见；
 * - 异步 loadProfileTextures 成功后替换为真实皮肤。
 * 解析失败保持默认皮肤（降级），不阻塞渲染线程。
 */
@SideOnly(Side.CLIENT)
internal object LegacySkinResolver {
    private val cache = ConcurrentHashMap<String, ResourceLocation>()

    internal fun resolve(name: String): ResourceLocation {
        cache[name]?.let { return it }
        val fallback = DefaultPlayerSkin.getDefaultSkin(EntityPlayer.getOfflineUUID(name))
        cache[name] = fallback
        val profile = GameProfile(null as java.util.UUID?, name)
        Minecraft.getMinecraft().skinManager.loadProfileTextures(
            profile,
            object : SkinManager.SkinAvailableCallback {
                override fun skinAvailable(
                    type: MinecraftProfileTexture.Type?,
                    location: ResourceLocation?,
                    texture: MinecraftProfileTexture?,
                ) {
                    if (type == MinecraftProfileTexture.Type.SKIN && location != null) {
                        cache[name] = location
                    }
                }
            },
            false,
        )
        return fallback
    }
}
