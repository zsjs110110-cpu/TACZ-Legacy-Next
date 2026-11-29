package com.tacz.legacy.client.resource.gltf;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * Minimal glTF 2.0 animation parser for Blockbench-exported gun animation
 * assets. It decodes inline/sidecar buffers, accessor float data, and converts
 * animation channels into the reduced runtime structure used by Legacy.
 */
public final class GltfAnimationParser {
    private static final int GL_FLOAT = 5126;

    private GltfAnimationParser() {
    }

    public interface ExternalBufferResolver {
        @Nullable byte[] resolve(String uri) throws IOException;
    }

    public static GltfAnimationData parse(String json, @Nullable ExternalBufferResolver resolver) {
        JsonObject root = new JsonParser().parse(json).getAsJsonObject();
        JsonArray nodesArray = getArray(root, "nodes");
        JsonArray buffersArray = getArray(root, "buffers");
        JsonArray bufferViewsArray = getArray(root, "bufferViews");
        JsonArray accessorsArray = getArray(root, "accessors");
        JsonArray animationsArray = getArray(root, "animations");

        List<String> nodeNames = new ArrayList<>(nodesArray.size());
        List<float[]> nodeTranslations = new ArrayList<>(nodesArray.size());
        List<float[]> nodeRotations = new ArrayList<>(nodesArray.size());
        List<float[]> nodeScales = new ArrayList<>(nodesArray.size());
        for (int i = 0; i < nodesArray.size(); i++) {
            JsonObject node = nodesArray.get(i).getAsJsonObject();
            nodeNames.add(optionalString(node, "name", "node_" + i));
            nodeTranslations.add(readFloatArray(node.getAsJsonArray("translation"), 3, new float[]{0f, 0f, 0f}));
            nodeRotations.add(readFloatArray(node.getAsJsonArray("rotation"), 4, new float[]{0f, 0f, 0f, 1f}));
            nodeScales.add(readFloatArray(node.getAsJsonArray("scale"), 3, new float[]{1f, 1f, 1f}));
        }

        List<byte[]> buffers = new ArrayList<>(buffersArray.size());
        for (JsonElement element : buffersArray) {
            buffers.add(decodeBuffer(element.getAsJsonObject(), resolver));
        }

        List<GltfAnimationData.Animation> animations = new ArrayList<>(animationsArray.size());
        for (JsonElement element : animationsArray) {
            JsonObject animationObject = element.getAsJsonObject();
            JsonArray samplersArray = getArray(animationObject, "samplers");
            JsonArray channelsArray = getArray(animationObject, "channels");
            List<SamplerData> samplers = new ArrayList<>(samplersArray.size());
            for (JsonElement samplerElement : samplersArray) {
                JsonObject samplerObject = samplerElement.getAsJsonObject();
                float[] input = readAccessorFloats(accessorsArray, bufferViewsArray, buffers, samplerObject.get("input").getAsInt());
                float[] output = readAccessorFloats(accessorsArray, bufferViewsArray, buffers, samplerObject.get("output").getAsInt());
                if (input.length == 0) {
                    throw new IllegalArgumentException("glTF animation sampler has no keyframes");
                }
                if (output.length % input.length != 0) {
                    throw new IllegalArgumentException("glTF animation sampler output/value count mismatch");
                }
                samplers.add(new SamplerData(input, output, mapInterpolation(optionalString(samplerObject, "interpolation", "LINEAR"))));
            }

            List<GltfAnimationData.Channel> channels = new ArrayList<>(channelsArray.size());
            for (JsonElement channelElement : channelsArray) {
                JsonObject channelObject = channelElement.getAsJsonObject();
                JsonObject targetObject = channelObject.getAsJsonObject("target");
                if (targetObject == null) {
                    continue;
                }
                int samplerIndex = channelObject.get("sampler").getAsInt();
                if (samplerIndex < 0 || samplerIndex >= samplers.size()) {
                    continue;
                }
                SamplerData sampler = samplers.get(samplerIndex);
                int nodeIndex = targetObject.get("node").getAsInt();
                if (nodeIndex < 0 || nodeIndex >= nodeNames.size()) {
                    continue;
                }
                String pathName = optionalString(targetObject, "path", "");
                GltfAnimationData.Path path;
                try {
                    path = GltfAnimationData.Path.valueOf(pathName.toUpperCase(Locale.ENGLISH));
                } catch (IllegalArgumentException ignored) {
                    continue;
                }
                int valueSize = sampler.output.length / sampler.input.length;
                float[][] values = new float[sampler.input.length][valueSize];
                for (int i = 0; i < sampler.input.length; i++) {
                    System.arraycopy(sampler.output, i * valueSize, values[i], 0, valueSize);
                }
                float[] keyframeTimes = new float[sampler.input.length];
                System.arraycopy(sampler.input, 0, keyframeTimes, 0, sampler.input.length);
                float[] defaultValue;
                switch (path) {
                    case TRANSLATION:
                        defaultValue = nodeTranslations.get(nodeIndex);
                        break;
                    case ROTATION:
                        defaultValue = nodeRotations.get(nodeIndex);
                        break;
                    case SCALE:
                        defaultValue = nodeScales.get(nodeIndex);
                        break;
                    default:
                        defaultValue = new float[0];
                        break;
                }
                channels.add(new GltfAnimationData.Channel(nodeNames.get(nodeIndex), path, sampler.interpolation, keyframeTimes, values, defaultValue));
            }

            String name = optionalString(animationObject, "name", "animation_" + animations.size());
            animations.add(new GltfAnimationData.Animation(name, channels));
        }
        return new GltfAnimationData(animations);
    }

