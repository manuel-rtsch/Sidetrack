package io.github.manuelrtsch.sidetrack.playback

/** "3:07", "1:02:45". */
fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/**
 * A list row's duration: "3:07" and "75:30" below 99 minutes, then "1h 40m". Two-digit minute
 * counts stay exact at list glance length; only the longer recordings trade seconds for the
 * hour form. The row stacks those two words onto two lines, so the hour form costs height in a
 * row that has it and no width in the title's.
 */
fun formatListDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    if (total < 99 * 60) return "%d:%02d".format(total / 60, total % 60)
    val h = total / 3600
    val m = (total % 3600) / 60
    return "%dh %02dm".format(h, m)
}

/**
 * A whole collection's running time: "44m", "1h 44m".
 *
 * This is an estimate read beside a count, not a position read off a clock, so it never carries
 * seconds and never drops below a minute: [formatListDuration]'s `44:00` would read as a timestamp
 * in the header, and its `1h 40m` already has the shape the hour case needs.
 */
fun formatTotalDuration(ms: Long): String {
    val minutes = (ms / 60_000).coerceAtLeast(1)
    if (minutes < 60) return "${minutes}m"
    return "%dh %02dm".format(minutes / 60, minutes % 60)
}
