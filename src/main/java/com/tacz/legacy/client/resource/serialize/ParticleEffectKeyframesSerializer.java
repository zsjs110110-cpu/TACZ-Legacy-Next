package com.tacz.legacy.client.resource.serialize;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.tacz.legacy.api.client.animation.ParticleEffectData;
import com.tacz.legacy.client.resource.pojo.animation.bedrock.ParticleEffectKeyframes;
import it.unimi.dsi.fastutil.doubles.Double2ObjectRBTreeMap;

import java.lang.reflect.Type;
import java.util.Map;

/** CL06：particle_effects 通道反序列化（{"时间秒": {"effect": id, "locator": 骨骼}}）。 */
public class ParticleEffectKeyframesSerializer implements JsonDeserializer<ParticleEffectKeyframes> {
    @Override
    public ParticleEffectKeyframes deserialize(JsonElement json, Type type, JsonDeserializationContext context) throws JsonParseException {
        Double2ObjectRBTreeMap<ParticleEffectData> keyframes = new Double2ObjectRBTreeMap<>();
        if (json.isJsonObject()) {
            JsonObject jsonObject = json.getAsJsonObject();
            for (Map.Entry<String, JsonElement> entrySet : jsonObject.entrySet()) {
                double time;
                try {
                    time = Double.parseDouble(entrySet.getKey());
                } catch (NumberFormatException e) {
                    continue;
                }
                JsonElement value = entrySet.getValue();
                if (value.isJsonObject()) {
                    JsonObject valueObject = value.getAsJsonObject();
                    if (valueObject.has("effect")) {
                        String effect = valueObject.get("effect").getAsString();
                        String locator = valueObject.has("locator") && !valueObject.get("locator").isJsonNull()
                                ? valueObject.get("locator").getAsString() : null;
                        keyframes.put(time, new ParticleEffectData(effect, locator));
                    }
                }
            }
        }
        return new ParticleEffectKeyframes(keyframes);
    }
}
