package com.example.filexplorer

import com.example.filexplorer.data.ops.FileTransferEngine
import com.example.filexplorer.domain.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileTransferEngineTest {
    @get:Rule val tmp = TemporaryFolder()
    private val engine = FileTransferEngine()
    private val notPaused = MutableStateFlow(false)

    private suspend fun run(type: TransferType, src: List<File>, dest: File, decision: ConflictDecision = ConflictDecision.SKIP, asked: MutableList<Conflict> = mutableListOf()) =
        engine.execute(TransferRequest(type, src.map { it.absolutePath }, dest.absolutePath), notPaused,
            resolver = { asked += it; ConflictResolution(decision, applyToAll = true) }, onProgress = {})

    @Test fun `copy creates target and keeps source`() = runTest {
        val src = tmp.newFile("a.txt").apply { writeText("hello") }
        val dst = tmp.newFolder("dst")
        val r = run(TransferType.COPY, listOf(src), dst)
        assertEquals("hello", File(dst, "a.txt").readText()); assertTrue(src.exists()); assertEquals(1, r.completed.size)
    }

    @Test fun `move removes source`() = runTest {
        val src = tmp.newFile("a.txt").apply { writeText("x") }
        val dst = tmp.newFolder("dst")
        run(TransferType.MOVE, listOf(src), dst)
        assertFalse(src.exists()); assertTrue(File(dst, "a.txt").exists())
    }

    @Test fun `keep both creates a numbered copy`() = runTest {
        val src = tmp.newFile("a.txt").apply { writeText("new") }
        val dst = tmp.newFolder("dst"); File(dst, "a.txt").writeText("old")
        run(TransferType.COPY, listOf(src), dst, ConflictDecision.KEEP_BOTH)
        assertEquals("old", File(dst, "a.txt").readText()); assertEquals("new", File(dst, "a (1).txt").readText())
    }

    @Test fun `replace overwrites and skip leaves target`() = runTest {
        val src = tmp.newFile("a.txt").apply { writeText("new") }
        val dst = tmp.newFolder("dst"); File(dst, "a.txt").writeText("old")
        run(TransferType.COPY, listOf(src), dst, ConflictDecision.SKIP)
        assertEquals("old", File(dst, "a.txt").readText())
        run(TransferType.COPY, listOf(src), dst, ConflictDecision.REPLACE)
        assertEquals("new", File(dst, "a.txt").readText())
    }

    @Test fun `apply to all asks only once`() = runTest {
        val a = tmp.newFile("a.txt"); val b = tmp.newFile("b.txt")
        val dst = tmp.newFolder("dst"); File(dst, "a.txt").writeText("1"); File(dst, "b.txt").writeText("2")
        val asked = mutableListOf<Conflict>()
        run(TransferType.COPY, listOf(a, b), dst, ConflictDecision.SKIP, asked)
        assertEquals(1, asked.size)
    }

    @Test fun `copying a file onto itself never destroys it`() = runTest {
        val src = tmp.newFile("a.txt").apply { writeText("keep") }
        run(TransferType.COPY, listOf(src), src.parentFile!!, ConflictDecision.REPLACE)   // even a REPLACE decision must not delete the source
        assertEquals("keep", src.readText()); assertEquals("keep", File(src.parentFile, "a (1).txt").readText())
    }

    @Test fun `folder cannot be copied into itself`() = runTest {
        val dir = tmp.newFolder("d"); File(dir, "f.txt").writeText("x")
        val inner = File(dir, "sub").apply { mkdirs() }
        val r = run(TransferType.COPY, listOf(dir), inner)
        assertEquals(1, r.failed.size); assertEquals(0, r.completed.size)
    }

    @Test fun `folders merge and only conflicting files are asked`() = runTest {
        val src = tmp.newFolder("s"); File(src, "x.txt").writeText("sx"); File(src, "y.txt").writeText("sy")
        val dstRoot = tmp.newFolder("dst"); val existing = File(dstRoot, "s").apply { mkdirs() }; File(existing, "x.txt").writeText("dx")
        val asked = mutableListOf<Conflict>()
        run(TransferType.COPY, listOf(src), dstRoot, ConflictDecision.SKIP, asked)
        assertEquals(1, asked.size); assertEquals("dx", File(existing, "x.txt").readText()); assertEquals("sy", File(existing, "y.txt").readText())
    }
    @Test fun `move merge keeps source folder when a child is skipped`() = runTest {
        val src = tmp.newFolder("source")
        File(src, "conflict.txt").writeText("source version")
        val dstRoot = tmp.newFolder("destination")
        val dst = File(dstRoot, "source").apply { mkdirs() }
        File(dst, "conflict.txt").writeText("destination version")

        val result = run(TransferType.MOVE, listOf(src), dstRoot, ConflictDecision.SKIP)

        assertTrue("Skipped source file must remain available", src.exists())
        assertEquals("source version", File(src, "conflict.txt").readText())
        assertEquals("destination version", File(dst, "conflict.txt").readText())
        assertTrue("Incomplete folder move must be reported", result.failed.isNotEmpty())
        assertFalse("Incomplete folder must not be reported as completed",
            result.completed.any { it.first == src.absolutePath })
    }

}
