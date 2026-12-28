package app.mymusic.converter

import java.io.File
import java.io.IOException

/** Finds the programs yt-dlp has started, because stopping yt-dlp alone leaves them running. */
internal class ProcessTree(private val proc: File = File("/proc")) {
    /**
     * The topmost process whose command line contains [text]; its helpers may well mention it too.
     * Android only shows an app its own processes.
     */
    fun find(text: String): Int? {
        val matches = pids().filter { text in read(it, "cmdline") }
        return matches.firstOrNull { parentOf(it) !in matches }
    }

    /** Everything started by [root], directly or not. */
    fun descendants(root: Int): List<Int> {
        val children = pids().groupBy(::parentOf)
        val found = mutableListOf<Int>()
        fun visit(pid: Int) {
            children[pid].orEmpty().filter { it !in found }.forEach {
                found += it
                visit(it)
            }
        }
        visit(root)
        return found - root
    }

    private fun pids(): List<Int> = proc.list().orEmpty().mapNotNull { it.toIntOrNull() }

    /** "pid (name) state parent …", where the name may itself contain spaces and brackets. */
    private fun parentOf(pid: Int): Int? = read(pid, "stat").substringAfterLast(')').trim().split(' ').getOrNull(1)?.toIntOrNull()

    private fun read(pid: Int, file: String): String = try {
        File(proc, "$pid/$file").readText()
    } catch (_: IOException) {
        "" // It has just ended.
    }
}
