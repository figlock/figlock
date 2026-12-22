package com.figlock.android.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemDraftTest {
    private fun stored(
        kind: ItemKind,
        fields: Map<String, String>,
        secrets: List<String> = emptyList(),
    ) = VaultItem("1".repeat(32), kind, 0L, fields, secrets)

    private fun ItemDraft.written() = changes().associate { it.name to it.value }

    @Test
    fun aNewLoginWritesOnlyWhatWasFilledIn() {
        val draft =
            ItemDraft
                .new(ItemKind.Login)
                .copy(title = "  Example Mail ")
                .withValue("username", "ada")
                .withValue("password", "generated-secret")
        assertEquals(
            mapOf("title" to "Example Mail", "username" to "ada", "password" to "generated-secret"),
            draft.written(),
        )
        assertEquals(3, draft.newItemFields().size)
    }

    @Test
    fun anUntouchedEditWritesNothing() {
        val item =
            stored(
                ItemKind.Login,
                mapOf("title" to "Example", "username" to "ada", "tags/work" to "1"),
                listOf("password"),
            )
        assertTrue(ItemDraft.editing(item).changes().isEmpty())
    }

    @Test
    fun anEmptySecretFieldKeepsTheStoredSecretUnlessRemovalWasChosen() {
        val item = stored(ItemKind.Login, mapOf("title" to "Example"), listOf("password"))
        val editing = ItemDraft.editing(item)
        assertTrue(editing.changes().isEmpty())
        assertEquals(mapOf("password" to null), editing.copy(removedSecrets = setOf("password")).written())
        assertEquals(mapOf("password" to "generated-new"), editing.withValue("password", "generated-new").written())
    }

    @Test
    fun emptyingATextFieldRemovesIt() {
        val item = stored(ItemKind.Login, mapOf("title" to "Example", "username" to "ada"))
        assertEquals(mapOf("username" to null), ItemDraft.editing(item).withValue("username", "  ").written())
    }

    @Test
    fun aNoteKeepsItsBodyAsTyped() {
        val written =
            ItemDraft
                .new(
                    ItemKind.Note,
                ).copy(title = "Wifi")
                .withValue("body", "  line one\n  line two  ")
                .written()
        assertEquals("  line one\n  line two  ", written["body"])
    }

    @Test
    fun tagsAreLowercasedDeduplicatedAndDiffedAgainstTheStoredOnes() {
        val item = stored(ItemKind.Login, mapOf("title" to "Example", "tags/old" to "1", "tags/keep" to "1"))
        val draft = ItemDraft.editing(item).copy(tagsText = "Keep, NEW #new, keep")
        assertEquals(listOf("keep", "new"), draft.tags)
        assertEquals(mapOf("tags/new" to "1", "tags/old" to null), draft.written())
    }

    @Test
    fun editingShowsSavedTagsAsFinishedChips() {
        val item = stored(ItemKind.Login, mapOf("title" to "Example", "tags/b" to "1", "tags/a" to "1"))
        assertEquals("a, b, ", ItemDraft.editing(item).tagsText)
    }

    @Test
    fun aSeparatorTurnsTheTypedTagIntoAChipAndTheRestStaysPending() {
        // What the field reports as the person types "work, ma": the pending text after each keystroke.
        var draft = ItemDraft.new(ItemKind.Login)
        var shown = ""
        for (key in "work, ma") {
            draft = draft.typingTag(shown + key)
            shown = draft.pendingTag
        }
        assertEquals(listOf("work"), draft.finishedTags)
        assertEquals("ma", draft.pendingTag)
    }

    @Test
    fun aSpaceAndAHashAlsoFinishATag() {
        val draft = ItemDraft.new(ItemKind.Login).typingTag("one two #three ")
        assertEquals(listOf("one", "two", "three"), draft.finishedTags)
        assertEquals("", draft.pendingTag)
    }

    @Test
    fun aPastedListBecomesChipsWithoutRepeats() {
        val draft = ItemDraft.new(ItemKind.Login).typingTag("Work, mail, work, ho")
        assertEquals(listOf("work", "mail"), draft.finishedTags)
        assertEquals("ho", draft.pendingTag)
    }

    @Test
    fun removingAChipKeepsTheOthersAndThePendingText() {
        val draft = ItemDraft.new(ItemKind.Login).typingTag("a, b, c, d").removeTag("b")
        assertEquals(listOf("a", "c"), draft.finishedTags)
        assertEquals("d", draft.pendingTag)
    }

    @Test
    fun finishingTheTypedTagMakesItAChip() {
        val draft = ItemDraft.new(ItemKind.Login).typingTag("a, bee").finishPendingTag()
        assertEquals(listOf("a", "bee"), draft.finishedTags)
        assertEquals("", draft.pendingTag)
        assertEquals(draft.tags, draft.finishedTags)
    }

    @Test
    fun aTagWithOtherCharactersIsNotValid() {
        assertTrue(ItemDraft.isValidTag("fine-tag_1"))
        assertTrue(!ItemDraft.isValidTag("bad!"))
        assertTrue(!ItemDraft.isValidTag("a".repeat(41)))
    }

    @Test
    fun websitesAreWrittenRemovedAndLeftAloneByTheirIds() {
        val item = stored(ItemKind.Login, mapOf("title" to "Example", "url/aaa" to "one.test", "url/bbb" to "two.test"))
        val draft = ItemDraft.editing(item)
        val changed =
            draft.copy(
                urls =
                    listOf(
                        DraftEntry("aaa", value = "one.test", isNew = false),
                        DraftEntry("ccc", value = " three.test "),
                    ),
            )
        assertEquals(mapOf("url/ccc" to "three.test", "url/bbb" to null), changed.written())
    }

    @Test
    fun environmentVariablesAreSecretsAndDroppedRowsAreRemoved() {
        val item = stored(ItemKind.Env, mapOf("title" to "Prod"), listOf("env/API_KEY", "env/OLD_ONE"))
        val draft = ItemDraft.editing(item)
        assertEquals(listOf("API_KEY", "OLD_ONE"), draft.env.map { it.name })
        val changed =
            draft.copy(
                env =
                    draft.env.filter { it.name == "API_KEY" } + DraftEntry("n1", "NEW_ONE", "generated-value"),
            )
        assertEquals(mapOf("env/NEW_ONE" to "generated-value", "env/OLD_ONE" to null), changed.written())
    }

    @Test
    fun customFieldsWriteANameAndASecretValueAndRemoveBoth() {
        val item =
            stored(
                ItemKind.Login,
                mapOf("title" to "Example", "custom/abc/name" to "Recovery"),
                listOf("custom/abc/value"),
            )
        val draft = ItemDraft.editing(item)
        assertEquals("Recovery", draft.custom.single().name)
        assertEquals(
            mapOf("custom/abc/name" to null, "custom/abc/value" to null),
            draft.copy(custom = emptyList()).written(),
        )
        val added =
            ItemDraft
                .new(
                    ItemKind.Login,
                ).copy(title = "x", custom = listOf(DraftEntry("zzz", "Pin", "generated-pin")))
        assertEquals("generated-pin", added.written()["custom/zzz/value"])
        assertEquals("Pin", added.written()["custom/zzz/name"])
    }

    @Test
    fun problemsAreReportedInOrder() {
        val blank = ItemDraft.new(ItemKind.Login)
        assertEquals(DraftProblem.NeedsTitle, blank.problem)
        assertEquals(DraftProblem.BadTag, blank.copy(title = "x", tagsText = "bad tag!").problem)
        assertEquals(DraftProblem.BadTag, blank.copy(title = "x", tagsText = "a".repeat(41)).problem)
        assertNull(blank.copy(title = "x", tagsText = "fine-tag_1").problem)
        val env = ItemDraft.new(ItemKind.Env).copy(title = "x")
        assertEquals(DraftProblem.BadVariableName, env.copy(env = listOf(DraftEntry("1", "lower", "v"))).problem)
        assertEquals(
            DraftProblem.DuplicateVariable,
            env.copy(env = listOf(DraftEntry("1", "A", "v"), DraftEntry("2", "A", "v"))).problem,
        )
        assertEquals(DraftProblem.NeedsVariableValue, env.copy(env = listOf(DraftEntry("1", "A", ""))).problem)
        assertNull(env.copy(env = listOf(DraftEntry("1", "A_B1", "v"))).problem)
        assertEquals(
            DraftProblem.NeedsCustomName,
            blank.copy(title = "x", custom = listOf(DraftEntry("1", "", "v"))).problem,
        )
    }

    @Test
    fun newSuffixesUseOnlyLowercaseLettersAndDigits() {
        repeat(50) { assertTrue(ItemDraft.newSuffix().matches(Regex("[a-z0-9]{8}"))) }
    }

    @Test
    fun everyKindHasTheFieldsOfTheSchema() {
        assertEquals(listOf("username", "password", "totp"), ItemDraft.fieldsFor(ItemKind.Login).map { it.name })
        assertEquals(listOf("body"), ItemDraft.fieldsFor(ItemKind.Note).map { it.name })
        assertTrue(ItemDraft.fieldsFor(ItemKind.Env).isEmpty())
        assertEquals(
            listOf("private_key", "public_key", "passphrase"),
            ItemDraft.fieldsFor(ItemKind.Ssh).map { it.name },
        )
    }

    private fun file(
        id: String,
        size: Int = 4,
    ) = DraftFile(id, "$id.txt", "text/plain", ByteArray(size) { 7 })

    @Test
    fun anAttachedFileIsWrittenAsNameMimeAndBase64Data() {
        val (draft, failure) = ItemDraft.new(ItemKind.Document).copy(title = "Scan").attach(file("abc"))
        assertNull(failure)
        val written = draft.written()
        assertEquals("abc.txt", written["file/abc/name"])
        assertEquals("text/plain", written["file/abc/mime"])
        assertEquals("BwcHBw==", written["file/abc/data"])
    }

    @Test
    fun aFileOverTheLimitOrAnNinthFileIsRefused() {
        val doc = ItemDraft.new(ItemKind.Document)
        assertEquals(AttachFailure.TooLarge, doc.attach(file("big", ItemDraft.MAX_FILE_BYTES + 1)).second)
        assertNull(doc.attach(file("max", ItemDraft.MAX_FILE_BYTES)).second)
        var full = doc
        repeat(ItemDraft.MAX_FILES) { full = full.attach(file("f$it")).first }
        assertEquals(ItemDraft.MAX_FILES, full.files.size)
        val (same, failure) = full.attach(file("extra"))
        assertEquals(AttachFailure.TooMany, failure)
        assertEquals(full, same)
    }

    @Test
    fun storedFilesStayUnlessRemovedAndRemovalDropsAllThreeFields() {
        val item =
            stored(
                ItemKind.Document,
                mapOf("title" to "Scan", "file/abc/name" to "a.pdf", "file/abc/mime" to "application/pdf"),
                listOf("file/abc/data"),
            )
        val draft = ItemDraft.editing(item)
        assertEquals(listOf("abc"), draft.files.map { it.id })
        assertTrue(draft.changes().isEmpty())
        val removed = draft.copy(files = emptyList()).written()
        assertEquals(
            mapOf("file/abc/name" to null, "file/abc/mime" to null, "file/abc/data" to null),
            removed,
        )
    }

    @Test
    fun theFilesOfAnItemListedByName() {
        val item =
            stored(
                ItemKind.Document,
                mapOf("file/b/name" to "b.txt", "file/a/name" to "a.txt", "file/a/mime" to "text/plain"),
                listOf("file/a/data", "file/b/data"),
            )
        assertEquals(listOf("a", "b"), item.files.map { it.id })
        assertEquals("text/plain", item.files[0].mime)
        assertTrue(item.textSecretFields.isEmpty())
    }

    @Test
    fun aNewFileIdIsFreshAndSchemaShaped() {
        val draft = ItemDraft.new(ItemKind.Document).attach(file("abc")).first
        repeat(30) {
            val id = draft.newFileId()
            assertTrue(id.matches(Regex("[a-z0-9]{8}")))
            assertTrue(id != "abc")
        }
    }

    @Test
    fun anEmptyFieldReportedByTheFormIsNotAnEdit() {
        val start = ItemDraft.new(ItemKind.Login)
        assertTrue(start.withValue("username", "").sameEditsAs(start))
        assertTrue(!start.withValue("username", "ada").sameEditsAs(start))
        assertTrue(!start.withValue("username", "ada").withValue("username", "").sameEditsAs(start.copy(title = "x")))
    }
}
