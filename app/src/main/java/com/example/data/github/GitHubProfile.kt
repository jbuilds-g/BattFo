package com.example.data.github

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class GitHubProfile(
    val login: String,
    val name: String?,
    val avatar: Bitmap?
)

object GitHubProfileRepository {
    private const val username = "jbuilds-g"
    private const val apiUrl = "https://api.github.com/users/$username"

    private val cacheMutex = Mutex()
    @Volatile
    private var cachedProfile: GitHubProfile? = null

    suspend fun loadProfile(): GitHubProfile? {
        cachedProfile?.let { return it }
        return cacheMutex.withLock {
            cachedProfile?.let { return it }
            val loaded = withContext(Dispatchers.IO) { fetchProfile() }
            if (loaded != null) {
                cachedProfile = loaded
            }
            loaded
        }
    }

    private fun fetchProfile(): GitHubProfile? = runCatching {
        val connection = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5_000
            readTimeout = 5_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "BattFo")
        }

        val profileJson = try {
            if (connection.responseCode !in 200..299) return@runCatching null
            connection.inputStream.use { input ->
                input.bufferedReader().readText()
            }
        } finally {
            connection.disconnect()
        }

        val json = JSONObject(profileJson)
        val avatarUrl = json.optString("avatar_url").takeIf { it.isNotBlank() }

        GitHubProfile(
            login = json.optString("login", username),
            name = json.optString("name").takeIf { it.isNotBlank() },
            avatar = avatarUrl?.let(::downloadAvatar)
        )
    }.getOrNull()

    private fun downloadAvatar(url: String): Bitmap? = runCatching {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 5_000
            setRequestProperty("User-Agent", "BattFo")
        }

        try {
            if (connection.responseCode !in 200..299) return@runCatching null
            connection.inputStream.use { input ->
                BitmapFactory.decodeStream(input)
            }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()
}
