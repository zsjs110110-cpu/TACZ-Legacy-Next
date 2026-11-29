package com.tacz.legacy.client.resource

import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializer
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoDisplay
import com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertTrue
import org.junit.Test

class TACZClientAssetLoadPlanTest {
    private val displayGson = GsonBuilder()
        .registerTypeAdapter(
            ResourceLocation::class.java,
            JsonDeserializer<ResourceLocation> { json, _, _ -> ResourceLocation(json.asString) },
        )
        .create()

    @Test
    fun `gun muzzle flash texture is included in asset load plan`() {
        val display = parseDisplay(
            """
            {
              "model": "tacz:test_model",
              "texture": "tacz:gun/uv/test",
              "animation": "tacz:test_animation",
              "muzzle_flash": {
                "texture": "tacz:flash/common_muzzle_flash",
                "scale": 0.6
              }
            }
            """.trimIndent(),
        )

        val loadPlan = TACZClientAssetManager.buildAssetLoadPlan(
            gunDisplays = listOf(display),
            ammoDisplays = emptyList(),
            attachmentDisplays = emptyList(),
            blockDisplays = emptyList(),
        )

        assertTrue(
            "muzzle flash texture should be queued for loading",
            loadPlan.textures.contains(ResourceLocation("tacz", "textures/flash/common_muzzle_flash.png")),
        )
    }

    @Test
    fun `ammo entity model and texture are included in asset load plan`() {
        val display = parseAmmoDisplay(
            """
            {
              "model": "tacz:ammo/test_model",
              "texture": "tacz:ammo/uv/test",
              "entity": {
                "model": "tacz:ammo/test_entity_model",
                "texture": "tacz:ammo/entity_uv/test"
              }
            }
            """.trimIndent(),
        )

        val loadPlan = TACZClientAssetManager.buildAssetLoadPlan(
            gunDisplays = emptyList(),
            ammoDisplays = listOf(display),
            attachmentDisplays = emptyList(),
            blockDisplays = emptyList(),
        )

        assertTrue(
            "ammo entity model should be queued for loading",
            loadPlan.models.contains(ResourceLocation("tacz", "ammo/test_entity_model")),
        )
        assertTrue(
            "ammo entity texture should be queued for loading",
            loadPlan.textures.contains(ResourceLocation("tacz", "textures/ammo/entity_uv/test.png")),
        )
    }

    @Test
    fun `ammo shell model and texture are included in asset load plan`() {
        val display = parseAmmoDisplay(
            """
            {
              "model": "tacz:ammo/test_model",
              "texture": "tacz:ammo/uv/test",
              "shell": {
                "model": "tacz:shell/test_shell_model",
                "texture": "tacz:shell/test_shell"
              }
            }
            """.trimIndent(),
        )

        val loadPlan = TACZClientAssetManager.buildAssetLoadPlan(
            gunDisplays = emptyList(),
            ammoDisplays = listOf(display),
            attachmentDisplays = emptyList(),
            blockDisplays = emptyList(),
        )

        assertTrue(
            "ammo shell model should be queued for loading",
            loadPlan.models.contains(ResourceLocation("tacz", "shell/test_shell_model")),
        )
        assertTrue(
            "ammo shell texture should be queued for loading",
            loadPlan.textures.contains(ResourceLocation("tacz", "textures/shell/test_shell.png")),
        )
    }

    @Test
    fun `gun shell model and texture are included in asset load plan`() {
        val display = parseDisplay(
            """
            {
              "model": "tacz:test_model",
              "texture": "tacz:gun/uv/test",
              "shell": {
                "model": "tacz:shell/test_shell_model",
                "texture": "tacz:shell/test_shell"
              }
            }
            """.trimIndent(),
        )

        val loadPlan = TACZClientAssetManager.buildAssetLoadPlan(
            gunDisplays = listOf(display),
            ammoDisplays = emptyList(),
            attachmentDisplays = emptyList(),
            blockDisplays = emptyList(),
        )

        assertTrue(
            "gun-level shell model should be queued for loading",
            loadPlan.models.contains(ResourceLocation("tacz", "shell/test_shell_model")),
        )
        assertTrue(
            "gun-level shell texture should be expanded and queued for loading",
            loadPlan.textures.contains(ResourceLocation("tacz", "textures/shell/test_shell.png")),
        )
    }

