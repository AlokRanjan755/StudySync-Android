package com.studysync.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DsaiCatalogTest {
    @Test
    fun requiredCoursesFollowAllEightSemesters() {
        assertEquals(listOf(9, 9, 8, 9, 7, 5, 2, 1), DsaiCatalog.semesters.map { DsaiCatalog.required(it).size })
        assertEquals("Introduction to Finance", DsaiCatalog.required(3).single { it.code == "HS-L-07-C" }.title)
        assertEquals("Community Services (NSS / ISR Activities)", DsaiCatalog.required(4).single { it.code == "HS-L-08-C" }.title)
        assertEquals("CS-L-09-C", DsaiCatalog.required(7).single { it.title.startsWith("Internship") }.code)
        assertEquals("CS-L-10-C", DsaiCatalog.required(8).single().code)
    }

    @Test
    fun electiveBasketsUseOfficialCodesAndShareTheIksCode() {
        assertTrue((1..5).all { DsaiCatalog.options(it).isEmpty() })
        assertEquals(24, DsaiCatalog.options(6).count { it.code.startsWith("PE-") })
        assertEquals(20, DsaiCatalog.options(6).count { it.code.startsWith("OE-") })
        assertEquals(5, DsaiCatalog.options(7).count { it.code == "HS-L-12-C" })
        assertTrue(DsaiCatalog.options(8).isEmpty())
    }

    @Test
    fun importableRowsFitTheSubjectSchema() {
        val required = DsaiCatalog.semesters.flatMap(DsaiCatalog::required)
        assertEquals(required.size, required.distinctBy { it.code }.size)
        val rows = required + DsaiCatalog.semesters.flatMap(DsaiCatalog::options)
        assertTrue(rows.all { it.code.matches(Regex("[A-Z]{2}-L-[0-9]{2}-[CE]")) })
        assertTrue(rows.all { it.title.length in 1..100 && it.credits > 0 })
        assertFalse(rows.any { it.code.startsWith("MD-") })
    }

    @Test
    fun syllabusImportsKeepManuallyCreatedCoursesAndDoNotMoveExistingCodes() {
        val course = DsaiCatalog.required(2).single { it.code == "CS-L-02-C" }
        val manuallyAdded = SyllabusSubjectIdentity("CS204", " data  structures ", 2)
        val officialCodeInAnotherTerm = SyllabusSubjectIdentity("cs-l-02-c", "Data Structures", 3)
        assertEquals(manuallyAdded, course.findExisting(2, listOf(manuallyAdded)))
        assertNull(course.findExisting(3, listOf(manuallyAdded)))
        assertEquals(officialCodeInAnotherTerm, course.findExisting(2, listOf(manuallyAdded, officialCodeInAnotherTerm)))
    }
}
