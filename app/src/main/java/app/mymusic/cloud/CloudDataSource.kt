package app.mymusic.cloud

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException

/** Lets the player read cloud songs while they download, without saving them. Songs on the phone are read as usual. */
@OptIn(UnstableApi::class)
class CloudDataSource private constructor(private val clouds: Clouds, private val source: DataSource) : DataSource by source {
    private var song: Uri? = null

    override fun open(dataSpec: DataSpec): Long {
        if (Clouds.cloudOf(dataSpec.uri) == null) {
            song = null
            return source.open(dataSpec)
        }
        song = dataSpec.uri
        return try {
            source.open(at(dataSpec, fresh = false))
        } catch (e: InvalidResponseCodeException) {
            if (e.responseCode !in Clouds.EXPIRED) throw e
            source.close()
            source.open(at(dataSpec, fresh = true))
        }
    }

    private fun at(spec: DataSpec, fresh: Boolean): DataSpec {
        val file = clouds.file(spec.uri, fresh)
        return spec.withUri(Uri.parse(file.url)).withAdditionalHeaders(file.headers)
    }

    override fun getUri(): Uri? = song ?: source.uri

    override fun getResponseHeaders(): Map<String, List<String>> = source.responseHeaders

    class Factory(context: Context, private val clouds: Clouds) : DataSource.Factory {
        private val sources = DefaultDataSource.Factory(context, DefaultHttpDataSource.Factory().setUserAgent("Harmony"))

        override fun createDataSource() = CloudDataSource(clouds, sources.createDataSource())
    }
}
