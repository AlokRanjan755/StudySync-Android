package com.studysync.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyllabusCatalogTest {
    @Test
    fun cseRequiredCoursesFollowAllEightSemesters() {
        assertEquals(listOf(9, 9, 8, 9, 7, 5, 2, 1), CseCatalog.semesters.map { CseCatalog.required(it).size })
        assertEquals("Discrete Mathematics", CseCatalog.required(3).single { it.code == "MA-L-04-C" }.title)
        assertEquals("Graph Theory", CseCatalog.required(4).single { it.code == "MA-L-06-C" }.title)
        assertEquals(2, CseCatalog.required(4).single { it.code == "MA-L-06-C" }.credits)
        assertEquals("Computer Vision", CseCatalog.required(5).single { it.code == "CS-L-16-C" }.title)
        assertEquals("Compiler Design", CseCatalog.required(6).single { it.code == "CS-L-20-C" }.title)
        assertEquals("CS-L-23-C", CseCatalog.required(7).single { it.title.startsWith("Internship") }.code)
        assertEquals("CS-L-24-C", CseCatalog.required(8).single().code)
    }

    @Test
    fun eceRequiredCoursesFollowAllEightSemesters() {
        assertEquals(listOf(9, 9, 8, 9, 7, 5, 2, 1), EceCatalog.semesters.map { EceCatalog.required(it).size })
        assertEquals("Introduction to AI & ML", EceCatalog.required(2).single { it.code == "DA-L-02-C" }.title)
        assertEquals("Electronic Circuit-1", EceCatalog.required(3).single { it.code == "EC-L-07-C" }.title)
        assertEquals("Applied Antenna Engineering", EceCatalog.required(4).single { it.code == "EC-L-11-C" }.title)
        assertEquals("VLSI Design and IC Technology", EceCatalog.required(5).single { it.code == "EC-L-19-C" }.title)
        assertEquals(
            "Microwave, mmWave & RFIC for Emerging Technologies",
            EceCatalog.required(6).single { it.code == "EC-L-22-C" }.title,
        )
        assertEquals("EC-L-26-C", EceCatalog.required(7).single { it.title.startsWith("Internship") }.code)
        assertEquals("EC-L-27-C", EceCatalog.required(8).single().code)
    }

    @Test
    fun cseAndEceElectivesUseOfficialCodesAndBranchSpecificBaskets() {
        for (catalog in listOf(CseCatalog, EceCatalog)) {
            assertTrue((1..5).all { catalog.options(it).isEmpty() })
            assertEquals(24, catalog.options(6).count { it.code.startsWith("PE-") })
            assertEquals(20, catalog.options(6).count { it.code.startsWith("OE-") })
            assertEquals(5, catalog.options(7).count { it.code == "HS-L-12-C" })
            assertTrue(catalog.options(8).isEmpty())
        }
        assertEquals(
            "Generative AI and Large Language Models",
            CseCatalog.options(6).single { it.code == "PE-L-06-E" }.title,
        )
        assertEquals(
            "Wireless and Mobile Communication",
            EceCatalog.options(6).single { it.code == "PE-L-01-E" }.title,
        )
    }

    @Test
    fun cseAndEceRowsFitTheSubjectSchema() {
        for (catalog in listOf(CseCatalog, EceCatalog)) {
            val required = catalog.semesters.flatMap(catalog::required)
            assertEquals(required.size, required.distinctBy { it.code }.size)
            val rows = required + catalog.semesters.flatMap(catalog::options)
            assertTrue(rows.all { it.code.matches(Regex("[A-Z]{2}-L-[0-9]{2}-[CE]")) })
            assertTrue(rows.all { it.title.length in 1..100 && it.credits > 0 })
            assertFalse(rows.any { it.code.startsWith("MD-") })
        }
    }

    @Test
    fun profileBranchResolvesAndIsolatesBranchCourses() {
        assertEquals(SyllabusBranch.CSE, SyllabusBranch.fromProfile("B.Tech", "CSE"))
        assertEquals(
            SyllabusBranch.CSE,
            SyllabusBranch.fromProfile("B.Tech (CSE)", "Computer Science and Engineering"),
        )
        assertEquals(SyllabusBranch.ECE, SyllabusBranch.fromProfile("B.Tech", "ECE"))
        assertEquals(
            SyllabusBranch.ECE,
            SyllabusBranch.fromProfile("B.Tech (ECE)", "Electronics and Communication Engineering"),
        )
        assertEquals(
            SyllabusBranch.DSAI,
            SyllabusBranch.fromProfile("B.Tech (DSAI)", "Data Science and Artificial Intelligence"),
        )
        // Updating the branch in profile overrides an older programme string.
        assertEquals(SyllabusBranch.ECE, SyllabusBranch.fromProfile("B.Tech (CSE)", "ECE"))
        assertNull(SyllabusBranch.fromProfile("B.Tech (CSE)", "Mechanical Engineering"))

        val cseRequiredCodes = SyllabusBranch.CSE.catalog.semesters
            .flatMap(SyllabusBranch.CSE.catalog::required)
            .mapTo(mutableSetOf()) { it.code }
        assertTrue("CS-L-20-C" in cseRequiredCodes)
        assertFalse("EC-L-19-C" in cseRequiredCodes)
        assertFalse("DA-L-12-C" in cseRequiredCodes)
    }

    @Test
    fun activeSemesterClampsToEightSemesters() {
        assertEquals(1, clampSemester(0))
        assertEquals(5, clampSemester(5))
        assertEquals(8, clampSemester(12))
    }
}
