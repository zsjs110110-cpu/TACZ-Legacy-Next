package com.tacz.legacy.client.model.functional;

import com.tacz.legacy.client.model.BedrockAnimatedModel;
import com.tacz.legacy.client.model.IFunctionalRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;

/**
 * Renders the player's right arm at the position of the "righthand_pos" bone.
 * Port of upstream TACZ RightHandRender, adapted for 1.12.2 GL immediate mode.
 */
public class RightHandRender implements IFunctionalRenderer {
    private final BedrockAnimatedModel bedrockGunModel;
    @Nullable
    private ResourceLocation gunTexture;

    public RightHandRender(BedrockAnimatedModel bedrockGunModel) {
        this.bedrockGunModel = bedrockGunModel;
    }

    public void setGunTexture(@Nullable ResourceLocation gunTexture) {
        this.gunTexture = gunTexture;
    }

    @Override
    public void render(int light) {
        if (!BeamRenderer.getRenderContext().isFirstPerson() || !bedrockGunModel.getRenderHand()) {
            return;
        }
        AbstractClientPlayer player = Minecraft.getMinecraft().player;
        if (player != null) {
            FirstPersonArmRender.render(player, false, gunTexture);
        }
    }
}
