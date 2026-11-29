package com.tacz.legacy.client.sound

import com.tacz.legacy.client.audio.TACZAudioRequestOrigin
import com.tacz.legacy.client.audio.TACZAudioRuntime
import com.tacz.legacy.api.client.animation.AnimationSoundChannelContent
import com.tacz.legacy.api.client.animation.ObjectAnimationSoundChannel
import net.minecraft.util.ResourceLocation
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GunSoundBridgeTest {
    @After
    fun tearDown() {
        TACZAudioRuntime.clear()
        GunSoundPlayManager.resetPlaybackBackendForTesting()
    }

    @Test
    fun `asset locator reads sound from directory pack`() {
        val root = Files.createTempDirectory("tacz-sound-pack-dir")
        val soundPath = root.resolve("assets/example/sounds/weapons/test.ogg")
        Files.createDirectories(soundPath.parent)
        val expected = "directory-ogg".toByteArray(StandardCharsets.UTF_8)
        Files.write(soundPath, expected)

        val soundId = ResourceLocation("example", "sounds/weapons/test.ogg")
        assertTrue(GunPackAssetLocator.resourceExists(listOf(root.toFile()), soundId))

        val actual = GunPackAssetLocator.openResource(listOf(root.toFile()), soundId)
            ?.use { it.readBytes() }
        assertNotNull(actual)
        assertArrayEquals(expected, actual)
    }

    @Test
    fun `asset locator reads sound from zip pack`() {
        val zipPath = Files.createTempFile("tacz-sound-pack-zip", ".zip")
        val expected = "zip-ogg".toByteArray(StandardCharsets.UTF_8)
        ZipOutputStream(Files.newOutputStream(zipPath)).use { zip ->
            zip.putNextEntry(ZipEntry("assets/example/sounds/weapons/test.ogg"))
            zip.write(expected)
            zip.closeEntry()
        }

        val soundId = ResourceLocation("example", "sounds/weapons/test.ogg")
        assertTrue(GunPackAssetLocator.resourceExists(listOf(zipPath.toFile()), soundId))

        val actual = GunPackAssetLocator.openResource(listOf(zipPath.toFile()), soundId)
            ?.use { it.readBytes() }
        assertNotNull(actual)
        assertArrayEquals(expected, actual)
    }

    @Test
    fun `sound channel plays keyframes inside open closed interval`() {
        val played = mutableListOf<ResourceLocation>()
        val origins = mutableListOf<TACZAudioRequestOrigin>()
        GunSoundPlayManager.setPlaybackBackendForTesting(
            GunSoundPlayManager.SoundPlaybackBackend { _, soundName, _, _, _, origin ->
                played += soundName
                origins += origin
                null
            }
        )

        val content = AnimationSoundChannelContent().apply {
            keyframeTimeS = doubleArrayOf(0.0, 0.25, 0.5)
            keyframeSoundName = arrayOf(
                ResourceLocation("example", "sound/start"),
                ResourceLocation("example", "sound/mid"),
                ResourceLocation("example", "sound/end"),
            )
        }
        val channel = ObjectAnimationSoundChannel(content)

        channel.playSound(0.01, 0.5, null, 16, 1f, 1f)

        assertEquals(
            listOf(
                ResourceLocation("example", "sound/mid"),
                ResourceLocation("example", "sound/end"),
            ),
            played,
        )
        assertEquals(
            listOf(TACZAudioRequestOrigin.ANIMATION, TACZAudioRequestOrigin.ANIMATION),
            origins,
        )
    }

    @Test
    fun `sound channel wrap around plays head then tail segments`() {
        val played = mutableListOf<ResourceLocation>()
        GunSoundPlayManager.setPlaybackBackendForTesting(
            GunSoundPlayManager.SoundPlaybackBackend { _, soundName, _, _, _, _ ->
                played += soundName
                null
            }
        )

        val content = AnimationSoundChannelContent().apply {
            keyframeTimeS = doubleArrayOf(0.0, 0.25, 0.5)
            keyframeSoundName = arrayOf(
                ResourceLocation("example", "sound/start"),
                ResourceLocation("example", "sound/mid"),
                ResourceLocation("example", "sound/end"),
            )
        }
        val channel = ObjectAnimationSoundChannel(content)

        channel.playSound(0.4, 0.1, null, 16, 1f, 1f)

        assertEquals(
            listOf(
                ResourceLocation("example", "sound/start"),
                ResourceLocation("example", "sound/end"),
            ),
            played,
        )
    }

    @Test
    fun `network sound wrapper tags server message origin`() {
        val origins = mutableListOf<TACZAudioRequestOrigin>()
        GunSoundPlayManager.setPlaybackBackendForTesting(
            GunSoundPlayManager.SoundPlaybackBackend { _, _, _, _, _, origin ->
                origins += origin
                null
            }
        )

        GunSoundPlayManager.playNetworkSound(null, ResourceLocation("example", "sound/network"), 1f, 1f, 16)

        assertEquals(listOf(TACZAudioRequestOrigin.SERVER_MESSAGE), origins)
    }

    @Test
    fun `sound data overload resolves volume and pitch before playback`() {
        val played = mutableListOf<Triple<ResourceLocation, Float, Float>>()
        GunSoundPlayManager.setPlaybackBackendForTesting(
            GunSoundPlayManager.SoundPlaybackBackend { _, soundName, volume, pitch, _, _ ->
                played += Triple(soundName, volume, pitch)
                null
            }
        )

        val gson = com.google.gson.GsonBuilder()
            .registerTypeAdapter(
                ResourceLocation::class.java,
                com.google.gson.JsonDeserializer<ResourceLocation> { json, _, _ -> ResourceLocation(json.asString) },
            )
            .create()

        // 配置了 volume/pitch：覆盖调用侧 fallback
        val configured = gson.fromJson(
            """{"id": "example:gun/sound/configured", "volume": 1.5, "pitch": 0.5}""",
            com.tacz.legacy.client.resource.pojo.display.SoundData::class.java,
        )
        GunSoundPlayManager.playClientSound(null, configured, 0.8f, 1.0f, 16)
        assertEquals(ResourceLocation("example", "gun/sound/configured"), played[0].first)
        assertEquals(1.5f, played[0].second)
        assertEquals(0.5f, played[0].third)

        // 旧字符串形式：未配置 volume/pitch，沿用调用侧 fallback
        val plain = gson.fromJson(
            """"example:gun/sound/plain"""",
            com.tacz.legacy.client.resource.pojo.display.SoundData::class.java,
        )
        GunSoundPlayManager.playClientSound(null, plain, 0.8f, 1.2f, 16)
        assertEquals(ResourceLocation("example", "gun/sound/plain"), played[1].first)
        assertEquals(0.8f, played[1].second)
        assertEquals(1.2f, played[1].third)

        // null SoundData：静默跳过
        GunSoundPlayManager.playClientSound(
            null,
            null as com.tacz.legacy.client.resource.pojo.display.SoundData?,
            0.8f,
            1.0f,
            16,
        )
        assertEquals(2, played.size)
    }

    @Test
    fun `sound data random range stays within bounds during playback`() {
        val volumes = mutableListOf<Float>()
        val pitches = mutableListOf<Float>()
        GunSoundPlayManager.setPlaybackBackendForTesting(
            GunSoundPlayManager.SoundPlaybackBackend { _, _, volume, pitch, _, _ ->
                volumes += volume
                pitches += pitch
                null
            }
        )

        val gson = com.google.gson.GsonBuilder()
            .registerTypeAdapter(
                ResourceLocation::class.java,
                com.google.gson.JsonDeserializer<ResourceLocation> { json, _, _ -> ResourceLocation(json.asString) },
            )
            .create()
        val sound = gson.fromJson(
            """{"id": "example:gun/sound/ranged", "volume": 1.0, "pitch": 1.0,
                "volume_random_range": 0.2, "pitch_random_range": 0.05}""",
            com.tacz.legacy.client.resource.pojo.display.SoundData::class.java,
        )
        repeat(64) { GunSoundPlayManager.playClientSound(null, sound, 1.0f, 1.0f, 16) }

        assertEquals(64, volumes.size)
        assertTrue(volumes.all { it in 0.8f..1.2f })
        assertTrue(pitches.all { it in 0.95f..1.05f })
    }
}
