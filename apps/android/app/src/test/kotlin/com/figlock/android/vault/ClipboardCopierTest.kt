package com.figlock.android.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private class FakeClipboard : ClipboardPort {
    var text: String? = null
    private val listeners = mutableListOf<() -> Unit>()

    override fun set(text: String) {
        this.text = text
        listeners.forEach { it() }
    }

    override fun clear() {
        text = null
        listeners.forEach { it() }
    }

    override fun onChanged(listener: () -> Unit) {
        listeners += listener
    }

    /** Another app, or the person, puts something on the clipboard. */
    fun copiedElsewhere(text: String) = set(text)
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
