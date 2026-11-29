package com.tacz.legacy.client.model.bedrock;

import net.minecraft.client.renderer.BufferBuilder;

import java.nio.FloatBuffer;

/**
 * Abstract interface for a bedrock cube that can compile its vertices
 * into a BufferBuilder in 1.12.2 rendering context.
 */
public interface BedrockCube {
    /**
     * Compile this cube's vertices into the given BufferBuilder.
     * The BufferBuilder is expected to already be in begin() state
     * with POSITION_TEX_NORMAL format.
     */
    void compile(BufferBuilder buffer);

    /**
     * Expose the pre-computed polygons so VBO baking (S4.2) can read
     * exactly the same vertices the immediate-mode compile() writes.
     */
    BedrockPolygon[] getPolygons();

    /**
     * S4.2 VBO baking: append this cube's vertices in POSITION_TEX_NORMAL
     * layout (pos 3f + uv 2f + normal 3f = 8 floats per vertex, QUADS).
     * The vertex sequence must stay byte-identical with {@link #compile(BufferBuilder)}.
     */
    default void bake(FloatBuffer sink) {
        for (BedrockPolygon polygon : getPolygons()) {
            float nx = polygon.normal.x();
            float ny = polygon.normal.y();
            float nz = polygon.normal.z();
            for (BedrockVertex vertex : polygon.vertices) {
                sink.put(vertex.pos.x() / 16.0F);
                sink.put(vertex.pos.y() / 16.0F);
                sink.put(vertex.pos.z() / 16.0F);
                sink.put(vertex.u);
                sink.put(vertex.v);
                sink.put(nx);
                sink.put(ny);
                sink.put(nz);
            }
        }
    }
}
