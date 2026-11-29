package com.tacz.legacy.client.model.functional;

import com.tacz.legacy.client.model.BedrockGunModel;
import com.tacz.legacy.client.model.IFunctionalRenderer;
import com.tacz.legacy.client.model.bedrock.BedrockModel;
import com.tacz.legacy.client.resource.pojo.display.gun.RangefinderManager;
import com.tacz.legacy.client.resource.pojo.display.gun.RangefinderMath;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/**
 * Draws the impact prediction box on the `rangefinder_impact_prediction_pos` bone.
 * Port of upstream TACZ RangefinderImpactPredictionRender for 1.12.2 immediate mode.
 *
 * The bone modelview is captured during traversal and restored in the delegate pass,
 * mirroring the local TextShowRender approach (item rendering cannot rely on a
 * persistent PoseStack here).
 */
public class RangefinderImpactPredictionRender implements IFunctionalRenderer {
    private static final float MODEL_TEXT_SCALE = 2.0f / 300.0f;
    private static final float HALF_SIZE = 3.0f;
    private static final float LINE_WIDTH = 1.0f;
    private static final FloatBuffer MATRIX_BUFFER = BufferUtils.createFloatBuffer(16);
    private static final FloatBuffer PROJECTION_BUFFER = BufferUtils.createFloatBuffer(16);
    private static final IntBuffer VIEWPORT_BUFFER = BufferUtils.createIntBuffer(16);

    private final BedrockModel bedrockModel;

    public RangefinderImpactPredictionRender(BedrockModel bedrockModel) {
        this.bedrockModel = bedrockModel;
    }

    @Override
    public void render(int light) {
        if (!isFirstPerson() || !RangefinderManager.shouldRenderImpactPrediction()) {
            return;
        }
        float[] capturedMatrix = new float[16];
        MATRIX_BUFFER.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MATRIX_BUFFER);
        MATRIX_BUFFER.get(capturedMatrix);

