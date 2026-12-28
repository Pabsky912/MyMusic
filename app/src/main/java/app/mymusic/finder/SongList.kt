package app.mymusic.finder

/** Reads song names from pasted text or a playlist exported as a CSV file. */
object SongList {
    const val MOST = 1000

    fun parse(text: String): List<Track> {
        val clean = text.removePrefix("\uFEFF")
        return (fromCsv(clean) ?: clean.lines().mapNotNull(::fromLine)).distinct().take(MOST)
    }

    /** "Artist - Title", optionally numbered. */
    private fun fromLine(line: String): Track? {
        val text = line.trim().replace(Regex("""^\d{1,4}[.)]\s+"""), "")
        if (text.isEmpty() || "://" in text || text.length > 300) return null
        val parts = text.split(Regex("""\s+[-–—]\s+|\t+"""), limit = 2)
        return if (parts.size == 2) Track(parts[1].trim(), artistsIn(parts[0])) else Track(text)
    }

    /** Null if the first line doesn't name a song column. */
    private fun fromCsv(text: String): List<Track>? {
        val firstLine = text.lineSequence().firstOrNull() ?: return null
        val separator = listOf(',', ';', '\t').maxBy { mark -> firstLine.count { it == mark } }
        if (separator !in firstLine) return null
        val rows = rows(text, separator)
        val header = rows.first().map { it.trim().lowercase() }
        fun column(vararg names: String) = names.firstNotNullOfOrNull { name -> header.indexOf(name).takeIf { it >= 0 } }
        val title = column("track name", "song name", "title", "track", "song", "name") ?: return null
        val artist = column("artist name(s)", "artist name", "artist names", "artists", "artist")
        val length = header.indexOfFirst { "duration" in it || it == "length" || it == "time" }
        return rows.drop(1).mapNotNull { row ->
            val name = row.getOrNull(title)?.trim().orEmpty()
            if (name.isEmpty()) null
            else Track(name, artist?.let(row::getOrNull)?.let(::artistsIn).orEmpty(), row.getOrNull(length)?.let(::seconds))
        }
    }

    private fun rows(text: String, separator: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        fun endCell() {
            row += cell.toString()
            cell.setLength(0)
        }
        fun endRow() {
            endCell()
            if (row.any { it.isNotBlank() }) rows += row
            row = mutableListOf()
        }
        var i = 0
        while (i < text.length) {
            val char = text[i]
            when {
                quoted && char == '"' && text.getOrNull(i + 1) == '"' -> {
                    cell.append('"')
                    i++
                }
                char == '"' -> quoted = !quoted
                quoted -> cell.append(char)
                char == separator -> endCell()
                char == '\n' -> endRow()
                char != '\r' -> cell.append(char)
            }
            i++
        }
        endRow()
        return rows
    }

    /** Milliseconds, or "3:45". */
    private fun seconds(text: String): Int? {
        val parts = text.trim().split(':').map { it.toIntOrNull() ?: return null }
        return if (parts.size == 1) parts[0].let { if (it >= 5_000) it / 1000 else it }.takeIf { it > 0 }
        else parts.fold(0) { total, part -> total * 60 + part }
    }

    internal fun artistsIn(text: String): List<String> = text.split(Regex("""\s*[,;]\s*""")).map { it.trim() }.filter { it.isNotEmpty() }
}
