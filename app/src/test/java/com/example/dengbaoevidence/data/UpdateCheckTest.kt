package com.example.dengbaoevidence.data

import org.junit.Assert.*
import org.junit.Test

class UpdateCheckTest {
  private val release = "https://github.com/Cadalene/Aster/releases/tag/v2.1.0"

  @Test fun comparesNumericComponentsAndIgnoresBuildMetadata() {
    assertTrue(UpdateCheck.newer("v2.10.0", "2.9.9"))
    assertTrue(UpdateCheck.newer("3.0.0", "2.99.99"))
    assertTrue(UpdateCheck.newer("2.0.11", "2.0.2"))
    assertFalse(UpdateCheck.newer("v2.0.0", "2.0.0-debug"))
    assertFalse(UpdateCheck.newer("v2.0.0+build.2", "2.0.0"))
    assertFalse(UpdateCheck.newer("v1.99.0", "2.0.0"))
    listOf("2.0", "v3.0.0-rc1", "v02.1.0", "a.b.c").forEach {
      assertTrue(runCatching { UpdateCheck.newer(it, "2.0.0") }.isFailure)
    }
  }

  @Test fun restrictsReleaseUrlsToTheRepository() {
    assertTrue(UpdateCheck.allowedUrl(release))
    listOf("http://github.com/Cadalene/Aster/releases", "https://github.com/Cadalene/AsterX/",
      "https://github.com.example.org/Cadalene/Aster/", "https://github.com@elsewhere.test/Cadalene/Aster/",
      "https://github.com/Cadalene/Aster/../Other/", "https://github.com/Cadalene/Aster/%2e%2e/Other/",
      "https://github.com/other/Aster/releases", "file:///tmp/release").forEach {
      assertFalse(it, UpdateCheck.allowedUrl(it))
    }
  }

  @Test fun stableOnlyAndBoundedSummary() {
    val json = org.json.JSONObject().put("tag_name", "v2.1.0").put("html_url", release)
      .put("body", "甲".repeat(800)).put("draft", false).put("prerelease", false)
    val result = requireNotNull(UpdateCheck.parse(json.toString(), "2.0.0"))
    assertEquals("2.1.0", result.version)
    assertEquals(480, result.summary.length)
    assertNull(UpdateCheck.parse(json.toString(), "2.1.0"))
    assertNull(UpdateCheck.parse(json.put("draft", true).toString(), "2.0.0"))
    assertNull(UpdateCheck.parse(json.put("draft", false).put("prerelease", true).toString(), "2.0.0"))
    assertTrue(runCatching { UpdateCheck.parse(json.put("prerelease", false)
      .put("html_url", "https://example.org").toString(), "2.0.0") }.isFailure)
  }

  @Test fun checksAtMostOncePerDayIncludingFailures() {
    val day = 86_400_000L
    assertTrue(UpdateCheck.due(1234, 0))
    assertFalse(UpdateCheck.due(1234 + day - 1, 1234))
    assertTrue(UpdateCheck.due(1234 + day, 1234))
  }
}
