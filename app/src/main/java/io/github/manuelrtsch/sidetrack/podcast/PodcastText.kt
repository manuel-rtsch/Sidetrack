package io.github.manuelrtsch.sidetrack.podcast

import io.github.manuelrtsch.sidetrack.Episode
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.data.EpisodeProgress
import io.github.manuelrtsch.sidetrack.playback.formatDuration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Block-level tags become a paragraph break so the reading screen can lay the text out lazily. */
private val podcastBlockTag = Regex("(?i)<(br|/p|/div|/li|/h[1-6])\\s*/?>")
private val podcastTag = Regex("<[^>]*>")
private val podcastParagraphBreak = Regex("\\n{3,}")
private val podcastLineBreak = Regex("(?<!\\n)\\n(?!\\n)")
private val podcastSpaces = Regex("[\\t\\u00A0 ]+")
private val podcastNumericEntity = Regex("&#(x?[0-9a-fA-F]+);")

/** Progress is worth showing only after this much of the episode, not for every few seconds. */
private const val PROGRESS_LABEL_MIN_MS = 30_000L

/**
 * Show notes arrive as HTML on both catalog paths. Compose renders text, not markup, so
 * strip the markup, decode the common entities and collapse each line into readable text while
 * keeping the paragraph breaks, which the reading screen turns into separate rows. Unknown entities
 * are left alone instead of being replaced with a misleading character.
 */
fun plainPodcastText(value: String): String {
    if (value.isBlank()) return ""
    var text = podcastBlockTag.replace(value, "\n\n")
    text = podcastTag.replace(text, "")
    text = podcastNumericEntity.replace(text) { match ->
        val raw = match.groupValues[1]
        val codePoint = if (raw.startsWith("x", ignoreCase = true)) {
            raw.drop(1).toIntOrNull(16)
        } else {
            raw.toIntOrNull()
        }
        codePoint?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) }
            ?: match.value
    }
    text = text
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&ndash;", "–")
        .replace("&mdash;", "—")
        .replace("&hellip;", "…")
        .replace("&rsquo;", "’")
        .replace("&lsquo;", "‘")
        .replace("&ldquo;", "“")
        .replace("&rdquo;", "”")
    text = text.replace("\r\n", "\n").replace('\r', '\n')
    // A newline in HTML source is wrapping, not a line break; only the breaks the block tags left
    // behind are paragraphs.
    text = podcastLineBreak.replace(text, " ")
    text = podcastSpaces.replace(text, " ")
    text = podcastParagraphBreak.replace(text, "\n\n")
    return text.lines().joinToString("\n") { it.trim() }.trim()
}

/**
 * The position counter for an episode row: oldest is 1, newest is the show's episode count. The
 * catalog's lists are newest-first, so index 0 is the newest and counts down from [totalItems].
 * This is the marker every row gets, including the providers that never send an episode number;
 * [episodeMetaLine] keeps the service's own number beside it only when the two disagree.
 */
fun episodeCounter(totalItems: Int, index: Int): Int = (totalItems - index).coerceAtLeast(1)

/**
 * The one-line identity of an episode: the row's position counter, its real publishing number when
 * the service provides a different one, the publication date and the running time. Never the row's
 * list index as "1", because the list is newest-first and that would call the latest episode "1".
 */
fun episodeMetaLine(
    episode: Episode,
    resources: android.content.res.Resources,
    progress: EpisodeProgress? = null,
    compactProgress: Boolean = false,
    counter: Int? = null
): String = buildList {
    if (counter != null) add(resources.getString(R.string.podcast_episode_counter, counter))
    episode.episodeNumber?.takeIf { it > 0 && it != counter }
        ?.let { add(resources.getString(R.string.podcast_episode_number, it)) }
    formatPublishedDate(episode.published)
        .takeIf { it.isNotBlank() && it != resources.getString(R.string.podcast_episode) }
        ?.let(::add)
    val progressLabel = progress?.let { episodeProgressLabel(it, resources, compactProgress) }
    if (progressLabel != null) {
        add(progressLabel)
    } else {
        episodeDuration(episode.durationMs).takeIf { it.isNotBlank() }?.let(::add)
    }
    if (episode.explicit) add(resources.getString(R.string.list_explicit_badge))
}.joinToString(" · ")

/**
 * The row's running time: "42:09" under an hour, then "1h:40m". Seconds are noise beside a
 * publication date once an episode is long enough to state its hours, and the shorter form keeps
 * the identity line from crowding the rest of the metadata.
 */
private fun episodeDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    if (total < 3600) return formatDuration(ms)
    return "%dh:%02dm".format(total / 3600, (total % 3600) / 60)
}

/** "Played" or the rounded time left, once there is enough progress to be worth reporting. */
fun episodeProgressLabel(
    progress: EpisodeProgress,
    resources: android.content.res.Resources,
    compact: Boolean = false
): String? {
    if (progress.completed) return resources.getString(R.string.podcast_played)
    if (progress.durationMs <= 0L || progress.positionMs < PROGRESS_LABEL_MIN_MS) return null
    val remaining = (progress.durationMs - progress.positionMs).coerceAtLeast(0L)
    if (remaining == 0L) return resources.getString(R.string.podcast_played)
    val minutes = ((remaining + 59_999L) / 60_000L).coerceAtLeast(1L)
    return if (compact) {
        resources.getString(R.string.podcast_minutes_compact, minutes)
    } else {
        resources.getString(R.string.podcast_minutes_left, minutes)
    }
}

/** Service metadata dates are ISO calendar dates; show them the way Sidekit shows release dates. */
fun formatPublishedDate(value: String): String {
    val date = value.substringBefore('T').substringBefore(' ')
    if (date.length != 10 || date[4] != '-' || date[7] != '-') return value
    return runCatching {
        LocalDate.parse(date).format(DateTimeFormatter.ofPattern("d MMM uuuu", Locale.getDefault()))
    }.getOrDefault(value)
}
