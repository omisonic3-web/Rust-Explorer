package com.example.filexplorer

import com.example.filexplorer.domain.usecase.BatchRenamePlanner
import com.example.filexplorer.domain.usecase.BatchRenamePlanner.Plan
import org.junit.Assert.*
import org.junit.Test

class BatchRenamePlannerTest {
    @Test fun `counter token is zero padded and extension preserved`() {
        val plan = BatchRenamePlanner.plan(listOf("a.jpg", "b.png", "c"), "IMG_{###}", start = 7) as Plan.Ok
        assertEquals(listOf("IMG_007.jpg", "IMG_008.png", "IMG_009"), plan.renames.map { it.second })
    }

    @Test fun `name token keeps original base name`() {
        val plan = BatchRenamePlanner.plan(listOf("report.pdf"), "{name}_final") as Plan.Ok
        assertEquals("report_final.pdf", plan.renames.single().second)
    }

    @Test fun `pattern without tokens gets a suffix for multiple files so names stay unique`() {
        val plan = BatchRenamePlanner.plan(listOf("a.txt", "b.txt"), "doc") as Plan.Ok
        assertEquals(listOf("doc_1.txt", "doc_2.txt"), plan.renames.map { it.second })
    }

    @Test fun `illegal and empty patterns are rejected`() {
        assertTrue(BatchRenamePlanner.plan(listOf("a"), "x/y") is Plan.Invalid)
        assertTrue(BatchRenamePlanner.plan(listOf("a"), "  ") is Plan.Invalid)
    }

    @Test fun `duplicate results are rejected`() {
        assertTrue(BatchRenamePlanner.plan(listOf("a.txt", "b.txt"), "{name}".replace("{name}", "same")) is Plan.Ok) // suffix logic keeps unique
        assertTrue(BatchRenamePlanner.plan(listOf("a.txt", "a.txt"), "{name}") is Plan.Invalid)
    }

    @Test fun `dotfiles keep their full name as base`() {
        val plan = BatchRenamePlanner.plan(listOf(".hidden"), "x_{#}") as Plan.Ok
        assertEquals("x_1", plan.renames.single().second)
    }
}
