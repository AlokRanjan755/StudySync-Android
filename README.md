# StudySync for Android

A native Kotlin and Jetpack Compose app for the existing StudySync student workspace. It shares the web service's academic records and uses a separate, temporary sample workspace for offline exploration.

## Open and run

Open this directory in Android Studio Rabbit 2 (2026.2.2). Select the `app` configuration and run it on an Android 8.0 or newer device. The project uses Gradle 9.6, the Android 37 SDK, and the Android Studio bundled JDK.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

The debug APK is assembled at `app/build/outputs/apk/debug/app-debug.apk`. The debug build uses the local debug signing key.

## Workspace

- **Today** shows attendance, current coursework, the day's classes and study sessions, and upcoming deadlines.
- **Academics** contains subjects, attendance with historical totals, assignments, recurring timetable classes, and exams.
- **Study** contains editable sessions, plan generation, and personal events in a list.
- **More** contains the profile, preferences, notices, clubs, and the campus event list. Campus publishing requires the existing administrator role. Search and notifications are available from the top bar.
- The Android app omits the calendar, resource library, and college overview. The original web code and database schema are separate from this project.

The sign-in screen connects to `https://studysync-vercel.vercel.app` for email/password sign-in and account creation. Email/password authentication and data sync depend on that service being reachable. The browser-based Google sign-in callback would need a native session exchange on the server to work in the Android app.

**Explore sample workspace** opens local synthetic data. Sample changes are temporary and cleared when you leave the sample or the app process ends. Account records are written to the service.

## IIIT-NR DSAI curriculum

The profile asks for the current semester. During registration, choose **IIIT-NR B.Tech DSAI · 2025 onward** to open the matching syllabus after setup. Existing students can switch their current semester in **More → Profile**, or browse a past or future semester in **Academics**.

In **Academics → Subjects → View DSAI syllabus**, choose a semester to see course codes, credits, and the lecture, tutorial, practical, and scholarly engagement breakdown. Add the missing required subjects together and choose from the elective offerings individually. Add the actual multidisciplinary minor course manually once it is assigned. An existing course code stays in its original semester and keeps its attendance history.

Subjects and attendance can be viewed by semester. Today shows the current semester's attendance. Imported subjects start with empty attendance logs, and recorded sessions and historical totals contribute to the selected semester's figures. Subject and workspace attendance targets are configurable. The syllabus provides course contact structures and gives no general minimum attendance percentage.

Catalog source is *B.Tech DSAI Syllabus Book (2025), Dr. SPM IIIT-NR*, pages 11–14 and 78–80. The app follows the semester scheme for course codes where the detailed headings disagree. The Semester 7 heading gives 19 credits and the table totals 18, so the app shows the published credits per course and omits the disputed semester total.

## Design

White (`#FFFFFF`) is the canvas, black (`#000000`) is the interface ink, and orange (`#FF622E`) marks primary actions and progress. Black labels on the orange buttons provide a computed contrast ratio of approximately 7.04:1. Soft neutral edges add depth to raised and recessed surfaces. A brief notebook animation and short native screen transitions follow Android's animation-duration setting.

Design direction adapted from [unslop by Damir Sokolovsky](https://heydamir.design/unslop), CC BY 4.0. The app draws its notebook illustration locally. Higgsfield Sunburst declined the attempted animation job because the account plan does not support it.

## Defensive verification

The Android client connects only to the configured HTTPS origin, disables redirects and automatic retries, and bounds request and response sizes. It stores only the active session using an Android Keystore key and app-private storage excluded from backup and device transfer. The service still enforces authorization for every synced record.

The defensive review used the Claude-Red lab's API, auth, dependency, and reporting guidance for the native changes. Regression tests cover URL and session-cookie scoping, expiry and persistence policy, date handling around daylight saving changes, curriculum integrity, and attendance calculations. The source was checked with Android Lint and Gitleaks. The account flows against the live service could not be verified because its HTTPS connection failed in this environment. The build uses fixed direct dependency versions, with two Compose preview artifacts resolved by the installed tooling. A current advisory feed and physical devices were outside this local check.

No store listing or public deployment was created.
