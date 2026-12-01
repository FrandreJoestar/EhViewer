package com.hippo.ehviewer.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderImageEnhanceTest {

    @Test
    fun `fromPrefValue maps valid values and falls back to OFF on unknown value`() {
        assertEquals(ReaderImageEnhanceMode.OFF, ReaderImageEnhanceMode.fromPrefValue(0))
        assertEquals(ReaderImageEnhanceMode.FSR_UPSCALE, ReaderImageEnhanceMode.fromPrefValue(1))
        assertEquals(ReaderImageEnhanceMode.ANIME4K_PRO, ReaderImageEnhanceMode.fromPrefValue(2))
        assertEquals(ReaderImageEnhanceMode.MANGA_CLEAN, ReaderImageEnhanceMode.fromPrefValue(3))
        assertEquals(ReaderImageEnhanceMode.OFF, ReaderImageEnhanceMode.fromPrefValue(-1))
        assertEquals(ReaderImageEnhanceMode.OFF, ReaderImageEnhanceMode.fromPrefValue(99))
        assertEquals(0..3, ReaderImageEnhanceMode.VALID_PREF_RANGE)
    }

    @Test
    fun `isGpuImageEnhanceSupported requires Android 13 or higher`() {
        assertFalse(isGpuImageEnhanceSupported(32))
        assertTrue(isGpuImageEnhanceSupported(33))
        assertTrue(isGpuImageEnhanceSupported(35))
    }

    @Test
    fun `normalizeEnhanceStrength clamps percentage into valid range`() {
        assertEquals(0.10f, normalizeEnhanceStrength(0), 0.0001f)
        assertEquals(0.65f, normalizeEnhanceStrength(65), 0.0001f)
        assertEquals(1.00f, normalizeEnhanceStrength(150), 0.0001f)
    }

    @Test
    fun `computeEnhanceTexelStep handles upscaling clamping downscaling and invalid input`() {
        // 低清 540x720 放大到 1080x1440 -> 步长 2.0
        assertEquals(2.0f, computeEnhanceTexelStep(1080f, 1440f, 540f, 720f), 0.0001f)
        // 超低清图放大倍数极大时上限夹紧在 3.0
        assertEquals(3.0f, computeEnhanceTexelStep(1080f, 1920f, 180f, 320f), 0.0001f)
        // 4K 高清图缩小展示保持 1.0
        assertEquals(1.0f, computeEnhanceTexelStep(1080f, 1440f, 2160f, 2880f), 0.0001f)
        // 接近原尺寸（<= 1.05x）保持 1.0
        assertEquals(1.0f, computeEnhanceTexelStep(1030f, 1030f, 1000f, 1000f), 0.0001f)
        // 0 或非有限尺寸安全回退 1.0
        assertEquals(1.0f, computeEnhanceTexelStep(0f, 1000f, 500f, 500f), 0.0001f)
        assertEquals(1.0f, computeEnhanceTexelStep(1000f, 1000f, Float.NaN, 500f), 0.0001f)
    }

    @Test
    fun `buildEnhancePassSpecs constructs expected multipass pipelines and respects bypass`() {
        assertTrue(buildEnhancePassSpecs(ReaderImageEnhanceMode.OFF, 65, 1080f, 1920f, 540f, 960f).isEmpty())
        assertTrue(
            buildEnhancePassSpecs(
                ReaderImageEnhanceMode.ANIME4K_PRO,
                65,
                1080f,
                1920f,
                540f,
                960f,
                bypass = true,
            ).isEmpty(),
        )

        val fsrPasses = buildEnhancePassSpecs(ReaderImageEnhanceMode.FSR_UPSCALE, 80, 1080f, 1920f, 540f, 960f)
        assertEquals(listOf(FSR_EASU_AGSL, FSR_RCAS_AGSL), fsrPasses.map { it.shaderSource })
        assertEquals(0.80f, fsrPasses[0].strength, 0.0001f)
        assertEquals(2.0f, fsrPasses[0].texelStep, 0.0001f)

        val animePasses = buildEnhancePassSpecs(ReaderImageEnhanceMode.ANIME4K_PRO, 100, 1080f, 1920f, 540f, 960f)
        assertEquals(
            listOf(ANIME4K_DENOISE_AGSL, ANIME4K_THINLINE_AGSL, FSR_RCAS_AGSL),
            animePasses.map { it.shaderSource },
        )
        assertEquals(1.0f, animePasses[0].strength, 0.0001f)
        assertEquals(0.72f, animePasses[2].strength, 0.0001f)

        val mangaPasses = buildEnhancePassSpecs(ReaderImageEnhanceMode.MANGA_CLEAN, 50, 1080f, 1920f, 1080f, 1920f)
        assertEquals(listOf(MANGA_CLEAN_AGSL, FSR_RCAS_AGSL), mangaPasses.map { it.shaderSource })
        assertEquals(0.50f, mangaPasses[0].strength, 0.0001f)
        assertEquals(0.325f, mangaPasses[1].strength, 0.0001f)
        assertEquals(1.0f, mangaPasses[0].texelStep, 0.0001f)
    }

    @Test
    fun `agsl shaders declare required uniforms valid entry points and balanced delimiters`() {
        val shaders = listOf(
            FSR_EASU_AGSL,
            FSR_RCAS_AGSL,
            ANIME4K_DENOISE_AGSL,
            ANIME4K_THINLINE_AGSL,
            MANGA_CLEAN_AGSL,
        )
        shaders.forEach { shader ->
            assertTrue(shader.contains("uniform shader content;"))
            assertTrue(shader.contains("uniform float strength;"))
            assertTrue(shader.contains("uniform float texelStep;"))
            assertTrue(shader.contains("half4 main(float2 fragCoord)"))
            assertFalse(shader.contains("void main"))
            assertFalse(shader.contains("texture2D"))
            assertFalse(shader.contains("sampler2D"))
            assertFalse(shader.contains("#version"))
            assertEquals(shader.count { it == '{' }, shader.count { it == '}' })
            assertEquals(shader.count { it == '(' }, shader.count { it == ')' })
        }
    }
}
