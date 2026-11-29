package com.nida.nidaplayer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class LocalPlaylist(
    val id: String,
    val name: String,
    val trackUris: List<String>
)

/** Stores user-created playlists locally. No account, network, or cloud storage is used. */
class PlaylistStore(context: Context) {
    private val preferences = context.getSharedPreferences("nida_player", Context.MODE_PRIVATE)
    private val key = "local_playlists"

    @Synchronized
    fun all(): List<LocalPlaylist> {
        val raw = preferences.getString(key, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val uris = item.optJSONArray("tracks") ?: JSONArray()
                    add(LocalPlaylist(
                        id = item.optString("id"),
                        name = item.optString("name").ifBlank { "プレイリスト" },
                        trackUris = buildList {
                            for (trackIndex in 0 until uris.length()) {
                                val uri = uris.optString(trackIndex)
                                if (uri.isNotBlank()) add(uri)
                            }
                        }
                    ))
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun create(name: String): LocalPlaylist {
        val playlist = LocalPlaylist(
            id = "playlist-${System.currentTimeMillis()}-${name.hashCode()}",
            name = name.trim().ifBlank { "新しいプレイリスト" },
            trackUris = emptyList()
        )
        save(all() + playlist)
        return playlist
    }

    @Synchronized
    fun addTracks(id: String, uris: List<String>) {
        save(all().map { playlist ->
            if (playlist.id == id) playlist.copy(trackUris = (playlist.trackUris + uris).distinct())
            else playlist
        })
    }

    @Synchronized
    fun removeTrack(id: String, uri: String) {
        save(all().map { playlist ->
            if (playlist.id == id) playlist.copy(trackUris = playlist.trackUris.filterNot { it == uri })
            else playlist
        })
    }

    @Synchronized
    fun delete(id: String) {
        save(all().filterNot { it.id == id })
    }

    @Synchronized
    private fun save(playlists: List<LocalPlaylist>) {
        val array = JSONArray()
        playlists.forEach { playlist ->
            val tracks = JSONArray()
            playlist.trackUris.forEach { tracks.put(it) }
            array.put(JSONObject()
                .put("id", playlist.id)
                .put("name", playlist.name)
                .put("tracks", tracks))
        }
        preferences.edit().putString(key, array.toString()).apply()
    }
}
