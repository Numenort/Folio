package com.folio.files.engine

import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ContentSearchEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun grepFindsLinesWithLineNumbersSupportsRegexAndSkipsBinaries() = runTest {
        val root = tempFolder.newFolder("grep_root")
        val sub = File(root, "notes").apply { mkdirs() }

        File(root, "app.log").writeText(
            "INFO startup complete\nERROR failed to connect timeout=300ms\nINFO retry ok\nERROR timeout=500ms\n"
        )
        File(sub, "memo.md").writeText("# Folio\n这是一个中文搜索测试：timeout=120ms\n")
        // Binary blob containing NUL bytes + the word "timeout" -> must be skipped cleanly!
        val bin = ByteArray(100) { 0 }.also { arr ->
            "timeout=999ms".toByteArray().copyInto(arr, destinationOffset = 20)
        }
        File(root, "blob.dat").writeBytes(bin)

        // Plain case-insensitive search
        val plain = ContentSearchEngine.searchContent(
            rootPath = root.absolutePath,
            query = "TIMEOUT",
            caseSensitive = false,
            useRegex = false
        ).last()

        assertEquals(2, plain.results.size)
        val logHit = plain.results.first { it.node.name == "app.log" }
        assertEquals(2, logHit.totalHits)
        assertEquals(listOf(2, 4), logHit.snippets.map { it.lineNumber })

        val mdHit = plain.results.first { it.node.name == "memo.md" }
        assertEquals(1, mdHit.totalHits)
        assertEquals(2, mdHit.snippets[0].lineNumber)

        // Regex search matching timeout=\d{3}ms
        val regexRes = ContentSearchEngine.searchContent(
            rootPath = root.absolutePath,
            query = "timeout=[0-9]{3}ms",
            caseSensitive = true,
            useRegex = true
        ).last()
        assertEquals(2, regexRes.results.size)
        assertTrue(regexRes.results.none { it.node.name == "blob.dat" })
    }
}
