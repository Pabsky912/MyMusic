package app.mymusic.finder

import app.mymusic.converter.Converter

class YouTubeFinderSource(private val converter: Converter) : SongFinder.Source {
    private val spotify = SpotifyReader()

    override fun read(links: List<SpotifyLink>, isCancelled: () -> Boolean) = spotify.read(links, isCancelled)

    override fun search(searches: List<String>, processId: String) = converter.search(searches, processId)

    override fun cancel(processId: String) = converter.cancel(processId)
}
