package com.studysync.android

import org.json.JSONObject

internal data class SyllabusSubjectIdentity(val code: String, val title: String, val semester: Int)

internal fun JSONObject.syllabusIdentity() =
    SyllabusSubjectIdentity(text("code"), text("name"), optInt("semester"))

internal fun SyllabusCourse.findExisting(semester: Int, subjects: List<SyllabusSubjectIdentity>): SyllabusSubjectIdentity? {
    val exactCode = subjects.firstOrNull { it.code.trim().equals(code, ignoreCase = true) }
    if (exactCode != null) return exactCode
    val normalizedTitle = title.normalizedCourseTitle()
    return subjects.firstOrNull { it.semester == semester && it.title.normalizedCourseTitle() == normalizedTitle }
}

private val spaces = Regex("\\s+")
private fun String.normalizedCourseTitle() = trim().lowercase().replace(spaces, " ")
