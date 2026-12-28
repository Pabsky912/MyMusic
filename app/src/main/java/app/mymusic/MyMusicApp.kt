package app.mymusic

import android.app.Application
import app.mymusic.converter.Converter

class MyMusicApp : Application() {
    val converter by lazy { Converter(this) }
}
