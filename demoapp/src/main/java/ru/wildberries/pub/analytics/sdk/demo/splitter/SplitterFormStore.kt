package ru.wildberries.pub.analytics.sdk.demo.splitter

import android.content.Context
import androidx.core.content.edit

interface SplitterFormStore {

    fun load(): SplitterFormSnapshot?

    fun save(snapshot: SplitterFormSnapshot)

    object NoOp : SplitterFormStore {
        override fun load(): SplitterFormSnapshot? = null

        override fun save(snapshot: SplitterFormSnapshot) = Unit
    }
}

data class SplitterFormSnapshot(
    val apiKey: String,
    val fetchUrl: String,
    val userId: String,
    val wbUserId: String,
    val appVersion: String,
)

class PrefsSplitterFormStore(context: Context) : SplitterFormStore {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): SplitterFormSnapshot? {
        if (!prefs.contains(KEY_API_KEY)) return null
        return SplitterFormSnapshot(
            apiKey = prefs.getString(KEY_API_KEY, "").orEmpty(),
            fetchUrl = prefs.getString(KEY_FETCH_URL, "").orEmpty(),
            userId = prefs.getString(KEY_USER_ID, "").orEmpty(),
            wbUserId = prefs.getString(KEY_WB_USER_ID, "").orEmpty(),
            appVersion = prefs.getString(KEY_APP_VERSION, "").orEmpty(),
        )
    }

    override fun save(snapshot: SplitterFormSnapshot) {
        prefs.edit {
            putString(KEY_API_KEY, snapshot.apiKey)
            putString(KEY_FETCH_URL, snapshot.fetchUrl)
            putString(KEY_USER_ID, snapshot.userId)
            putString(KEY_WB_USER_ID, snapshot.wbUserId)
            putString(KEY_APP_VERSION, snapshot.appVersion)
        }
    }

    companion object {
        const val PREFS_NAME: String = "splitter_demo_prefs"

        private const val KEY_API_KEY = "api_key"
        private const val KEY_FETCH_URL = "fetch_url"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_WB_USER_ID = "wb_user_id"
        private const val KEY_APP_VERSION = "app_version"
    }
}
