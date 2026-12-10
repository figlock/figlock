package com.figlock.android.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private class FakeClipboard : ClipboardPort {
    var text: String? = null
    var tag: String? = null
    var readable = true

    override fun set(
        text: String,
        tag: String,
    ) {
        this.text = text
        this.tag = tag
    }

    override fun clear() {
        text = null
        tag = null
    }

    override fun owner(tag: String): ClipOwner =
        when {
            !readable -> ClipOwner.Unknown
            this.tag == tag -> ClipOwner.Ours
            else -> ClipOwner.SomeoneElse
        }

    /** Another app, or the person, puts something on the clipboard, with a label or without. */
    fun copiedElsewhere(
        text: String,
        label: String? = "someone-else",
    ) {
        this.text = text
        tag = label
    }
}

class ClipboardCopierTest {
    private val clock = FakeScheduler()
    private val board = FakeClipboard()
    private val copier = ClipboardCopier(board, clock)

    @Test
    fun clearsThirtySecondsAfterTheCopy() {
        copier.copy("generated-value", "row")
        assertEquals("generated-value", board.text)
        assertEquals("row", copier.copiedKey)
        clock.advance(29_999)
        assertEquals("generated-value", board.text)
        clock.advance(1)
        assertNull(board.text)
        assertNull(copier.copiedKey)
    }

    @Test
    fun aNewerCopyRestartsTheThirtySeconds() {
        copier.copy("one", "a")
        clock.advance(20_000)
        copier.copy("two", "b")
        clock.advance(20_000)
        assertEquals("two", board.text)
        clock.advance(10_000)
        assertNull(board.text)
    }

    @Test
    fun somethingCopiedElsewhereIsLeftAlone() {
        copier.copy("generated-value", "row")
        board.copiedElsewhere("the person's own text")
        clock.advance(30_000)
        assertEquals("the person's own text", board.text)
        assertNull(copier.copiedKey)
    }

    @Test
    fun somethingCopiedElsewhereWithoutALabelIsLeftAlone() {
        copier.copy("generated-value", "row")
        board.copiedElsewhere("the person's own text", label = null)
        clock.advance(30_000)
        assertEquals("the person's own text", board.text)
    }

    @Test
    fun anUnreadableClipboardIsClearedAnyway() {
        copier.copy("generated-value", "row")
        board.copiedElsewhere("the person's own text")
        board.readable = false
        clock.advance(30_000)
        assertNull(board.text)
    }

    @Test
    fun aCopyRightAfterAClearStillGetsItsOwnClear() {
        copier.copy("one", "a")
        clock.advance(30_000)
        copier.copy("two", "b")
        assertEquals("two", board.text)
        clock.advance(30_000)
        assertNull(board.text)
    }

    @Test
    fun lockingClearsAtOnceAndTheTimerDoesNotFireTwice() {
        copier.copy("generated-value", "row")
        copier.clearNow()
        assertNull(board.text)
        board.copiedElsewhere("later")
        clock.advance(60_000)
        assertEquals("later", board.text)
    }

    @Test
    fun clearingWithNothingCopiedTouchesNothing() {
        board.copiedElsewhere("keep me")
        copier.clearNow()
        assertEquals("keep me", board.text)
    }
}
