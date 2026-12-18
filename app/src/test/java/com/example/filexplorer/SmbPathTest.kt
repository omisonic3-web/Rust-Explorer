package com.example.filexplorer

import com.example.filexplorer.data.remote.RemotePaths
import com.example.filexplorer.data.remote.toSmbPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmbPathTest {
    @Test fun `remote path becomes a backslash path relative to the share`() {
        assertEquals("", toSmbPath("/"))
        assertEquals("Docs\\My File.txt", toSmbPath("/Docs/My File.txt"))
    }

    @Test fun `traversal cannot leave the share`() {
        assertEquals("a\\b", toSmbPath("/a/../b/./"))
    }

    @Test fun `virtual paths use the generic remote scheme`() {
        val p = RemotePaths.build("acc1", "/x/y")
        assertTrue(p.startsWith("remote://"))
        assertEquals("acc1" to "/x/y", RemotePaths.parse(p))
        assertEquals("/x/y/z", RemotePaths.child("/x/y", "z"))
    }
}
