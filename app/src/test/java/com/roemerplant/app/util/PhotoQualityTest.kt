package com.roemerplant.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoQualityTest {

    @Test
    fun `replaces when no existing photo metrics are present`() {
        val candidate = PhotoQualityMetrics(
            width = 1200,
            height = 1600,
            sharpness = 0.7f,
            exposureBalance = 0.9f
        )

        val result = comparePhotoQualityMetrics(existing = null, candidate = candidate)

        assertTrue(result.shouldReplace)
        assertEquals(0f, result.existingScore, 0.0001f)
        assertTrue(result.newScore > 0f)
        assertEquals("Noch kein Foto vorhanden", result.reason)
    }

    @Test
    fun `keeps existing photo when candidate metrics are null`() {
        val existing = PhotoQualityMetrics(
            width = 1200,
            height = 1600,
            sharpness = 0.7f,
            exposureBalance = 0.9f
        )

        val result = comparePhotoQualityMetrics(existing = existing, candidate = null)

        assertFalse(result.shouldReplace)
        assertEquals(0f, result.newScore, 0.0001f)
        assertTrue(result.existingScore > 0f)
        assertEquals("Neues Foto nicht lesbar", result.reason)
    }

    @Test
    fun `does not replace when both existing and candidate are null`() {
        val result = comparePhotoQualityMetrics(existing = null, candidate = null)

        assertFalse(result.shouldReplace)
        assertEquals(0f, result.newScore, 0.0001f)
        assertEquals(0f, result.existingScore, 0.0001f)
        assertEquals("Neues Foto nicht lesbar", result.reason)
    }

    @Test
    fun `replaces with sharper higher-resolution candidate`() {
        val existing = PhotoQualityMetrics(
            width = 480,
            height = 640,
            sharpness = 0.35f,
            exposureBalance = 0.85f
        )
        val candidate = PhotoQualityMetrics(
            width = 1440,
            height = 1920,
            sharpness = 0.82f,
            exposureBalance = 0.92f
        )

        val result = comparePhotoQualityMetrics(existing = existing, candidate = candidate)

        assertTrue(result.shouldReplace)
        assertTrue(result.newScore > result.existingScore)
        assertEquals("Neues Foto schärfer & detailreicher", result.reason)
    }

    @Test
    fun `prefers fresh candidate when quality is equivalent within tolerance`() {
        val existing = PhotoQualityMetrics(
            width = 1200,
            height = 1600,
            sharpness = 0.72f,
            exposureBalance = 0.90f
        )
        val candidate = PhotoQualityMetrics(
            width = 1150,
            height = 1520,
            sharpness = 0.69f,
            exposureBalance = 0.89f
        )

        val result = comparePhotoQualityMetrics(existing = existing, candidate = candidate)

        assertTrue(result.shouldReplace)
        assertEquals("Aktuelles Foto gleichwertig", result.reason)
    }

    @Test
    fun `keeps sharp existing photo over blurry tiny crop`() {
        val existing = PhotoQualityMetrics(
            width = 1200,
            height = 1600,
            sharpness = 0.78f,
            exposureBalance = 0.92f
        )
        val tinyBlurryCandidate = PhotoQualityMetrics(
            width = 140,
            height = 160,
            sharpness = 0.15f,
            exposureBalance = 0.88f
        )

        val result = comparePhotoQualityMetrics(existing = existing, candidate = tinyBlurryCandidate)

        assertFalse(result.shouldReplace)
        assertTrue(result.newScore < result.existingScore)
        assertEquals("Bisheriges Foto hat bessere Qualität", result.reason)
    }

    @Test
    fun `penalizes severely underexposed or overexposed candidate`() {
        val wellExposed = PhotoQualityMetrics(
            width = 1200,
            height = 1600,
            sharpness = 0.70f,
            exposureBalance = 0.95f
        )
        val blownOut = PhotoQualityMetrics(
            width = 1200,
            height = 1600,
            sharpness = 0.70f,
            exposureBalance = 0.05f
        )

        val wellExposedScore = computePhotoQualityScore(wellExposed)
        val blownOutScore = computePhotoQualityScore(blownOut)
        assertTrue("Well-exposed score ($wellExposedScore) should clearly beat blown-out ($blownOutScore)", wellExposedScore > blownOutScore * 1.5f)

        val comparison = comparePhotoQualityMetrics(existing = wellExposed, candidate = blownOut)
        assertFalse(comparison.shouldReplace)
        assertEquals("Bisheriges Foto hat bessere Qualität", comparison.reason)
    }

    @Test
    fun `computePhotoQualityScore returns zero for non-positive dimensions`() {
        assertEquals(0f, computePhotoQualityScore(PhotoQualityMetrics(0, 1000, 0.8f, 0.9f)), 0.0001f)
        assertEquals(0f, computePhotoQualityScore(PhotoQualityMetrics(1000, -10, 0.8f, 0.9f)), 0.0001f)
    }

    @Test
    fun `analyzeLumaQuality distinguishes sharp textured images from flat and clipped images`() {
        val size = 32
        // Mid-gray textured checkerboard (sharp + well exposed)
        val sharpLuma = FloatArray(size * size) { idx ->
            val x = idx % size
            val y = idx / size
            if ((x + y) % 2 == 0) 90f else 170f
        }
        // Flat mid-gray (blurry/no detail + well exposed)
        val flatLuma = FloatArray(size * size) { 128f }
        // Pitch black (underexposed + clipped)
        val darkLuma = FloatArray(size * size) { 2f }
        // Blown-out white (overexposed + clipped)
        val brightLuma = FloatArray(size * size) { 253f }

        val (sharpnessHigh, exposureGood) = analyzeLumaQuality(sharpLuma, size, size)
        val (sharpnessFlat, exposureFlat) = analyzeLumaQuality(flatLuma, size, size)
        val (_, exposureDark) = analyzeLumaQuality(darkLuma, size, size)
        val (_, exposureBright) = analyzeLumaQuality(brightLuma, size, size)

        assertTrue("Expected high sharpness ($sharpnessHigh) > flat sharpness ($sharpnessFlat)", sharpnessHigh > 0.8f)
        assertEquals(0f, sharpnessFlat, 0.0001f)
        assertTrue("Expected well-exposed balance ($exposureGood) > 0.9", exposureGood > 0.9f)
        assertTrue("Expected flat mid-gray exposure ($exposureFlat) > 0.9", exposureFlat > 0.9f)
        assertTrue("Expected dark exposure ($exposureDark) < 0.1", exposureDark < 0.1f)
        assertTrue("Expected bright exposure ($exposureBright) < 0.1", exposureBright < 0.1f)
    }
}
