package com.tacz.legacy.client.resource.pojo.display

import com.google.gson.GsonBuilder
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * S3.4（对齐上游 SoundData#resolveVolume/resolvePitch）：
 * 未配置用 fallback，配置了覆盖；有随机范围时在 ±range 内随机；响度 clamp 0、音调 clamp 0.0001。
 */
class SoundDataResolveTest {
    private val gson = GsonBuilder()
        .registerTypeAdapter(
            ResourceLocation::class.java,
            com.google.gson.JsonDeserializer<ResourceLocation> { json, _, _ -> ResourceLocation(json.asString) },
        )
        .create()

    private fun parse(entry: String): SoundData =
        gson.fromJson(entry, SoundData::class.java)

    @Test
    fun `unconfigured sound data falls back to caller values`() {
        val sound = parse(""""tacz:gun/sound/a"""")
        assertEquals(ResourceLocation("tacz", "gun/sound/a"), sound.sound)
        assertEquals(false, sound.hasVolume())
        assertEquals(false, sound.hasPitch())
        assertEquals(0.8f, sound.resolveVolume(Random(1), 0.8f), 0f)
        assertEquals(1.0f, sound.resolvePitch(Random(1), 1.0f), 0f)
    }

    @Test
    fun `configured volume and pitch override fallback`() {
        val sound = parse("""{"id": "tacz:a", "volume": 1.5, "pitch": 0.6}""")
        assertEquals(1.5f, sound.resolveVolume(Random(2), 0.8f), 0f)
        assertEquals(0.6f, sound.resolvePitch(Random(2), 1.0f), 0f)
    }

    @Test
    fun `volume random range stays within plus minus range and clamps at zero`() {
        val sound = parse("""{"id": "tacz:a", "volume": 1.0, "volume_random_range": 0.2}""")
        val random = Random(42)
        repeat(200) {
            val resolved = sound.resolveVolume(random, 0f)
            assertTrue("resolved volume $resolved out of range", resolved in 0.8f..1.2f)
        }
        // base 很小 + 大 range：绝不为负
        val clamped = parse("""{"id": "tacz:a", "volume": 0.1, "volume_random_range": 1.0}""")
        repeat(100) {
            assertTrue(clamped.resolveVolume(Random(7), 0f) >= 0f)
        }
    }

    @Test
    fun `pitch random range stays within plus minus range and clamps at 0_0001`() {
        val sound = parse("""{"id": "tacz:a", "pitch": 1.0, "pitch_random_range": 0.05}""")
        val random = Random(99)
        repeat(200) {
            val resolved = sound.resolvePitch(random, 1.0f)
            assertTrue("resolved pitch $resolved out of range", resolved in 0.95f..1.05f)
        }
        // 接近 0 的 base 加大 range 也永远 >= 0.0001
        val clamped = parse("""{"id": "tacz:a", "pitch": 0.001, "pitch_random_range": 1.0}""")
        repeat(100) {
            val resolved = clamped.resolvePitch(Random(3), 1.0f)
            assertTrue("pitch $resolved below floor", resolved >= 0.0001f)
        }
    }

    @Test
    fun `string form and id-only object form are equivalent`() {
        val a = parse(""""tacz:x"""")
        val b = parse("""{"id": "tacz:x"}""")
        assertEquals(a.sound, b.sound)
        assertEquals(a.hasVolume(), b.hasVolume())
        assertEquals(a.hasPitch(), b.hasPitch())
        assertEquals(a.hasVolumeRandomRange(), b.hasVolumeRandomRange())
        assertEquals(a.hasPitchRandomRange(), b.hasPitchRandomRange())
    }
}
