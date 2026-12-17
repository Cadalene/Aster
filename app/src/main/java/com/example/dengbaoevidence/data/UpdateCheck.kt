package com.example.dengbaoevidence.data

import java.net.CookieHandler
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import org.json.JSONObject

data class AvailableUpdate(val version: String, val summary: String, val url: String)

internal object UpdateCheck {
  private const val ENDPOINT = "https://api.github.com/repos/Cadalene/Aster/releases/latest"
  private const val PREFIX = "https://github.com/Cadalene/Aster/"
  private const val DAY = 24L * 60 * 60 * 1000
  private val versionPattern = Regex("""v?(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:\+[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?""")

  fun due(now: Long, last: Long) = last <= 0 || now < last || now - last >= DAY

  fun allowedUrl(raw: String): Boolean {
    if (!raw.startsWith(PREFIX) || '%' in raw || '\\' in raw) return false
    val uri = runCatching { URI(raw) }.getOrNull() ?: return false
    return uri.rawAuthority == "github.com" && uri.rawPath.split('/').none { it == "." || it == ".." } &&
      uri.rawQuery == null && uri.rawFragment == null
  }

  private fun parts(value: String): List<Int> {
    val match = requireNotNull(versionPattern.matchEntire(value)) { "无效版本号" }
    return match.groupValues.drop(1).map { it.toInt() }
  }

  fun newer(tag: String, current: String): Boolean {
    val remote = parts(tag)
    val local = parts(current.removeSuffix("-debug"))
    val first = remote.indices.firstOrNull { remote[it] != local[it] } ?: return false
    return remote[first] > local[first]
  }

  fun parse(body: String, current: String): AvailableUpdate? {
    val json = JSONObject(body)
    if (json.getBoolean("draft") || json.getBoolean("prerelease")) return null
    val tag = json.getString("tag_name")
    if (!newer(tag, current)) return null
    val version = tag.removePrefix("v")
    val url = json.getString("html_url")
    require(allowedUrl(url))
    val notes = if (json.isNull("body")) "" else json.optString("body").trim()
    return AvailableUpdate(version, notes.take(480).ifEmpty { "请在 GitHub 查看更新说明。" }, url)
  }

  // Never follow redirects or send ambient cookies. No project, device or account inputs.
  fun latest(current: String): AvailableUpdate? {
    check(CookieHandler.getDefault() == null)
    val connection = URL(ENDPOINT).openConnection() as HttpURLConnection
    try {
      connection.requestMethod = "GET"
      connection.connectTimeout = 4000
      connection.readTimeout = 4000
      connection.instanceFollowRedirects = false
      connection.useCaches = false
      connection.setRequestProperty("Accept", "application/vnd.github+json")
      connection.setRequestProperty("User-Agent", "Aster-UpdateCheck")
      check(connection.responseCode == HttpURLConnection.HTTP_OK)
      val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
        val result = StringBuilder()
        val chunk = CharArray(4096)
        while (true) {
          val n = reader.read(chunk)
          if (n < 0) break
          require(result.length + n <= 1024 * 1024)
          result.append(chunk, 0, n)
        }
        result.toString()
      }
      return parse(body, current)
    } finally {
      connection.disconnect()
    }
  }
}
