package com.sohail.sift.domain

import com.sohail.sift.data.analysis.SimilarCluster
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.TriageDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TriageSessionEngineTest {

    private fun sampleDeck(count: Int = 5): List<MediaItem> = (1L..count.toLong()).map { id ->
        MediaItem(
            id = id,
            uriString = "content://media/$id",
            displayName = "Photo_$id.jpg",
            mimeType = "image/jpeg",
            sizeBytes = id * 1_000_000L,
            dateTakenMs = 1_700_000_000_000L - id * 1000L,
            dateModifiedSec = 1_700_000_000L,
            width = 4000,
            height = 3000,
            durationMs = 0L,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            isVideo = false
        )
    }

    @Test
    fun `swiping right keeps photo and swiping left moves to staging bin without permanent deletion`() {
        var engine = TriageSessionEngine(deck = sampleDeck(3))

        val r1 = engine.swipeCurrent(TriageDecision.KEPT, nowMs = 1000L)
        engine = r1.nextState
        assertEquals(TriageDecision.KEPT, engine.decisions[1L])
        assertEquals(2L, engine.currentItem?.id)

        val r2 = engine.swipeCurrent(TriageDecision.STAGED_BIN, nowMs = 2000L)
        engine = r2.nextState
        assertEquals(TriageDecision.STAGED_BIN, engine.decisions[2L])
        assertEquals(3L, engine.currentItem?.id)
        assertEquals(1, engine.stagedBinCount)
        assertEquals(2_000_000L, engine.stagedBinBytes)
    }

    @Test
    fun `multi-step undo rewinds decisions accurately back to original state`() {
        var engine = TriageSessionEngine(deck = sampleDeck(3))
        engine = engine.swipeCurrent(TriageDecision.KEPT, nowMs = 1000L).nextState
        engine = engine.swipeCurrent(TriageDecision.STAGED_BIN, nowMs = 2000L).nextState
        engine = engine.swipeCurrent(TriageDecision.FAVORITE, nowMs = 3000L).nextState

        assertTrue(engine.isSessionComplete)
        assertEquals(3, engine.undoCount)
        assertEquals(2, engine.keptCount)

        val u1 = engine.undo()
        engine = u1.nextState
        assertEquals(3L, engine.currentItem?.id)
        assertNull(engine.decisions[3L])

        val u2 = engine.undo()
        engine = u2.nextState
        assertEquals(2L, engine.currentItem?.id)
        assertNull(engine.decisions[2L])
        assertEquals(0, engine.stagedBinCount)

        val u3 = engine.undo()
        engine = u3.nextState
        assertEquals(1L, engine.currentItem?.id)
        assertNull(engine.decisions[1L])
        assertEquals(0, engine.undoCount)
        assertEquals(engine, engine.undo().nextState)
    }

    @Test
    fun `restoreFromBin restoreAllFromBin and jumpToIndex behave safely on bounds`() {
        val deck = sampleDeck(4)
        var engine = TriageSessionEngine(deck = deck)
        engine = engine.swipeCurrent(TriageDecision.STAGED_BIN, 100L).nextState
        engine = engine.swipeCurrent(TriageDecision.STAGED_BIN, 200L).nextState
        engine = engine.swipeCurrent(TriageDecision.KEPT, 300L).nextState

        engine = engine.jumpToIndex(99)
        assertEquals(4, engine.currentIndex)
        engine = engine.jumpToIndex(-5)
        assertEquals(0, engine.currentIndex)
        engine = engine.jumpToIndex(2)
        assertEquals(2, engine.currentIndex)

        assertEquals(2, engine.stagedBinCount)
        engine = engine.restoreFromBin(1L)
        assertEquals(1, engine.stagedBinCount)
        assertEquals(TriageDecision.KEPT, engine.decisions[1L])
        assertEquals(engine, engine.restoreFromBin(999L))

        engine = engine.restoreAllFromBin()
        assertEquals(0, engine.stagedBinCount)
        assertEquals(TriageDecision.KEPT, engine.decisions[2L])
        assertEquals(engine, engine.restoreAllFromBin())
    }

    @Test
    fun `keptCount only counts deck items and bin restore prunes stale undo entries`() {
        val deck = sampleDeck(3)
        var engine = TriageSessionEngine(
            deck = deck,
            decisions = mapOf(999L to TriageDecision.KEPT)
        )
        assertEquals(0, engine.keptCount)

        engine = engine.swipeCurrent(TriageDecision.STAGED_BIN, 100L).nextState
        assertEquals(1, engine.undoCount)
        engine = engine.restoreFromBin(1L)
        assertEquals(TriageDecision.KEPT, engine.decisions[1L])
        assertEquals(1, engine.keptCount)
        // The old swipe action that binned item 1 must not remain in the undo stack.
        assertEquals(0, engine.undoCount)
        assertEquals(engine, engine.undo().nextState)
    }

    @Test
    fun `keepBestAndBinClusterRest marks chosen item kept and stages rest into bin undoably`() {
        val deck = sampleDeck(4)
        val cluster = SimilarCluster(
            clusterId = "cluster-1",
            items = deck.take(3),
            sharpestMediaId = 2L,
            totalBytes = 6_000_000L
        )
        var engine = TriageSessionEngine(deck = deck)

        engine = engine.keepBestAndBinClusterRest(cluster, keepIds = setOf(2L), nowMs = 5000L)
        assertEquals(TriageDecision.KEPT, engine.decisions[2L])
        assertEquals(TriageDecision.STAGED_BIN, engine.decisions[1L])
        assertEquals(TriageDecision.STAGED_BIN, engine.decisions[3L])
        assertEquals(2, engine.stagedBinCount)
        assertEquals(4_000_000L, engine.stagedBinBytes)
        assertEquals(4L, engine.currentItem?.id)

        engine = engine.undo().nextState
        assertNull(engine.decisions[1L])
        assertNull(engine.decisions[2L])
        assertNull(engine.decisions[3L])
        assertEquals(0, engine.stagedBinCount)
    }

    @Test
    fun `batchSetDecision bins multiple selected items in a single undoable action`() {
        val deck = sampleDeck(4)
        var engine = TriageSessionEngine(deck = deck)

        val res = engine.batchSetDecision(setOf(1L, 3L), TriageDecision.STAGED_BIN, nowMs = 9000L)
        engine = res.nextState
        assertEquals(TriageDecision.STAGED_BIN, engine.decisions[1L])
        assertEquals(TriageDecision.STAGED_BIN, engine.decisions[3L])
        assertEquals(2L, engine.currentItem?.id) // Skips already-decided item 1!
        assertEquals(2, engine.stagedBinCount)

        // Single undo reverts both batch items
        engine = engine.undo().nextState
        assertNull(engine.decisions[1L])
        assertNull(engine.decisions[3L])
        assertEquals(1L, engine.currentItem?.id)
        assertEquals(0, engine.stagedBinCount)
    }
}
