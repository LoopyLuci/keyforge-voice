package io.loopyluci.keyforge.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionParseTest {

    @Test fun `parses semver tag`() {
        // fold(1) { acc * 1000 + p }: 1.2.3 -> 1002003
        assertEquals(1001002003, UpdateManager.parseVersionCode("v1.2.3", "1.2.3", ""))
    }

    @Test fun `parses release name digits`() {
        assertEquals(1001002003, UpdateManager.parseVersionCode("", "Version 1.2.3", "app-release.apk"))
    }

    @Test fun `higher version yields higher code`() {
        val a = UpdateManager.parseVersionCode("v1.2.3")
        val b = UpdateManager.parseVersionCode("v1.10.0")
        assertTrue(b > a)
    }

    @Test fun `returns zero when no digits`() {
        assertEquals(0, UpdateManager.parseVersionCode("release", "latest", "app-release.apk"))
    }
}