        bedrockModel.delegateRender(delegateLight -> draw(capturedMatrix));
    }

    private void draw(float[] capturedMatrix) {
        if (!RangefinderManager.shouldRenderImpactPrediction()) {
            return;
        }
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        boolean previousTextureEnabled = GL11.glGetBoolean(GL11.GL_TEXTURE_2D);
        boolean previousAlphaTest = GL11.glGetBoolean(GL11.GL_ALPHA_TEST);
        boolean previousDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        float previousBrightnessX = OpenGlHelper.lastBrightnessX;
        float previousBrightnessY = OpenGlHelper.lastBrightnessY;

        GlStateManager.pushMatrix();
        try {
            MATRIX_BUFFER.clear();
            MATRIX_BUFFER.put(capturedMatrix);
            MATRIX_BUFFER.flip();
            GL11.glLoadMatrix(MATRIX_BUFFER);

            GlStateManager.rotate(180.0f, 0.0f, 0.0f, 1.0f);
            GlStateManager.scale(MODEL_TEXT_SCALE, -MODEL_TEXT_SCALE, -MODEL_TEXT_SCALE);

            float yOffset = resolveYOffset(RangefinderManager.getImpactProjectionY());
            float scale = RangefinderManager.getImpactPredictionScale();
            drawBox(yOffset, scale, RangefinderManager.getImpactPredictionColor());

            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0f, 240.0f);
        } finally {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, previousBrightnessX, previousBrightnessY);
            GlStateManager.bindTexture(previousTexture);
            if (previousTextureEnabled) {
                GlStateManager.enableTexture2D();
            } else {
                GlStateManager.disableTexture2D();
            }
            if (previousAlphaTest) {
                GlStateManager.enableAlpha();
            } else {
                GlStateManager.disableAlpha();
            }
            GlStateManager.depthMask(previousDepthMask);
            GlStateManager.tryBlendFuncSeparate(
                    GlStateManager.SourceFactor.SRC_ALPHA,
                    GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ONE,
                    GlStateManager.DestFactor.ZERO
            );
            GlStateManager.enableCull();
            GlStateManager.enableLighting();
            GL11.glPolygonOffset(0.0F, 0.0F);
            GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
            GlStateManager.popMatrix();
        }
    }

    private static void drawBox(float yOffset, float scale, int color) {
        int alpha = (color >>> 24) & 0xFF;
        int red = (color >>> 16) & 0xFF;
        int green = (color >>> 8) & 0xFF;
        int blue = color & 0xFF;

        float halfSize = HALF_SIZE * scale;
        float left = -halfSize;
        float right = halfSize;
        float top = yOffset - halfSize;
        float bottom = yOffset + halfSize;

        GlStateManager.disableLighting();
        GlStateManager.disableCull();
        GlStateManager.disableAlpha();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE,
                GlStateManager.SourceFactor.ONE,
                GlStateManager.DestFactor.ZERO
        );
        GlStateManager.depthMask(true);
        GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
        GL11.glPolygonOffset(-1.0F, -1.0F);

        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.getBuffer();
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        quad(buffer, left, top, right, top + LINE_WIDTH, red, green, blue, alpha);
        quad(buffer, left, bottom - LINE_WIDTH, right, bottom, red, green, blue, alpha);
        quad(buffer, left, top, left + LINE_WIDTH, bottom, red, green, blue, alpha);
        quad(buffer, right - LINE_WIDTH, top, right, bottom, red, green, blue, alpha);
        tessellator.draw();
    }

    private static void quad(BufferBuilder buffer, float minX, float minY, float maxX, float maxY,
                             int red, int green, int blue, int alpha) {
        buffer.pos(minX, minY, 0.0).color(red, green, blue, alpha).endVertex();
        buffer.pos(minX, maxY, 0.0).color(red, green, blue, alpha).endVertex();
        buffer.pos(maxX, maxY, 0.0).color(red, green, blue, alpha).endVertex();
        buffer.pos(maxX, minY, 0.0).color(red, green, blue, alpha).endVertex();
    }

    private static float resolveYOffset(float ndcY) {
        MATRIX_BUFFER.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MATRIX_BUFFER);
        MATRIX_BUFFER.rewind();
        Matrix4f modelView = new Matrix4f().set(MATRIX_BUFFER);

        PROJECTION_BUFFER.clear();
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, PROJECTION_BUFFER);
        PROJECTION_BUFFER.rewind();
        Matrix4f projection = new Matrix4f().set(PROJECTION_BUFFER);

        VIEWPORT_BUFFER.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, VIEWPORT_BUFFER);
        VIEWPORT_BUFFER.rewind();
        int viewportY = VIEWPORT_BUFFER.get(1);
        int viewportHeight = VIEWPORT_BUFFER.get(3);

        float originPx = projectY(modelView, projection, viewportY, viewportHeight, 0.0f);
        float unitPx = projectY(modelView, projection, viewportY, viewportHeight, 1.0f);
        float targetPx = RangefinderMath.viewportY(ndcY, viewportY, viewportHeight);
        return RangefinderMath.calibratedLocalY(originPx, unitPx, targetPx, ndcY);
    }

    private static float projectY(Matrix4f modelView, Matrix4f projection,
                                  int viewportY, int viewportHeight, float localY) {
        Vector4f point = new Vector4f(0.0f, localY, 0.0f, 1.0f);
        modelView.transform(point);
        projection.transform(point);
        if (Math.abs(point.w) <= 1.0E-6f) {
            return Float.NaN;
        }
        float ndcY = point.y / point.w;
        return RangefinderMath.viewportY(ndcY, viewportY, viewportHeight);
    }

    private boolean isFirstPerson() {
        if (bedrockModel instanceof BedrockGunModel) {
            return ((BedrockGunModel) bedrockModel).isFirstPersonHand();
        }
        return BeamRenderer.getRenderContext().isFirstPerson();
    }
}
