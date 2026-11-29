package com.tacz.legacy.client.model.functional

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Paths

/** Pure policy and source-order checks, not a substitute for GL/dynamic visual acceptance. */
class ScopeGunStencilTest {
    @Test fun onlyNormalFirstPersonMagnifiedScopeIsEligible() {
        assertTrue(ScopeGunStencil.eligible(true, true, true, false, false))
        assertFalse(ScopeGunStencil.eligible(false, true, true, false, false))
        assertFalse(ScopeGunStencil.eligible(true, false, true, false, false))
        assertFalse(ScopeGunStencil.eligible(true, true, false, false, false))
        assertFalse(ScopeGunStencil.eligible(true, true, true, true, false))
        assertFalse(ScopeGunStencil.eligible(true, true, true, false, true))
    }
    @Test fun clipRequiresCompletedApertureEightBitsAndSameTarget() {
        val proof = ScopeGunStencil()
        try {
            assertFalse(proof.canClip(8, true))
            ScopeGunStencil.written(1, 1)
            assertTrue(proof.canClip(8, true))
            assertFalse(proof.canClip(0, true))
            assertFalse(proof.canClip(4, true))
            assertFalse(proof.canClip(8, false))
            ScopeGunStencil.invalidate()
            assertFalse(proof.canClip(8, true))
            for (count in listOf(0, 128, 256)) {
                ScopeGunStencil.written(count, 1)
                assertFalse(proof.canClip(8, true))
            }
            ScopeGunStencil.written(1, 0)
            assertFalse(proof.canClip(8, true))
        } finally { proof.close() }
    }
    @Test fun nestedPassAndCloseCannotReuseStaleProof() {
        val outer = ScopeGunStencil()
        try {
            ScopeGunStencil.written(1, 1)
            val inner = ScopeGunStencil()
            try {
                assertFalse(inner.canClip(8, true))
                ScopeGunStencil.invalidate()
            } finally { inner.close() }
            assertTrue(outer.canClip(8, true))
            ScopeGunStencil.invalidate()
            assertFalse(outer.canClip(8, true))
        } finally { outer.close() }
        val next = ScopeGunStencil()
        try { assertFalse(next.canClip(8, true)) } finally { next.close() }
    }
    private fun source(name: String) = String(Files.readAllBytes(Paths.get("src/main/java/com/tacz/legacy/client/model/$name.java")), Charsets.UTF_8)
    @Test fun prepassPrecedesGunAndOnlyScopeNormalDelegateIsSuppressed() {
        val gun = source("BedrockGunModel")
        val pass = gun.substringAfter("private void renderScopeBeforeGun").substringBefore("public void renderBloom")
        assertTrue(pass.indexOf("AttachmentRender.renderAttachment") < pass.indexOf("GL11.glStencilFunc(GL11.GL_GREATER, 127"))
        assertTrue(pass.contains("proof.canClip"))
        assertTrue(pass.contains("scopePreRendered = previousPreRendered"))
        assertTrue(pass.contains("clearStencilSafely()"))
        assertTrue(pass.contains("GL11.glPopAttrib()"))
        val attachment = source("functional/AttachmentRender")
        val normal = attachment.substringAfter("public void render(int light)").substringBefore("public void renderBloom(int light)")
        assertTrue(normal.contains("type == AttachmentType.SCOPE && bedrockGunModel.isScopePreRendered()"))
        assertTrue(normal.contains("bedrockGunModel.delegateRender"))
        assertFalse(attachment.substringAfter("public void renderBloom(int light)").contains("isScopePreRendered"))
        assertFalse(pass.contains("delegateRenderers.clear"))
    }
    @Test fun screenDepthMaskRestoresTheViewportDepthRange() {
        val mask = source("functional/ScopeGunDepthMask").substringAfter("private void drawFan(")
        assertTrue(mask.indexOf("GL11.GL_VIEWPORT_BIT") in 0 until mask.indexOf("GL11.glDepthRange"))
        assertTrue(mask.substringAfter("finally {").contains("GL11.glPopAttrib()"))
    }
    @Test fun stockVignettePartsRenderAfterStampAndUnmarkedPacksDrawDivisionWhenAligned() {
        val attachment = source("BedrockAttachmentModel")
        val fallback = attachment.substringAfter("private void renderScopeNoStencil()")
            .substringBefore("private boolean renderDivisionForFallback")
        assertTrue(fallback.contains("aperture != null && !fallbackApertureMaskPaths.isEmpty()"))
        assertTrue(fallback.indexOf("renderDivisionForFallback(separateMasks)") in 0 until fallback.indexOf("aperture.stamp()"))
        assertTrue(fallback.indexOf("aperture.stamp()") in 0 until fallback.indexOf("renderFallbackApertureMasks(progress)"))
        assertTrue(fallback.contains("if (deferOpticalLayer || !renderDivisionForFallback(separateMasks))"))
        assertTrue(fallback.contains("aperture == null || deferOpticalLayer ? null : aperture.stamp()"))
        assertTrue(fallback.contains("if (!separateMasks && !deferOpticalLayer) renderDivisionCornerMask()"))
        assertTrue(attachment.contains("if (!separateMasks) return renderDivisionNoStencil()"))
    }
    @Test fun maskCreationCannotCaptureItsOwnBlackTextureAsPreviousBinding() {
        val attachment = source("BedrockAttachmentModel")
        val ocular = attachment.substringAfter("private void renderOcularAndDivision(").substringBefore("private Vector3f getBedrockPartCenter")
        assertTrue(ocular.indexOf("int texBeforeDisc") < ocular.indexOf("ensureScopeMaskTexture()"))
        assertTrue(ocular.contains("finally {"))
        assertTrue(ocular.contains("GlStateManager.setActiveTexture(activeBeforeDisc)"))
        val factory = attachment.substringAfter("private static ResourceLocation ensureScopeMaskTexture()").substringBefore("private static float[] divisionLensBounds")
        assertTrue(factory.contains("finally {"))
        assertTrue(factory.indexOf("int savedTexture") < factory.indexOf("new net.minecraft.client.renderer.texture.DynamicTexture"))
        assertTrue(factory.contains("GlStateManager.bindTexture(savedTexture)"))
    }
}
