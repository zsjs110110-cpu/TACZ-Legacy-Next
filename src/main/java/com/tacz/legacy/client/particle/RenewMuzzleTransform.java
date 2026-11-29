package com.tacz.legacy.client.particle;

import org.joml.Matrix4f;

/** RENEW-only hand-to-world mapping. Does not alter the tracer depth convention. */
public final class RenewMuzzleTransform {
    private RenewMuzzleTransform() {}

    public static float worldParticleScale(float handToWorldTanRatio) {
        return Float.isFinite(handToWorldTanRatio) && handToWorldTanRatio > 1.0e-4f
                ? 1.0f / handToWorldTanRatio : 1.0f;
    }

    public static boolean usable(Matrix4f matrix) {
        if (matrix == null) return false;
        for (int col = 0; col < 4; col++) for (int row = 0; row < 4; row++)
            if (!Float.isFinite(matrix.get(col, row))) return false;
        float determinant = matrix.determinant();
        return Float.isFinite(determinant) && Math.abs(determinant) >= 1.0e-9f;
    }

    /**
     * Both matrices are actual GL modelviews from the same frame. World view maps
     * positions relative to Particle.interpPos to camera space. Hand view includes
     * the full muzzle-bone chain. Scale X/Y (including the basis), never depth.
     * Returned translation is absolute world position; local -Z is muzzle forward.
     */
    public static Matrix4f toWorld(Matrix4f worldView, Matrix4f muzzleView,
                                   double originX, double originY, double originZ,
                                   float handToWorldTanRatio) {
        if (!usable(worldView) || !usable(muzzleView)
                || !Double.isFinite(originX) || !Double.isFinite(originY) || !Double.isFinite(originZ)) return null;
        float lateral = worldParticleScale(handToWorldTanRatio);
        Matrix4f transformed = new Matrix4f(worldView).invert()
                .mul(new Matrix4f().scaling(lateral, lateral, 1.0f)).mul(muzzleView);
        transformed.m30((float) (transformed.m30() + originX));
        transformed.m31((float) (transformed.m31() + originY));
        transformed.m32((float) (transformed.m32() + originZ));
        return usable(transformed) ? transformed : null;
    }
}