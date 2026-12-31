package com.example

import android.app.Application
import android.content.Context
import com.example.core.speech.SpeechRecognitionEngine
import com.example.core.speech.TinyAsrSpeechEngine
import com.example.core.storage.HistoryRepository
import com.example.core.storage.ModelStorageRepository
import com.example.core.storage.PreferencesRepository
import com.example.core.storage.VoxFlowDatabase

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val preferences = PreferencesRepository(appContext)
    val database = VoxFlowDatabase.getInstance(appContext)
    val modelRepository = ModelStorageRepository(appContext, database.modelDao())
    val historyRepository = HistoryRepository(database.transcriptionDao())
    val speechEngine: SpeechRecognitionEngine = TinyAsrSpeechEngine(preferences)
}

class VoxFlowApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
