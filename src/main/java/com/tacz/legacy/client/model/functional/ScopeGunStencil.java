package com.tacz.legacy.client.model.functional;

/** Same-call proof of a completed magnified-scope aperture. Never reused by bloom/another FBO. */
public final class ScopeGunStencil implements AutoCloseable {
    private static final ThreadLocal<ScopeGunStencil> CURRENT = new ThreadLocal<>();
    private final ScopeGunStencil previous;
    private boolean aperture;
    public ScopeGunStencil() { previous = CURRENT.get(); CURRENT.set(this); }
    public static boolean eligible(boolean firstPerson, boolean scope, boolean path, boolean shadow, boolean bloom) {
        return firstPerson && scope && path && !shadow && !bloom;
    }
    /** Every optic clear invalidates an earlier adapter/variant aperture. */
    public static void invalidate() { ScopeGunStencil s = CURRENT.get(); if (s != null) s.aperture = false; }
    public static void written(int ocularCount, int fanCount) {
        ScopeGunStencil s = CURRENT.get();
        if (s != null) s.aperture = ocularCount > 0 && ocularCount < 128 && fanCount > 0;
    }
    public boolean canClip(int stencilBits, boolean sameFramebuffer) {
        return aperture && stencilBits >= 8 && sameFramebuffer;
    }
    @Override public void close() { if (previous == null) CURRENT.remove(); else CURRENT.set(previous); }
}
