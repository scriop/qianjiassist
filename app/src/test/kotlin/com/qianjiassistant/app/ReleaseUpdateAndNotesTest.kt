package com.qianjiassistant.app

import com.qianjiassistant.app.core.update.ReleaseNotesParser
import com.qianjiassistant.app.core.update.compareVersions
import com.qianjiassistant.app.core.update.parseApiReleases
import com.qianjiassistant.app.core.update.parseManifest
import com.qianjiassistant.app.core.update.selectLatestRelease
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseUpdateAndNotesTest {

    @Test
    fun semanticVersionComparisonHandlesPrefixesAndBeta() {
        assertTrue(compareVersions("1.0.10", "1.0.5") > 0)
        assertTrue(compareVersions("1.0.1", "1.0.1-beta.12") > 0)
        assertTrue(compareVersions("1.0.1-beta.2", "1.0.1-beta.1") > 0)
        assertTrue(compareVersions("qianjiassist/v1.2.0", "1.1.9") > 0)
        assertEquals(0, compareVersions("qianjiassist/v1.0.0", "1.0"))
        assertEquals(0, compareVersions("1.0.1-beta.2", "v1.0.1-beta.2"))
        assertTrue(compareVersions("1.0.1-beta.12", "1.0.1-beta.3") > 0)
        assertTrue(compareVersions("1.0.4", "1.0.5-beta.1") < 0)
    }

    private fun validManifest(): String = """
        {
          "schemaVersion": 1,
          "apps": {
            "mystock": {"versionName": "9.9.9", "tag": "mystock/v9.9.9", "apkName": "a.apk", "apkUrl": "https://gitee.com/a.apk", "sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"},
            "qianjiassist": {
              "versionName": "1.0.2",
              "tag": "qianjiassist/v1.0.2",
              "apkName": "QianjiAssistant-1.0.2-release.apk",
              "apkUrl": "https://gitee.com/scrip_shr/release/releases/download/qianjiassist/v1.0.2/QianjiAssistant-1.0.2-release.apk",
              "sha256": "ABCDEF0123456789abcdef0123456789ABCDEF0123456789abcdef0123456789",
              "sizeBytes": 123456,
              "notes": "**新增**\n- 测试",
              "publishedAt": "2027-01-01T08:00:00Z"
            }
          }
        }
    """.trimIndent()

    @Test
    fun manifestValidationIsStrict() {
        val ok = parseManifest(validManifest())
        assertNotNull(ok)
        assertEquals("1.0.2", ok!!.versionName)
        assertEquals(64, ok.sha256!!.length)
        assertEquals("abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789".length, ok.sha256.length)

        assertNull(parseManifest(validManifest().replace("\"schemaVersion\": 1", "\"schemaVersion\": 2")))
        assertNull(parseManifest("""{"schemaVersion":1,"apps":{"mystock":{"versionName":"1.0.0"}}}"""))
        assertNull(parseManifest(validManifest().replace("qianjiassist/v1.0.2", "mystock/v1.0.2")))
        assertNull(parseManifest(validManifest().replace("https://gitee.com/scrip_shr", "https://evil.example.com/scrip_shr")))
        assertNull(parseManifest(validManifest().replace("https://gitee.com/scrip_shr", "http://gitee.com/scrip_shr")))
        assertNull(parseManifest(validManifest().replace("ABCDEF0123456789abcdef0123456789ABCDEF0123456789abcdef0123456789", "abc123")))
        assertNull(parseManifest(validManifest().replace("ABCDEF0123456789abcdef0123456789ABCDEF0123456789abcdef0123456789", "g".repeat(64))))
        assertNull(parseManifest(validManifest().replace("QianjiAssistant-1.0.2-release.apk", "dir/QianjiAssistant.apk")))
        assertNull(parseManifest(validManifest().replace("QianjiAssistant-1.0.2-release.apk", "QianjiAssistant.zip")))
        assertNull(parseManifest("not json"))
    }

    @Test
    fun apiFallbackFiltersPrefixesPrereleaseBetaAndSelectsMaxSemantic() {
        val arr = """
            [
              {"tag_name":"mystock/v9.0.0","prerelease":false,"body":"other","created_at":"2026-12-01","assets":[{"name":"MyStock.apk","browser_download_url":"https://gitee.com/a.apk","size":10}]},
              {"tag_name":"qianjiassist/v1.2.0-beta.1","prerelease":false,"body":"beta","assets":[{"name":"Q.apk","browser_download_url":"https://gitee.com/b.apk"}]},
              {"tag_name":"qianjiassist/v2.0.0","prerelease":true,"body":"pre","assets":[{"name":"Q.apk","browser_download_url":"https://gitee.com/c.apk"}]},
              {"tag_name":"qianjiassist/v1.8.0","prerelease":false,"body":"no apk","assets":[{"name":"readme.txt","browser_download_url":"https://gitee.com/d.txt"}]},
              {"tag_name":"qianjiassist/v1.9.0","prerelease":false,"body":"bad host","assets":[{"name":"Q.apk","browser_download_url":"https://other.com/e.apk"}]},
              {"tag_name":"qianjiassist/v1.0.9","prerelease":false,"body":"**优化**\n- nine","created_at":"2026-12-20T01:00:00Z","assets":[{"name":"Q1.apk","browser_download_url":"https://gitee.com/f.apk","size":100}]},
              {"tag_name":"qianjiassist/v1.0.10","prerelease":false,"body":"ten","created_at":"2026-12-21T01:00:00Z","assets":[{"name":"Q10.apk","browser_download_url":"https://gitee.com/g.apk","size":200}]}
            ]
        """.trimIndent()
        val list = parseApiReleases(arr)
        assertEquals(setOf("1.0.9", "1.0.10"), list.map { it.versionName }.toSet())
        val best = selectLatestRelease(list)!!
        assertEquals("1.0.10", best.versionName)
        assertEquals("Q10.apk", best.apkName)
        assertNull(best.sha256)
        assertEquals("ten", best.notes)
        assertEquals("2026-12-21T01:00:00Z", best.publishedAt)
        assertTrue(parseApiReleases("""[{"tag_name":"mystock/v9.0.0","prerelease":false,"assets":[]}]""").isEmpty())
    }

    @Test
    fun releaseNotesParserStripsCommentsAndEmptySections() {
        val md = """
            <!-- date: 2027-01-01 -->
            <!-- multi line
                 comment -->
            **新增**
            - 功能 A
            - 功能 B

            **空分组**

            **修复**
            - 修复 C
        """.trimIndent()
        val stripped = ReleaseNotesParser.stripComments(md)
        assertFalse(stripped.contains("<!--"))
        assertEquals("2027-01-01", ReleaseNotesParser.extractDate(md))

        val sections = ReleaseNotesParser.parse(md)
        assertEquals(2, sections.size)
        assertEquals("新增", sections[0].title)
        assertEquals(listOf("功能 A", "功能 B"), sections[0].items)
        assertEquals("修复", sections[1].title)
        assertEquals(listOf("修复 C"), sections[1].items)
        for (s in sections) assertFalse(s.title.orEmpty().contains("**"))
    }
}
