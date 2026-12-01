package dev.sonder.mobile.ui.components

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class VinylTurntableTest {
    @Test
    fun tonearmLawOfCosinesMatchesDesktopGeometry() {
        val startStylus = TurntableGeometry.stylusAt(TurntableGeometry.START_ANGLE)
        val startRadius = hypot(
            startStylus.x - TurntableGeometry.RECORD_CENTER.x,
            startStylus.y - TurntableGeometry.RECORD_CENTER.y,
        )
        assertEquals(
            TurntableGeometry.START_FRACTION * TurntableGeometry.RECORD_RADIUS,
            startRadius,
            0.05f,
        )

        val endStylus = TurntableGeometry.stylusAt(TurntableGeometry.END_ANGLE)
        val endRadius = hypot(
            endStylus.x - TurntableGeometry.RECORD_CENTER.x,
            endStylus.y - TurntableGeometry.RECORD_CENTER.y,
        )
        assertEquals(
            TurntableGeometry.END_FRACTION * TurntableGeometry.RECORD_RADIUS,
            endRadius,
            0.05f,
        )

        val restStylus = TurntableGeometry.stylusAt(TurntableGeometry.REST_ANGLE)
        val restDist = hypot(
            restStylus.x - TurntableGeometry.RECORD_CENTER.x,
            restStylus.y - TurntableGeometry.RECORD_CENTER.y,
        )
        assertTrue("Rest position must clear the record", restDist > TurntableGeometry.PLATTER_RADIUS)
    }

    @Test
    fun armAngleAndFractionRoundTripAccurately() {
        for (f in listOf(0f, 0.15f, 0.42f, 0.78f, 1f)) {
            val angle = TurntableGeometry.armAngleFor(f)
            val roundTrip = TurntableGeometry.fractionForAngle(angle)
            assertEquals(f, roundTrip, 0.002f)
        }
        assertEquals(0f, TurntableGeometry.fractionForAngle(TurntableGeometry.START_ANGLE - 5f), 1e-4f)
        assertEquals(1f, TurntableGeometry.fractionForAngle(TurntableGeometry.END_ANGLE + 5f), 1e-4f)
        assertEquals(90f, TurntableGeometry.angleAroundPivot(Offset(900f, 500f)), 0.01f)
    }

    @Test
    fun fnv1aSeedAndTrackGapsAreDeterministicAndOrdered() {
        val s1 = seedOf("Kind of Blue")
        val s2 = seedOf("Kind of Blue")
        val s3 = seedOf("A Love Supreme")
        assertEquals(s1, s2, 0.0)
        assertTrue(s1 != s3)
        assertTrue(s1 >= 0.0 && s1 < 1.0)

        val gaps = trackGaps(s1)
        assertTrue(gaps.size in 3..6)
        assertTrue(gaps.all { it > VinylZones.PROGRAMME_IN && it < VinylZones.PROGRAMME_OUT })
        for (i in 1 until gaps.size) {
            assertTrue("Gaps should be ordered outermost first", gaps[i - 1] > gaps[i])
        }
    }

    @Test
    fun deadWaxRingTextFormatsAndRepeatsTitle() {
        assertEquals("", buildDeadWaxRingText("   "))
        val ring = buildDeadWaxRingText("In Rainbows")
        assertTrue(ring.startsWith("IN RAINBOWS  ·  "))
        assertTrue(ring.length >= "IN RAINBOWS  ·  ".length * 2)
    }

    @Test
    fun desktopSpringSettlesToTarget() {
        val spring = DesktopSpring(0f, stiffness = 70f, damping = 0.82f)
        spring.target = 26f
        var steps = 0
        while (spring.step(1f / 60f) && steps < 600) {
            steps++
        }
        assertTrue(spring.settled)
        assertEquals(26f, spring.value, 0.01f)
    }
}
