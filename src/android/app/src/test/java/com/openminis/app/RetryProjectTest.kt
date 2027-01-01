package com.openminis.app

import com.openminis.app.RetryProject.Target
import com.openminis.app.data.UpdatePolicy as Policy
import org.junit.Assert.*
import org.junit.Test

class RetryProjectTest {
    private val slug = "chenqirui51200/OpenMinis-Retry"
    private val repo = "https://github.com/$slug"
    private val original = "https://github.com/OpenMinis/OpenMinis"
    private val abi = listOf("arm64-v8a")
    private fun release(tag: String, file: String) = Policy.Release(tag, tag, false, false, "notes",
        listOf(Policy.Asset(file, "$repo/releases/download/$tag/$file", 100L, null)))

    @Test fun destinations() {
        assertEquals("stable", BuildConfig.UPDATE_CHANNEL)
        assertEquals(slug, BuildConfig.RELEASE_REPO)
        assertEquals("$repo/releases", RetryProject.releases)
        assertEquals("https://api.github.com/repos/$slug/releases", RetryProject.feed)
        assertTrue(Target.RETRY.issue("&+ ?").startsWith("$repo/issues/new?title="))
        assertTrue(Target.RETRY.issue("&+ ?").endsWith("body=%26%2B%20%3F"))
        assertTrue(Target.ORIGINAL.issue("x").startsWith("$original/issues/new?template=bug_report.md&"))
        assertEquals("mailto:cqrxcx@163.com?subject=Minis%20Retry%20Feedback&body=a%2Bb",Target.RETRY.mail("a+b"))
        assertEquals("mailto:dev@openminis.app?subject=Minis%20Feedback&body=a%20b", Target.ORIGINAL.mail("a b"))
    }
    @Test fun respectsUserIdentity() {
        for (name in listOf("", "  ", "Minis", " Minis ", "Minis Retry")) {
            assertEquals("Minis Retry",RetryProject.identity(name,"Minis","Minis Retry"))
        }
        assertEquals("Nova",RetryProject.identity("Nova","Minis","Minis Retry"))
    }
    @Test fun releaseChannel() {
        val stable = release("v1.16-retry.8", "Minis-Retry-1.16-retry.8-build55-arm64-v8a.apk")
        assertEquals(stable,Policy.retryStable(stable))
        assertNull(Policy.retryStable(stable.copy(draft = true)))
        assertNull(Policy.retryStable(stable.copy(prerelease = true)))
        for (tag in listOf("1.17-rc.1", "0-beta-build88", "1.16-preview", "v2.0-alpha1", "1.17-nightly")) {
            assertNull(Policy.retryStable(stable.copy(tag = tag)))
        }
        val hidden = release(stable.tag, "Minis-Retry-1.17-beta.1-build100-arm64-v8a.apk")
        assertTrue(Policy.retryStable(hidden)!!.assets.isEmpty())
        val c = Policy.toCandidate(stable, abi)!!
        assertEquals(55, c.versionCode)
        assertTrue(Policy.isNewer(c,Policy.Channel.STABLE,"1.16-retry.7",54))
        assertFalse(Policy.isNewer(c,Policy.Channel.STABLE,"1.16-retry.8",55))
        val old = release("v1.16-retry.7", "Minis-Retry-1.16-retry.7-arm64.apk")
        assertNull(Policy.toCandidate(old, listOf("x86")))
        assertTrue(Policy.isNewer(Policy.toCandidate(old,abi)!!,Policy.Channel.STABLE,"1.16-retry.6",53))
    }
}