    private fun flashPlan(fields: String): Set<ResourceLocation> {
        val display = parseDisplay("""{"muzzle_flash":{$fields}}""")
        return TACZClientAssetManager.buildAssetLoadPlan(listOf(display), emptyList(), emptyList(), emptyList()).textures
    }

    @Test fun `renew default flash queues canonical renderer texture`() {
        val key = com.tacz.legacy.client.model.functional.RenewFlashAssets.TEXTURE
        org.junit.Assert.assertEquals(ResourceLocation("tacz", "textures/particle/flash_strip.png"), key)
        assertTrue(flashPlan("\"type\":\"renew\"").contains(key))
    }

    @Test fun `renew third person only still queues flash texture`() {
        assertTrue(flashPlan("\"type\":\"renew\",\"first_person_flash\":null")
            .contains(com.tacz.legacy.client.model.functional.RenewFlashAssets.TEXTURE))
    }

    @Test fun `renew first person only still queues flash texture`() {
        assertTrue(flashPlan("\"type\":\"renew\",\"third_person_flash\":null")
            .contains(com.tacz.legacy.client.model.functional.RenewFlashAssets.TEXTURE))
    }

    @Test fun `null custom and default flash do not invent builtin dependencies`() {
        val key = com.tacz.legacy.client.model.functional.RenewFlashAssets.TEXTURE
        org.junit.Assert.assertFalse(flashPlan("\"type\":\"renew\",\"first_person_flash\":null,\"third_person_flash\":null").contains(key))
        org.junit.Assert.assertFalse(flashPlan("\"type\":\"renew\",\"first_person_flash\":\"custom:flash\",\"third_person_flash\":null").contains(key))
        org.junit.Assert.assertFalse(flashPlan("\"type\":\"default\"").contains(key))
        org.junit.Assert.assertNull(com.tacz.legacy.client.model.functional.RenewFlashAssets.textureFor(ResourceLocation("custom", "flash")))
    }

    @Test fun `renew smoke queues canonical texture for either perspective`() {
        val key = com.tacz.legacy.client.particle.RenewSmokeParticle.TEXTURE
        org.junit.Assert.assertEquals(ResourceLocation("tacz", "textures/particle/smoke_strip.png"), key)
        assertTrue(flashPlan("\"type\":\"renew\"").contains(key))
        assertTrue(flashPlan("\"type\":\"renew\",\"first_person_smoke\":null").contains(key))
        assertTrue(flashPlan("\"type\":\"renew\",\"third_person_smoke\":null").contains(key))
    }

    @Test fun `null custom and default smoke do not invent builtin texture`() {
        val key = com.tacz.legacy.client.particle.RenewSmokeParticle.TEXTURE
        org.junit.Assert.assertFalse(flashPlan("\"type\":\"renew\",\"first_person_smoke\":null,\"third_person_smoke\":null").contains(key))
        org.junit.Assert.assertFalse(flashPlan("\"type\":\"renew\",\"first_person_smoke\":\"custom:smoke\",\"third_person_smoke\":null").contains(key))
        org.junit.Assert.assertFalse(flashPlan("\"type\":\"default\"").contains(key))
    }

    private fun parseDisplay(json: String): GunDisplay =
        displayGson.fromJson(json, GunDisplay::class.java).also { it.init() }

    private fun parseAmmoDisplay(json: String): AmmoDisplay =
        displayGson.fromJson(json, AmmoDisplay::class.java).also { it.init() }
}