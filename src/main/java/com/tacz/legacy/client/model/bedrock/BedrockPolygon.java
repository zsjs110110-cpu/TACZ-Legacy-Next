package com.tacz.legacy.client.model.bedrock;

import net.minecraft.util.EnumFacing;
import org.joml.Vector3f;

public class BedrockPolygon {
    public final BedrockVertex[] vertices;
    public final Vector3f normal;

    public BedrockPolygon(BedrockVertex[] vertices, float u1, float v1, float u2, float v2,
                          float texWidth, float texHeight, boolean mirror, EnumFacing direction) {
        this.vertices = vertices;
        float f = 0.0F / texWidth;
        float f1 = 0.0F / texHeight;
        vertices[0] = vertices[0].remap(u2 / texWidth - f, v1 / texHeight + f1);
        vertices[1] = vertices[1].remap(u1 / texWidth + f, v1 / texHeight + f1);
        vertices[2] = vertices[2].remap(u1 / texWidth + f, v2 / texHeight - f1);
        vertices[3] = vertices[3].remap(u2 / texWidth - f, v2 / texHeight - f1);
        if (mirror) {
            int i = vertices.length;
            for (int j = 0; j < i / 2; ++j) {
                BedrockVertex bedrockVertex = vertices[j];
                vertices[j] = vertices[i - 1 - j];
                vertices[i - 1 - j] = bedrockVertex;
            }
        }
        this.normal = directionNormal(direction);
        if (mirror) {
            this.normal.mul(-1.0F, 1.0F, 1.0F);
        }
    }

    /** True for any nonzero triangle-fan area. Invalid coordinates must reach
     * the caller's fail-closed projection checks, not be hidden as empty geometry. */
    public boolean hasGeometricArea() {
        for (BedrockVertex vertex : vertices) {
            if (!Float.isFinite(vertex.pos.x()) || !Float.isFinite(vertex.pos.y())
                    || !Float.isFinite(vertex.pos.z())) return true;
        }
        if (vertices.length < 3) return false;
        Vector3f origin = vertices[0].pos;
        for (int i = 1; i + 1 < vertices.length; i++) {
            Vector3f a = vertices[i].pos;
            Vector3f b = vertices[i + 1].pos;
            double ax = (double) a.x() - origin.x();
            double ay = (double) a.y() - origin.y();
            double az = (double) a.z() - origin.z();
            double bx = (double) b.x() - origin.x();
            double by = (double) b.y() - origin.y();
            double bz = (double) b.z() - origin.z();
            if (ay * bz - az * by != 0.0 || az * bx - ax * bz != 0.0
                    || ax * by - ay * bx != 0.0) return true;
        }
        return false;
    }
    private static Vector3f directionNormal(EnumFacing facing) {
        switch (facing) {
            case DOWN:  return new Vector3f(0, -1, 0);
            case UP:    return new Vector3f(0, 1, 0);
            case NORTH: return new Vector3f(0, 0, -1);
            case SOUTH: return new Vector3f(0, 0, 1);
            case WEST:  return new Vector3f(-1, 0, 0);
            case EAST:  return new Vector3f(1, 0, 0);
            default:    return new Vector3f(0, 1, 0);
        }
    }
}
