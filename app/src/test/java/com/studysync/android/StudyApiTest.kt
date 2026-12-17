package com.studysync.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyApiTest {
    @Test
    fun buildsApiUrlsOnTheProductionHttpsOrigin() {
        assertEquals(
            "https://studysync-vercel.vercel.app/api/workspace",
            studyEndpoint("/workspace", "GET"),
        )
        assertEquals(
            "https://studysync-vercel.vercel.app/api/timetable?allowOverlap=true",
            studyEndpoint("/timetable?allowOverlap=true", "POST"),
        )
        assertThrows(IllegalArgumentException::class.java) {
            studyEndpoint("/workspace?allowOverlap=true", "GET")
        }
    }

    @Test
    fun storesOnlyAScopedSecureHttpOnlySessionCookie() {
        val futureExpiry = "Expires=Tue, 01 Jan 2097 00:00:00 GMT"
        val attributes = "Path=/; Secure; HttpOnly; $futureExpiry"
        val cookie = "__Host-studysync=header.payload.signature"

        assertEquals("header.payload.signature", parseSessionCookie("$cookie; $attributes")?.token)
        assertNull(parseSessionCookie("$cookie; Path=/; Secure; $futureExpiry"))
        assertNull(parseSessionCookie("$cookie; Path=/; HttpOnly; $futureExpiry"))
        assertNull(parseSessionCookie("$cookie; $attributes; Domain=studysync-vercel.vercel.app"))
        assertNull(parseSessionCookie("theme=paper; $attributes"))
    }

    @Test
    fun resumesOnlyUnexpiredPersistentSessions() {
        val cookie = "__Host-studysync=header.payload.signature; Path=/; Secure; HttpOnly"
        assertNull(parseSessionCookie(cookie))
        assertNull(parseSessionCookie("$cookie; Expires=Thu, 01 Jan 1970 00:00:00 GMT"))
        assertNotNull(parseSessionCookie("$cookie; Max-Age=3600"))
    }

    @Test
    fun detectsPasswordFailuresWithoutTriggeringOnNetworkErrors() {
        assertTrue(isPasswordFailure(401, "Email or password is incorrect"))
        assertTrue(isPasswordFailure(422, "Current password is incorrect"))
        assertTrue(isPasswordFailure(422, "Invalid input", mapOf("password" to "Use at least 10 characters")))
        assertFalse(isPasswordFailure(0, "Couldn't reach StudySync"))
        assertFalse(isPasswordFailure(422, "Invalid email", mapOf("email" to "Enter a valid email")))
    }
}
