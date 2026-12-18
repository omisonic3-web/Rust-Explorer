package com.example.filexplorer

import com.example.filexplorer.data.archive.ArchiveRepositoryImpl
import com.example.filexplorer.domain.model.ArchiveFormat
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()
    private val repo = ArchiveRepositoryImpl()

    @Test fun `zip round trip`() = runTest {
        val dir = tmp.newFolder("src"); File(dir, "a.txt").writeText("A"); File(dir, "sub").mkdirs(); File(dir, "sub/b.txt").writeText("B")
        val zip = File(tmp.root, "out.zip")
        assertTrue(repo.compress(listOf(dir.absolutePath), zip.absolutePath, ArchiveFormat.ZIP).isSuccess)
        val names = repo.listEntries(zip.absolutePath).getOrThrow().map { it.name }
        assertTrue("src/a.txt" in names && "src/sub/b.txt" in names)
        val dest = File(tmp.root, "dest")
        assertEquals(2, repo.extract(zip.absolutePath, dest.absolutePath, null).getOrThrow())
        assertEquals("B", File(dest, "src/sub/b.txt").readText())
    }

    @Test fun `selective extract only writes chosen entries`() = runTest {
        val f1 = tmp.newFile("one.txt").apply { writeText("1") }; val f2 = tmp.newFile("two.txt").apply { writeText("2") }
        val zip = File(tmp.root, "s.zip"); repo.compress(listOf(f1.absolutePath, f2.absolutePath), zip.absolutePath, ArchiveFormat.ZIP)
        val dest = File(tmp.root, "d")
        repo.extract(zip.absolutePath, dest.absolutePath, setOf("two.txt"))
        assertFalse(File(dest, "one.txt").exists()); assertTrue(File(dest, "two.txt").exists())
    }

    @Test fun `extract replaces an existing file with the complete archive entry`() = runTest {
        val source = tmp.newFile("source.txt").apply { writeText("new complete content") }
        val zip = File(tmp.root, "replace.zip")
        assertTrue(repo.compress(listOf(source.absolutePath), zip.absolutePath, ArchiveFormat.ZIP).isSuccess)

        val dest = File(tmp.root, "dest").apply { mkdirs() }
        File(dest, "source.txt").writeText("old content")
        assertEquals(1, repo.extract(zip.absolutePath, dest.absolutePath, null).getOrThrow())
        assertEquals("new complete content", File(dest, "source.txt").readText())
        assertTrue(dest.listFiles()!!.none { it.name.endsWith(".extracting") })
    }

    @Test fun `zip slip entries are rejected and nothing escapes`() = runTest {
        val evil = File(tmp.root, "evil.zip")
        ZipOutputStream(evil.outputStream()).use { it.putNextEntry(ZipEntry("../escaped.txt")); it.write("x".toByteArray()); it.closeEntry() }
        val dest = File(tmp.root, "safe")
        assertTrue(repo.extract(evil.absolutePath, dest.absolutePath, null).isFailure)
        assertFalse(File(tmp.root, "escaped.txt").exists())
    }

    @Test fun `absolute archive paths are rejected`() = runTest {
        val outside = File(tmp.root, "outside.txt")
        val evil = File(tmp.root, "absolute.zip")
        ZipOutputStream(evil.outputStream()).use {
            it.putNextEntry(ZipEntry(outside.absolutePath))
            it.write("must not escape".toByteArray())
            it.closeEntry()
        }
        val dest = File(tmp.root, "absolute-safe")
        assertTrue(repo.extract(evil.absolutePath, dest.absolutePath, null).isFailure)
        assertFalse(outside.exists())
    }

    @Test fun `failed compression preserves an existing destination archive`() = runTest {
        val destination = File(tmp.root, "existing.zip")
        destination.writeText("previous valid archive")

        val missingSource = File(tmp.root, "does-not-exist.txt")
        val result = repo.compress(listOf(missingSource.absolutePath), destination.absolutePath, ArchiveFormat.ZIP)

        assertTrue(result.isFailure)
        assertEquals("previous valid archive", destination.readText())
        assertTrue(tmp.root.listFiles()!!.none { it.name.endsWith(".creating") })
    }

    @Test fun `7z round trip`() = runTest {
        val f = tmp.newFile("data.txt").apply { writeText("seven") }
        val sz = File(tmp.root, "x.7z")
        assertTrue(repo.compress(listOf(f.absolutePath), sz.absolutePath, ArchiveFormat.SEVEN_Z).isSuccess)
        val dest = File(tmp.root, "o"); repo.extract(sz.absolutePath, dest.absolutePath, null).getOrThrow()
        assertEquals("seven", File(dest, "data.txt").readText())
    }
}
