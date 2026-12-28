package app.mymusic.finder

/** A song as Spotify or a list names it. */
data class Track(val title: String, val artists: List<String> = emptyList(), val seconds: Int? = null) {
    val artist get() = artists.joinToString(", ")
}

data class TrackList(val name: String, val tracks: List<Track>, /** Spotify showed only the first part. */ val mayBeCut: Boolean = false)

/** A YouTube search result. */
data class Candidate(val id: String, val title: String, val channel: String, val seconds: Int?) {
    val link get() = "https://www.youtube.com/watch?v=$id"
}
