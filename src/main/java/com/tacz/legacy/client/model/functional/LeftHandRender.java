package com.tacz.legacy.client.model.functional;

import com.tacz.legacy.client.model.BedrockAnimatedModel;
import com.tacz.legacy.client.model.IFunctionalRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;

/**
 * Renders the player's left arm at the position of the "lefthand_pos" bone.
 * Port of upstream TACZ LeftHandRender, adapted for 1.12.2 GL immediate mode.
 */
public class LeftHandRender implements IFunctionalRenderer {
    private final BedrockAnimatedModel bedrockGunModel;
    @Nullable
    private ResourceLocation gunTexture;

    public LeftHandRender(BedrockAnimatedModel bedrockGunModel) {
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
            FirstPersonArmRender.render(player, true, gunTexture);
        }
    }
}
