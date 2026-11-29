package com.tacz.legacy.client.model.functional;

import net.minecraft.util.ResourceLocation;
import javax.annotation.Nullable;

/** Canonical pack-asset keys shared by dependency planning and rendering. */
public final class RenewFlashAssets {
    public static final ResourceLocation DEFINITION = new ResourceLocation("tacz", "muzzle_flash");
    public static final ResourceLocation TEXTURE = new ResourceLocation("tacz", "textures/particle/flash_strip.png");
    private RenewFlashAssets() {}
    @Nullable public static ResourceLocation textureFor(@Nullable ResourceLocation definition) {
        return DEFINITION.equals(definition) ? TEXTURE : null;
    }
}