    private static byte[] decodeBuffer(JsonObject bufferObject, @Nullable ExternalBufferResolver resolver) {
        String uri = optionalString(bufferObject, "uri", "");
        if (uri.startsWith("data:")) {
            int commaIndex = uri.indexOf(',');
            if (commaIndex < 0) {
                throw new IllegalArgumentException("Invalid data URI in glTF buffer");
            }
            String metadata = uri.substring(0, commaIndex);
            String payload = uri.substring(commaIndex + 1);
            if (metadata.contains(";base64")) {
                return Base64.getDecoder().decode(payload);
            }
            return payload.getBytes(StandardCharsets.UTF_8);
        }
        if (resolver != null) {
            try {
                byte[] resolved = resolver.resolve(uri);
                if (resolved != null) {
                    return resolved;
                }
            } catch (IOException e) {
                throw new IllegalArgumentException("Failed to resolve glTF buffer URI: " + uri, e);
            }
        }
        throw new IllegalArgumentException("Unsupported glTF buffer URI: " + uri);
    }

    private static float[] readAccessorFloats(JsonArray accessorsArray, JsonArray bufferViewsArray, List<byte[]> buffers, int accessorIndex) {
        JsonObject accessorObject = accessorsArray.get(accessorIndex).getAsJsonObject();
        int componentType = accessorObject.get("componentType").getAsInt();
        if (componentType != GL_FLOAT) {
            throw new IllegalArgumentException("Unsupported glTF animation component type: " + componentType);
        }
        int count = accessorObject.get("count").getAsInt();
        if (count < 0) {
            throw new IllegalArgumentException("glTF accessor count must be >= 0");
        }
        int componentCount = componentCount(optionalString(accessorObject, "type", "SCALAR"));
        float[] result;
        if (!accessorObject.has("bufferView")) {
            result = new float[count * componentCount];
        } else {
            result = readViewFloats(
                    bufferViewsArray,
                    buffers,
                    accessorObject.get("bufferView").getAsInt(),
                    optionalInt(accessorObject, "byteOffset", 0),
                    count,
                    componentCount);
        }
        // GLTF-01：sparse 覆盖（上游 AccessorSparseUtils 等价）——先 dense/零基底，再按索引替换。
        JsonElement sparseElement = accessorObject.get("sparse");
        if (sparseElement != null && sparseElement.isJsonObject()) {
            applySparse(sparseElement.getAsJsonObject(), bufferViewsArray, buffers, result, count, componentCount);
        }
        return result;
    }

