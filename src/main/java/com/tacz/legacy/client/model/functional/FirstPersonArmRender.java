package com.tacz.legacy.client.model.functional;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.player.EnumPlayerModelParts;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;

final class FirstPersonArmRender {
    private static final float PIXEL = 1.0f / 16.0f;
    private static final float SHOULDER_OVERHANG = 2.0f;
    private static final ModelPlayer STANDARD_MODEL = new ModelPlayer(0.0f, false);
    private static final ModelPlayer SLIM_MODEL = new ModelPlayer(0.0f, true);

    private FirstPersonArmRender() {
    }

    static void render(AbstractClientPlayer player, boolean left, @Nullable ResourceLocation gunTexture) {
        ModelPlayer model = "slim".equals(player.getSkinType()) ? SLIM_MODEL : STANDARD_MODEL;
        ModelRenderer arm = left ? model.bipedLeftArm : model.bipedRightArm;
        ModelRenderer sleeve = left ? model.bipedLeftArmwear : model.bipedRightArmwear;
        EnumPlayerModelParts sleevePart = left ? EnumPlayerModelParts.LEFT_SLEEVE : EnumPlayerModelParts.RIGHT_SLEEVE;
        Minecraft mc = Minecraft.getMinecraft();
        mc.getTextureManager().bindTexture(player.getLocationSkin());
        GlStateManager.color(1.0f, 1.0f, 1.0f);
        GlStateManager.pushMatrix();
        try {
            // Match the model's twelve-pixel arm span, with the end of the hand on the grip side.
            GlStateManager.translate(0.0f, (arm.rotationPointY - SHOULDER_OVERHANG) * PIXEL, 0.0f);
            GlStateManager.rotate(180.0f, 0.0f, 0.0f, 1.0f);
            arm.render(PIXEL);
            if (player.isWearing(sleevePart)) {
                ModelPlayer.copyModelAngles(arm, sleeve);
                sleeve.render(PIXEL);
            }
        } finally {
            GlStateManager.popMatrix();
            if (gunTexture != null) {
                mc.getTextureManager().bindTexture(gunTexture);
            }
        }
    }
}
