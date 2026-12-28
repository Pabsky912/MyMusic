package app.mymusic.converter

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

class PlaylistDownloaderTest {
    private fun song(n: Int) = Playlist.Entry("video%06d".format(n), "Song $n")

    private open class Fake(val playlist: Playlist, val saved: Set<String> = emptySet()) : PlaylistDownloader.Source {
        val converted = ConcurrentLinkedQueue<String>()
        val attempts = ConcurrentHashMap<String, AtomicInteger>()
        val now = AtomicInteger()
        val most = AtomicInteger()

        override fun list(link: String, processId: String) = playlist

        val linked = mutableListOf<String>()

        /** Songs that look like one on the phone. */
        open val alike = emptySet<String>()

        override fun owned(songs: List<Playlist.Entry>, isCancelled: () -> Boolean) = songs.filter { it.id in saved || it.id in alike }
            .associate { song -> song.id to PlaylistDownloader.Owned(exact = song.id in saved) { linked += "$it/${song.title}" } }

        override fun cancel(processId: String) = Unit
        override fun finished() = Unit

        /** Throws to make a song fail. */
        open fun behave(song: Playlist.Entry, attempt: Int, isCancelled: () -> Boolean) = Unit

        override fun convertAndSave(song: Playlist.Entry, folder: String, format: AudioFormat, processId: String, isCancelled: () -> Boolean) {
            most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
            try {
                Thread.sleep(20)
                behave(song, attempts.getOrPut(song.id) { AtomicInteger() }.incrementAndGet(), isCancelled)
                converted += "$folder/${song.title}"
            } finally {
                now.decrementAndGet()
            }
        }
    }

    private fun run(source: Fake, afterStart: (PlaylistDownloader) -> Unit = {}): PlaylistState = runBlocking {
        val downloader = PlaylistDownloader(source, CoroutineScope(SupervisorJob() + Dispatchers.Default), retryDelayMs = 1)
        downloader.start("link", AudioFormat.MP3)
        afterStart(downloader)
        withTimeout(10_000) { downloader.state.first { !it.running } }
    }

    @Test
    fun `saves every new song, three at a time`() {
        val source = Fake(Playlist("Mix", (1..20).map(::song)), saved = setOf(song(1).id, song(2).id))
        val state = run(source)
        assertEquals(18, state.saved)
        assertEquals(2, state.skipped)
        assertEquals(20, state.done)
        assertEquals(18, source.converted.toSet().size)
        assertTrue("Mix/Song 3" in source.converted)
        assertEquals(3, source.most.get())
    }

    @Test
    fun `carries on past songs that aren't available`() {
        val state = run(object : Fake(Playlist("Mix", (1..5).map(::song))) {
            override fun behave(song: Playlist.Entry, attempt: Int, isCancelled: () -> Boolean) {
                if (song.title == "Song 2") throw ConversionException(Problem.UNAVAILABLE, null)
            }
        })
        assertEquals(4, state.saved)
        assertEquals(listOf("Song 2"), state.failed)
        assertEquals(null, state.problem)
    }

    @Test
    fun `stops when YouTube blocks the connection`() {
        val source = object : Fake(Playlist("Mix", (1..50).map(::song))) {
            override fun behave(song: Playlist.Entry, attempt: Int, isCancelled: () -> Boolean) =
                throw ConversionException(Problem.BOT_CHECK, null)
        }
        assertEquals(Problem.BOT_CHECK, run(source).problem)
        assertTrue("tried ${source.attempts.size}", source.attempts.size <= 6)
    }

    @Test
    fun `retries a dropped connection once`() {
        val state = run(object : Fake(Playlist("Mix", (1..4).map(::song))) {
            override fun behave(song: Playlist.Entry, attempt: Int, isCancelled: () -> Boolean) {
                if (attempt == 1) throw ConversionException(Problem.NETWORK, null)
            }
        })
        assertEquals(4, state.saved)
        assertEquals(null, state.problem)
    }

    @Test
    fun `cancelling stops the queue`() {
        val source = object : Fake(Playlist("Mix", (1..50).map(::song))) {
            override fun behave(song: Playlist.Entry, attempt: Int, isCancelled: () -> Boolean) {
                repeat(100) { if (isCancelled()) throw com.yausername.youtubedl_android.YoutubeDL.CanceledException() else Thread.sleep(5) }
            }
        }
        val state = run(source) { downloader ->
            Thread.sleep(100)
            downloader.cancel()
        }
        assertTrue(state.saved < 6)
        assertTrue(source.attempts.size <= 6)
    }

    @Test
    fun `leaves out songs that are on the phone, but downloads them if asked`() {
        val source = object : Fake(Playlist("Mix", (1..5).map(::song)), saved = setOf(song(1).id)) {
            override val alike = setOf(song(2).id)
        }
        val downloader = PlaylistDownloader(source, CoroutineScope(SupervisorJob()))
        fun finish() = runBlocking { withTimeout(10_000) { downloader.state.first { !it.running } } }
        downloader.start("link", AudioFormat.MP3)
        val first = finish()
        assertEquals(3, first.saved)
        assertEquals(1, first.savedBefore)
        assertEquals(listOf("Song 2"), first.alike.map { it.title })
        assertEquals(listOf("Mix/Song 1", "Mix/Song 2"), source.linked)
        downloader.startAlike()
        assertEquals(1, finish().saved)
        assertTrue("Mix/Song 2" in source.converted)
    }

    @Test
    fun `downloads one of two videos of the same song`() {
        val state = run(Fake(Playlist("Mix", listOf(
            Playlist.Entry("a", "Adele - Hello (Official Video)", artist = "AdeleVEVO", seconds = 295),
            Playlist.Entry("b", "Hello", artist = "Adele - Topic", seconds = 296),
        ))))
        assertEquals(1, state.saved)
        assertEquals(listOf("b"), state.alike.map { it.id })
        assertEquals(2, state.done)
    }

    @Test
    fun `an empty playlist is reported`() {
        assertEquals(Problem.EMPTY_PLAYLIST, run(Fake(Playlist("Mix", emptyList()))).problem)
    }

    @Test
    fun `reads yt-dlp's list and drops missing or repeated videos`() {
        val json = """{"title":"Album - Hits","entries":[
            {"id":"aaaaaaaaaaa","title":"One"},{"id":"bbbbbbbbbbb","title":"[Deleted video]"},
            {"id":"aaaaaaaaaaa","title":"One"},{"id":"--exec","title":"Bad"},{"id":"ccccccccccc","title":null}]}"""
        val playlist = Playlist.parse(json)
        assertEquals("Hits", playlist.title)
        assertEquals(listOf("aaaaaaaaaaa", "ccccccccccc"), playlist.songs.map { it.id })
    }
}
