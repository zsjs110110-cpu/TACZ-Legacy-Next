package com.tacz.legacy.client.model.bedrock;

import net.minecraft.util.EnumFacing;
import org.junit.Test;
import static org.junit.Assert.*;

public class BedrockPolygonAreaTest {
    private BedrockVertex v(float x, float y, float z) {
        return new BedrockVertex(x, y, z, 0, 0);
    }
    private BedrockPolygon quad(BedrockVertex... vertices) {
        return new BedrockPolygon(vertices, 0, 0, 1, 1, 16, 16, false, EnumFacing.SOUTH);
    }
    @Test public void missingFaceAllZeroHasNoArea() {
        assertFalse(quad(v(0,0,0), v(0,0,0), v(0,0,0), v(0,0,0)).hasGeometricArea());
    }
    @Test public void collinearQuadHasNoArea() {
        assertFalse(quad(v(1,2,3), v(2,4,6), v(3,6,9), v(4,8,12)).hasGeometricArea());
    }
    @Test public void ordinaryQuadHasArea() {
        assertTrue(quad(v(0,0,0), v(1,0,0), v(1,1,0), v(0,1,0)).hasGeometricArea());
    }
    @Test public void laterFanTriangleCanSupplyArea() {
        assertTrue(quad(v(0,0,0), v(1,0,0), v(2,0,0), v(0,1,0)).hasGeometricArea());
    }
    @Test public void smallestFloatEdgesStillHaveAreaInDouble() {
        float tiny = Float.MIN_VALUE;
        assertTrue(quad(v(0,0,0), v(tiny,0,0), v(tiny,tiny,0), v(0,tiny,0)).hasGeometricArea());
    }
    @Test public void nanMustReachProjectionFailure() {
        assertTrue(quad(v(0,0,0), v(0,0,0), v(0,0,0), v(Float.NaN,0,0)).hasGeometricArea());
    }
    @Test public void infinityMustReachProjectionFailure() {
        assertTrue(quad(v(0,0,0), v(0,0,0), v(0,0,0), v(0,Float.POSITIVE_INFINITY,0)).hasGeometricArea());
    }
}