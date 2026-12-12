package io.github.namanwtf.valence.now

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PictureSampleTest {
    @Test fun aSmallPictureIsNotScaled() = assertEquals(1, NowModel.sampleFor(800, 450, 1080, 608))

    @Test fun aLargePhotoIsScaledToJustFillTheBox() {
        val s = NowModel.sampleFor(4000, 3000, 1080, 608)
        assertTrue((4000 / s).toLong() * (3000 / s) <= 2L * 1080 * 608)
        assertTrue(4000 / s >= 1080 / 2)
    }

    @Test fun aLongScreenshotStaysSmall() {
        val s = NowModel.sampleFor(1080, 20_000, 1080, 608)
        assertTrue((1080 / s).toLong() * (20_000 / s) <= 2L * 1080 * 608, "sample $s")
    }

    @Test fun aPortraitPhotoIsBoundedInBothSides() {
        val s = NowModel.sampleFor(3000, 4000, 1080, 608)
        assertTrue((3000 / s).toLong() * (4000 / s) <= 2L * 1080 * 608, "sample $s")
    }
}
