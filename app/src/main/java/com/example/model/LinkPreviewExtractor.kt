package com.example.model

import java.net.URI
import java.util.Locale

data class ExtractedLink(
  val url: String,
  val title: String,
)

object LinkPreviewExtractor {
  private val URL_REGEX = Regex(
    pattern = """https?://[^\s<>"{}|\\^\[\]`]+""",
    option = RegexOption.IGNORE_CASE,
  )

  private val TRAILING_PUNCTUATION = charArrayOf('.', ',', ';', '!', '?', ')', ']', '}', '\'', '"', ':')

  fun extract(text: String): ExtractedLink? {
    if (text.isBlank()) return null
    val match = URL_REGEX.find(text) ?: return null
    val sanitized = sanitizeHttpUrl(match.value) ?: return null
    return ExtractedLink(
      url = sanitized,
      title = extractSiteTitle(sanitized),
    )
  }

  fun sanitizeHttpUrl(rawUrl: String?): String? {
    val trimmed = rawUrl?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    var cleaned = trimmed
    while (cleaned.isNotEmpty() && cleaned.last() in TRAILING_PUNCTUATION) {
      // Keep closing parenthesis if balanced inside URL (e.g. Wikipedia links)
      if (cleaned.last() == ')' && cleaned.count { it == '(' } >= cleaned.count { it == ')' }) {
        break
      }
      cleaned = cleaned.dropLast(1)
    }
    if (!cleaned.startsWith("http://", ignoreCase = true) &&
      !cleaned.startsWith("https://", ignoreCase = true)
    ) {
      return null
    }
    val host = extractHost(cleaned)
    if (host.isBlank() || !host.contains('.') && !host.equals("localhost", ignoreCase = true)) {
      return null
    }
    return cleaned
  }

  fun extractSiteTitle(url: String): String {
    val host = extractHost(url)
      .removePrefix("www.")
      .removePrefix("m.")
      .lowercase(Locale.US)
    if (host.isBlank()) return url
    return when {
      host == "youtube.com" || host == "youtu.be" -> "YouTube ($host)"
      host == "github.com" -> "GitHub ($host)"
      host == "google.com" -> "Google ($host)"
      host == "wikipedia.org" || host.endsWith(".wikipedia.org") -> "Wikipedia ($host)"
      host == "x.com" || host == "twitter.com" -> "X / Twitter ($host)"
      host == "reddit.com" || host.endsWith(".reddit.com") -> "Reddit ($host)"
      host == "t.me" -> "Telegram ($host)"
      host == "wa.me" -> "WhatsApp ($host)"
      else -> host
    }
  }

  private fun extractHost(url: String): String {
    val parsedHost = runCatching { URI(url).host }.getOrNull().orEmpty()
    if (parsedHost.isNotBlank()) return parsedHost
    val afterScheme = url.substringAfter("://", "")
    val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
    val withoutUser = authority.substringAfterLast('@')
    return withoutUser.substringBefore(':').trim()
  }
}
