package com.kommunalka.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraTest {
    @Test fun noJumpAtPageBoundary() {
        for (page in 0..100) {
            assertEquals(cameraTravel(page, .5f), cameraTravel(page+1, -.5f), .00001f)
        }
    }
    @Test fun boundedOverLongDistances() {
        assertEquals(0f, cameraTravel(0, 0f), .00001f)
        assertTrue(cameraTravel(0, .35f) > 0f)
        for (page in 0..1000) assertTrue(kotlin.math.abs(cameraTravel(page, .42f)) <= 1.141f)
    }
}
