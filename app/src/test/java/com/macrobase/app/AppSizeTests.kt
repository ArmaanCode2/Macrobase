package com.macrobase.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Phase 6 step 17: the app users install leaves out what only emulators need; the debug app keeps it. */
class AppSizeTests {

    private val build = listOf(File("build.gradle.kts"), File("app/build.gradle.kts"))
        .first { it.isFile && it.readText().contains("buildTypes {") }.readText().replace("\r\n", "\n")

    /** The block of [name] in buildTypes, up to the next one. */
    private fun buildType(name: String): String =
        build.substringAfter("    buildTypes {\n").substringBefore("\n    }\n").substringAfter("        $name {\n").substringBefore("\n        }\n")

    @Test
    fun onlyThePhoneProcessorsAreInTheReleaseAndTheFastApp() {
        // A line of its own, so one that is commented out does not count
        assertTrue(buildType("release").lines().any { it.trim() == "ndk { abiFilters += listOf(\"arm64-v8a\", \"armeabi-v7a\") }" })
        assertTrue("fast copies release", buildType("create(\"fast\")").contains("initWith(getByName(\"release\"))"))
        assertFalse("emulators need theirs", buildType("debug").contains("abiFilters"))
        assertEquals(1, Regex("abiFilters").findAll(build).count())
    }

    // The release check and the release script take exactly one APK
    @Test
    fun thereIsStillOneApk() {
        assertFalse(Regex("""\bsplits\s*\{""").containsMatchIn(build))
    }
}