    /** 按 bufferView + accessor byteOffset 读 count 个 float 分量，并做 GLTF-02 边界校验。 */
    private static float[] readViewFloats(JsonArray bufferViewsArray, List<byte[]> buffers,
                                          int viewIndex, int accessorOffset, int count, int componentCount) {
        if (viewIndex < 0 || viewIndex >= bufferViewsArray.size()) {
            throw new IllegalArgumentException("glTF accessor references missing bufferView: " + viewIndex);
        }
        JsonObject bufferViewObject = bufferViewsArray.get(viewIndex).getAsJsonObject();
        int bufferIndex = bufferViewObject.get("buffer").getAsInt();
        if (bufferIndex < 0 || bufferIndex >= buffers.size()) {
            throw new IllegalArgumentException("glTF bufferView references missing buffer: " + bufferIndex);
        }
        byte[] buffer = buffers.get(bufferIndex);
        int bufferViewOffset = optionalInt(bufferViewObject, "byteOffset", 0);
        int elementSize = componentCount * 4;
        int stride = optionalInt(bufferViewObject, "byteStride", elementSize);
        if (stride < elementSize) {
            stride = elementSize;
        }
        if (accessorOffset < 0) {
            throw new IllegalArgumentException("glTF accessor byteOffset must be >= 0");
        }
        long lastEnd = (long) bufferViewOffset + accessorOffset + (long) (count - 1) * stride + elementSize;
        if (count > 0) {
            requireRange(bufferViewOffset + accessorOffset, 0, buffer.length, "glTF bufferView accessor range");
            if (lastEnd > buffer.length) {
                throw new IllegalArgumentException("glTF accessor reads past buffer end");
            }
            if (bufferViewObject.has("byteLength")) {
                int viewLength = bufferViewObject.get("byteLength").getAsInt();
                if (accessorOffset < 0 || (long) accessorOffset + (long) (count - 1) * stride + elementSize > viewLength) {
                    throw new IllegalArgumentException("glTF accessor reads past bufferView byteLength");
                }
            }
        }
        ByteBuffer byteBuffer = ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN);
        float[] result = new float[count * componentCount];
        for (int elementIndex = 0; elementIndex < count; elementIndex++) {
            int elementBase = bufferViewOffset + accessorOffset + elementIndex * stride;
            for (int componentIndex = 0; componentIndex < componentCount; componentIndex++) {
                result[elementIndex * componentCount + componentIndex] = byteBuffer.getFloat(elementBase + componentIndex * 4);
            }
        }
        return result;
    }

    private static void applySparse(JsonObject sparse, JsonArray bufferViewsArray, List<byte[]> buffers,
                                    float[] result, int count, int componentCount) {
        int sparseCount = optionalInt(sparse, "count", 0);
        if (sparseCount < 0 || sparseCount > count) {
            throw new IllegalArgumentException("glTF sparse count out of range");
        }
        if (sparseCount == 0) {
            return;
        }
        JsonElement indicesElement = sparse.get("indices");
        JsonElement valuesElement = sparse.get("values");
        if (indicesElement == null || !indicesElement.isJsonObject()
                || valuesElement == null || !valuesElement.isJsonObject()) {
            throw new IllegalArgumentException("glTF sparse accessor missing indices/values");
        }
        JsonObject indicesObject = indicesElement.getAsJsonObject();
        JsonObject valuesObject = valuesElement.getAsJsonObject();
        int indicesType = indicesObject.get("componentType").getAsInt();
        int indexSize;
        switch (indicesType) {
            case 5121: // UNSIGNED_BYTE
                indexSize = 1;
                break;
            case 5123: // UNSIGNED_SHORT
                indexSize = 2;
                break;
            case 5125: // UNSIGNED_INT
                indexSize = 4;
                break;
            default:
                throw new IllegalArgumentException("Unsupported glTF sparse index component type: " + indicesType);
        }
        int indicesView = indicesObject.get("bufferView").getAsInt();
        int indicesOffset = optionalInt(indicesObject, "byteOffset", 0);
        int valuesView = valuesObject.get("bufferView").getAsInt();
        int valuesOffset = optionalInt(valuesObject, "byteOffset", 0);
        long[] indices = readSparseIndices(bufferViewsArray, buffers, indicesView, indicesOffset, sparseCount, indexSize);
        float[] sparseValues = readViewFloats(bufferViewsArray, buffers, valuesView, valuesOffset, sparseCount, componentCount);
        for (int i = 0; i < sparseCount; i++) {
            long index = indices[i];
            if (index < 0 || index >= count) {
                throw new IllegalArgumentException("glTF sparse index out of range: " + index);
            }
            System.arraycopy(sparseValues, i * componentCount, result, (int) index * componentCount, componentCount);
        }
    }

    private static long[] readSparseIndices(JsonArray bufferViewsArray, List<byte[]> buffers,
                                            int viewIndex, int offset, int count, int indexSize) {
        if (viewIndex < 0 || viewIndex >= bufferViewsArray.size()) {
            throw new IllegalArgumentException("glTF sparse data references missing bufferView: " + viewIndex);
        }
        JsonObject view = bufferViewsArray.get(viewIndex).getAsJsonObject();
        int bufferIndex = view.get("buffer").getAsInt();
        if (bufferIndex < 0 || bufferIndex >= buffers.size()) {
            throw new IllegalArgumentException("glTF sparse bufferView references missing buffer: " + bufferIndex);
        }
        byte[] buffer = buffers.get(bufferIndex);
        int viewOffset = optionalInt(view, "byteOffset", 0);
        if (offset < 0) {
            throw new IllegalArgumentException("glTF sparse byteOffset must be >= 0");
        }
        int length = count * indexSize;
        requireRange(viewOffset + offset, length, buffer.length, "glTF sparse index range");
        if (view.has("byteLength")) {
            int viewLength = view.get("byteLength").getAsInt();
            if (offset + length > viewLength) {
                throw new IllegalArgumentException("glTF sparse indices read past bufferView byteLength");
            }
        }
        ByteBuffer bytes = ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN);
        long[] indices = new long[count];
        int base = viewOffset + offset;
        for (int i = 0; i < count; i++) {
            int elementBase = base + i * indexSize;
            switch (indexSize) {
                case 1:
                    indices[i] = bytes.get(elementBase) & 0xFFL;
                    break;
                case 2:
                    indices[i] = bytes.getShort(elementBase) & 0xFFFFL;
                    break;
                default:
                    indices[i] = bytes.getInt(elementBase) & 0xFFFFFFFFL;
                    break;
            }
        }
        return indices;
    }

    private static void requireRange(int start, int length, int limit, String what) {
        if (start < 0 || length < 0 || (long) start + length > limit) {
            throw new IllegalArgumentException(what + " out of bounds");
        }
    }

    private static JsonArray getArray(JsonObject object, String key) {
        JsonArray array = object.getAsJsonArray(key);
        return array == null ? new JsonArray() : array;
    }

    private static String optionalString(JsonObject object, String key, String fallback) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsString();
    }

    private static int optionalInt(JsonObject object, String key, int fallback) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsInt();
    }

    private static float[] readFloatArray(@Nullable JsonArray array, int expectedSize, float[] fallback) {
        float[] result = new float[expectedSize];
        for (int i = 0; i < expectedSize; i++) {
            result[i] = i < fallback.length ? fallback[i] : 0f;
        }
        if (array == null) {
            return result;
        }
        for (int i = 0; i < expectedSize && i < array.size(); i++) {
            result[i] = array.get(i).getAsFloat();
        }
        return result;
    }

    private static int componentCount(String type) {
        switch (type) {
            case "SCALAR":
                return 1;
            case "VEC2":
                return 2;
            case "VEC3":
                return 3;
            case "VEC4":
                return 4;
            default:
                throw new IllegalArgumentException("Unsupported glTF animation accessor type: " + type);
        }
    }

    private static GltfAnimationData.Interpolation mapInterpolation(String interpolation) {
        String normalized = interpolation.toUpperCase(Locale.ENGLISH);
        if ("STEP".equals(normalized)) {
            return GltfAnimationData.Interpolation.STEP;
        }
        if ("CUBICSPLINE".equals(normalized) || "SPLINE".equals(normalized)) {
            return GltfAnimationData.Interpolation.SPLINE;
        }
        return GltfAnimationData.Interpolation.LINEAR;
    }

    private static final class SamplerData {
        private final float[] input;
        private final float[] output;
        private final GltfAnimationData.Interpolation interpolation;

        private SamplerData(float[] input, float[] output, GltfAnimationData.Interpolation interpolation) {
            this.input = input;
            this.output = output;
            this.interpolation = interpolation;
        }
    }
}
