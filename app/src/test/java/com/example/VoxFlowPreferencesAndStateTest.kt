package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.storage.PreferencesRepository
import com.example.core.storage.TranscriptionMode
import com.example.service.assistant.AssistantPhase
import com.example.service.assistant.AssistantSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VoxFlowPreferencesAndStateTest {

    @Test
    fun persistsTranscriptionModeAndFreePosition() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = PreferencesRepository(context)

        repo.setTranscriptionMode(TranscriptionMode.TRANSCRIPT_BOX)
        repo.setBubblePosition(x = 412, y = 780, xFraction = 0.42f, yFraction = 0.56f)

        val reloaded = PreferencesRepository(context).settings.value
        assertEquals(TranscriptionMode.TRANSCRIPT_BOX, reloaded.transcriptionMode)
        assertEquals(412, reloaded.bubbleX)
        assertEquals(780, reloaded.bubbleY)
        assertEquals(0.42f, reloaded.bubbleXFraction, 0.001f)
        assertEquals(0.56f, reloaded.bubbleYFraction, 0.001f)

        repo.resetBubblePosition()
        assertEquals(-1, PreferencesRepository(context).settings.value.bubbleX)
    }

    @Test
    fun transcriptBoxAndErrorStatesMarkBubbleVisible() {
        assertTrue(AssistantSnapshot(phase = AssistantPhase.TRANSCRIPT_BOX).isBubbleVisible)
        assertTrue(AssistantSnapshot(phase = AssistantPhase.ERROR).isBubbleVisible)
        assertTrue(AssistantSnapshot(phase = AssistantPhase.TRANSCRIPT_BOX).isRunning)
    }

    @Test
    fun overlayPositionMathClampsAndPreservesAcrossStates() {
        val bounds = com.example.service.floating.OverlayPositionMath.SafeBounds(
            minX = 24,
            minY = 96,
            maxX = 1056,
            maxY = 2280,
        )
        // Idle bubble clamped safely inside screen
        val idle = com.example.service.floating.OverlayPositionMath.clamp(
            x = -50,
            y = 2500,
            viewWidth = 160,
            viewHeight = 160,
            bounds = bounds,
        )
        assertEquals(24, idle.first)
        assertEquals(2120, idle.second)

        // Expanded recording pill clamps cleanly without resetting unrelated coordinate
        val pill = com.example.service.floating.OverlayPositionMath.clamp(
            x = 800,
            y = 900,
            viewWidth = 600,
            viewHeight = 150,
            bounds = bounds,
        )
        assertEquals(456, pill.first)
        assertEquals(900, pill.second)

        // Round-trip fractions accurately reproduce position after resize/rotation
        val fracs = com.example.service.floating.OverlayPositionMath.toFractions(
            x = 300,
            y = 700,
            viewWidth = 160,
            viewHeight = 160,
            bounds = bounds,
        )
        val restored = com.example.service.floating.OverlayPositionMath.resolvePosition(
            savedX = -1,
            savedY = -1,
            savedXFraction = fracs.first,
            savedYFraction = fracs.second,
            viewWidth = 160,
            viewHeight = 160,
            bounds = bounds,
            defaultX = 500,
            defaultY = 500,
        )
        assertEquals(300, restored.first)
        assertEquals(700, restored.second)
    }

    @Test
    fun overlayModelMenuMathStaysWithinSafeBounds() {
        val bounds = com.example.service.floating.OverlayPositionMath.SafeBounds(
            minX = 24,
            minY = 96,
            maxX = 1056,
            maxY = 2280,
        )

        // Bubble near bottom-right should open menu ABOVE and align RIGHT edge cleanly
        val bottomRight = com.example.service.floating.OverlayModelMenuMath.computePlacement(
            anchorX = 880,
            anchorY = 2120,
            anchorWidth = 140,
            anchorHeight = 140,
            menuWidth = 420,
            menuHeight = 320,
            gapPx = 20,
            bounds = bounds,
        )
        assertTrue(bottomRight.openAbove)
        assertTrue(bottomRight.alignEnd)
        assertEquals(600, bottomRight.x)
        assertEquals(1780, bottomRight.y)

        // Bubble near top-left should open menu BELOW and align LEFT edge cleanly
        val topLeft = com.example.service.floating.OverlayModelMenuMath.computePlacement(
            anchorX = 40,
            anchorY = 120,
            anchorWidth = 140,
            anchorHeight = 140,
            menuWidth = 420,
            menuHeight = 320,
            gapPx = 20,
            bounds = bounds,
        )
        assertTrue(!topLeft.openAbove)
        assertTrue(!topLeft.alignEnd)
        assertEquals(40, topLeft.x)
        assertEquals(280, topLeft.y)
    }
}
