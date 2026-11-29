package com.tacz.legacy.client.renderer.model

import net.minecraft.client.renderer.block.model.ModelResourceLocation
import net.minecraft.util.ResourceLocation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyPegboardDyeModelTest {
    @Test
    fun `forge retains the root variants and vanilla component models`() {
        val loader = LegacyPegboardDyeModel.Loader()
        for (base in listOf("gun_pegboard", "glow_gun_pegboard")) {
            assertFalse(loader.accepts(ModelResourceLocation(ResourceLocation("tacz", base), "facing=east,shape=straight")))
            assertFalse(loader.accepts(ResourceLocation("tacz", "models/block/$base")))
            assertFalse(loader.accepts(ResourceLocation("tacz", "models/block/${base}_dyed")))
            assertTrue(loader.accepts(ResourceLocation("tacz", "models/block/pegboard_dye/$base")))
            assertTrue(loader.accepts(ResourceLocation("tacz", "models/block/pegboard_dye/${base}_corner")))
        }
    }
}
