package com.mimusicamusica94.ui


import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import com.google.common.util.concurrent.ListenableFuture
import com.mimusicamusica94.data.AudioRepository
import com.mimusicamusica94.data.db.FavoriteEntity
import com.mimusicamusica94.data.db.MusicDatabase
import com.mimusicamusica94.data.db.PlaylistEntity
import com.mimusicamusica94.data.db.PlaylistTrackCrossRef
import com.mimusicamusica94.data.db.PlaylistWithTracks
import com.mimusicamusica94.model.AudioTrack
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job

//enum class LibraryFilter { ALL, FAVORITES, PLAYLIST }
enum class LibraryFilter { ALL, FAVORITES, PLAYLIST, ARTISTS, FOLDERS }

data class AudioGroup(
    val key: String,        // Ruta de carpeta o nombre exacto del artista
    val title: String,      // Nombre visible en la tarjeta
    val subtitle: String,   // Ej: "Memoria Interna" o "Artista"
    val trackCount: Int
)

class MusicViewModel(application: Application) : AndroidViewModel(application) {

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private val repository = AudioRepository(application)
    private val dao = MusicDatabase.getDatabase(application).musicDao()
    val player: ExoPlayer = ExoPlayer.Builder(application).build()

    private val _allAudioList = MutableStateFlow<List<AudioTrack>>(emptyList())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    // Filtros activos (Todas, Favoritas o una Playlist seleccionada)
    private val _currentFilter = MutableStateFlow(LibraryFilter.ALL)
    val currentFilter: StateFlow<LibraryFilter> = _currentFilter.asStateFlow()

    private val _selectedPlaylistId = MutableStateFlow<Long?>(null)
    val selectedPlaylistId: StateFlow<Long?> = _selectedPlaylistId.asStateFlow()

    private val _selectedGroupKey = MutableStateFlow<String?>(null)
    val selectedGroupKey: StateFlow<String?> = _selectedGroupKey.asStateFlow()

    // Estado del temporizador de apagado (milisegundos restantes, null = apagado)
    private val _sleepTimerRemainingMs = MutableStateFlow<Long?>(null)
    val sleepTimerRemainingMs: StateFlow<Long?> = _sleepTimerRemainingMs.asStateFlow()

    private var sleepTimerJob: Job? = null

    // Flujos reactivos desde Room
    val favoriteIds: StateFlow<Set<Long>> = dao.getAllFavoriteIds()
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val playlists: StateFlow<List<PlaylistWithTracks>> = dao.getPlaylistsWithTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Lista final filtrada por pestaña (Todas / Favoritas / Playlist) + Búsqueda
    val displayedAudioList: StateFlow<List<AudioTrack>> = combine(
        _allAudioList,
        _searchQuery,
        _currentFilter,
        _selectedPlaylistId,
        _selectedGroupKey,
        favoriteIds,
        playlists
    ) { args ->
        @Suppress("UNCHECKED_CAST")
        val allTracks = args[0] as List<AudioTrack>
        val query = args[1] as String
        val filter = args[2] as LibraryFilter
        val playlistId = args[3] as Long?
        val groupKey = args[4] as String?
        @Suppress("UNCHECKED_CAST")
        val favSet = args[5] as Set<Long>
        @Suppress("UNCHECKED_CAST")
        val allPlaylists = args[6] as List<PlaylistWithTracks>

        val categoryFiltered = when (filter) {
            LibraryFilter.ALL -> allTracks
            LibraryFilter.FAVORITES -> allTracks.filter { it.id in favSet }
            LibraryFilter.PLAYLIST -> {
                val targetPlaylist = allPlaylists.find { it.playlist.playlistId == playlistId }
                val trackIdsInPlaylist = targetPlaylist?.trackRefs?.map { it.trackId }?.toSet() ?: emptySet()
                allTracks.filter { it.id in trackIdsInPlaylist }
            }
            LibraryFilter.ARTISTS -> {
                if (groupKey == null) emptyList()
                else allTracks.filter { it.artist.ifBlank { "Artista desconocido" } == groupKey }
            }
            LibraryFilter.FOLDERS -> {
                if (groupKey == null) emptyList()
                else allTracks.filter { it.folderPath == groupKey }
            }
        }

        if (query.isBlank()) {
            categoryFiltered
        } else {
            val lowerQuery = query.trim().lowercase()
            categoryFiltered.filter { track ->
                track.title.lowercase().contains(lowerQuery) ||
                        track.artist.lowercase().contains(lowerQuery)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _currentTrack = MutableStateFlow<AudioTrack?>(null)
    val currentTrack: StateFlow<AudioTrack?> = _currentTrack.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _currentPosition = MutableStateFlow(0L)
    val currentPosition: StateFlow<Long> = _currentPosition.asStateFlow()

    private val _totalDuration = MutableStateFlow(0L)
    val totalDuration: StateFlow<Long> = _totalDuration.asStateFlow()

    private val _isShuffleEnabled = MutableStateFlow(false)
    val isShuffleEnabled: StateFlow<Boolean> = _isShuffleEnabled.asStateFlow()

    private val _repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                _isPlaying.value = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    _totalDuration.value = player.duration.coerceAtLeast(0L)
                } else if (playbackState == Player.STATE_ENDED) {
                    handleTrackEnded()
                }
            }

            // 👇 NUEVO: se dispara al cambiar de canción desde la notificación, audífonos o la app
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val newId = mediaItem?.mediaId?.toLongOrNull() ?: return
                val matchedTrack = _allAudioList.value.find { it.id == newId }
                if (matchedTrack != null) {
                    _currentTrack.value = matchedTrack
                    _currentPosition.value = 0L
                    _totalDuration.value =
                        player.duration.takeIf { it > 0L } ?: matchedTrack.duration
                }
            }
        })

        viewModelScope.launch {
            while (true) {
                if (player.isPlaying) {
                    _currentPosition.value = player.currentPosition.coerceAtLeast(0L)
                }
                delay(500L)
            }
        }
    }

    fun loadAudioFiles() {
        viewModelScope.launch {
            _allAudioList.value = repository.getAllAudioFiles()
        }
    }

    fun onSearchQueryChanged(newQuery: String) {
        _searchQuery.value = newQuery
    }

    fun selectFilter(filter: LibraryFilter, playlistId: Long? = null) {
        _currentFilter.value = filter
        _selectedPlaylistId.value = playlistId
        _selectedGroupKey.value = null // Al cambiar de chip, reiniciamos el grupo abierto
    }

    fun selectGroup(key: String) {
        _selectedGroupKey.value = key
    }

    fun clearSelectedGroup() {
        _selectedGroupKey.value = null
    }

    // --- ACCIONES DE FAVORITOS Y PLAYLISTS ---
    fun toggleFavorite(trackId: Long) {
        viewModelScope.launch {
            if (trackId in favoriteIds.value) {
                dao.removeFavorite(trackId)
            } else {
                dao.addFavorite(FavoriteEntity(trackId = trackId))
            }
        }
    }

    fun createPlaylist(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            dao.createPlaylist(PlaylistEntity(name = name.trim()))
        }
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch {
            dao.renamePlaylist(playlistId = playlistId, newName = newName.trim())
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            // 1. Borramos los vínculos de canciones de esa lista
            dao.clearPlaylistTracks(playlistId)
            // 2. Borramos la playlist
            dao.deletePlaylist(playlistId)
            // 3. Si el usuario estaba viendo esa playlist, regresamos a "Todas"
            if (_selectedPlaylistId.value == playlistId) {
                selectFilter(LibraryFilter.ALL, null)
            }
        }
    }

    fun addTrackToPlaylist(playlistId: Long, trackId: Long) {
        viewModelScope.launch {
            dao.addTrackToPlaylist(PlaylistTrackCrossRef(playlistId = playlistId, trackId = trackId))
        }
    }

    fun removeTrackFromCurrentPlaylist(trackId: Long) {
        val playlistId = _selectedPlaylistId.value ?: return
        viewModelScope.launch {
            dao.removeTrackFromPlaylist(playlistId = playlistId, trackId = trackId)
        }
    }

    // --- CONTROLES DE REPRODUCCIÓN ---
    fun toggleShuffle() {
        val newValue = !_isShuffleEnabled.value
        _isShuffleEnabled.value = newValue
        player.shuffleModeEnabled = newValue
    }

    fun toggleRepeatMode() {
        val nextMode = when (_repeatMode.value) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        _repeatMode.value = nextMode
        player.repeatMode = nextMode
    }

    fun playTrack(track: AudioTrack) {
        val queue = displayedAudioList.value.ifEmpty { _allAudioList.value }
        val startIndex = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)

        _currentTrack.value = track
        _currentPosition.value = 0L
        _totalDuration.value = track.duration

        val mediaItems = queue.map { it.toMediaItem() }
        player.setMediaItems(mediaItems, startIndex, 0L)
        player.prepare()
        player.play()
    }

    fun togglePlayPause() {
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE && _currentTrack.value != null) {
                player.prepare()
            }
            player.play()
        }
    }

    fun seekTo(positionMs: Long) {
        player.seekTo(positionMs)
        _currentPosition.value = positionMs
    }

    fun rewind() {
        val newPosition = (player.currentPosition - 10_000L).coerceAtLeast(0L)
        seekTo(newPosition)
    }

    fun forward() {
        val duration = player.duration.coerceAtLeast(0L)
        val newPosition = (player.currentPosition + 10_000L).coerceAtMost(duration)
        seekTo(newPosition)
    }

    fun stop() {
        player.stop()
        seekTo(0L)
        _isPlaying.value = false
    }

    fun startSleepTimer(minutes: Int) {
        // Si ya había un temporizador corriendo, lo cancelamos antes de iniciar el nuevo
        sleepTimerJob?.cancel()
        val totalMs = minutes * 60_000L
        _sleepTimerRemainingMs.value = totalMs

        sleepTimerJob = viewModelScope.launch {
            var remaining = totalMs
            while (remaining > 0L) {
                delay(1000L)
                remaining = (remaining - 1000L).coerceAtLeast(0L)
                _sleepTimerRemainingMs.value = remaining
            }
            // Al llegar a 0, pausamos la música y apagamos el indicador
            player.pause()
            _isPlaying.value = false
            _sleepTimerRemainingMs.value = null
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _sleepTimerRemainingMs.value = null
    }

    private fun handleTrackEnded() {
        if (_repeatMode.value == Player.REPEAT_MODE_ONE) {
            seekTo(0L)
            player.play()
        } else {
            playNext(autoTriggered = true)
        }
    }

    fun playNext(autoTriggered: Boolean = false) {
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.play()
        } else if (!autoTriggered && player.mediaItemCount > 0) {
            player.seekToDefaultPosition(0)
            player.play()
        }
    }

    private fun AudioTrack.toMediaItem(): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .build()

        return MediaItem.Builder()
            .setMediaId(id.toString()) // Crucial para sincronizar la pista actual con la UI
            .setUri(uri)
            .setMediaMetadata(metadata)
            .build()
    }


    // Genera la lista de Artistas o Carpetas agrupadas según el chip activo
    val currentGroups: StateFlow<List<AudioGroup>> = combine(
        _allAudioList,
        _currentFilter,
        _searchQuery
    ) { allTracks, filter, query ->
        val filteredByQuery = if (query.isBlank()) {
            allTracks
        } else {
            val lower = query.trim().lowercase()
            allTracks.filter {
                it.title.lowercase().contains(lower) ||
                        it.artist.lowercase().contains(lower) ||
                        it.folderName.lowercase().contains(lower)
            }
        }

        when (filter) {
            LibraryFilter.ARTISTS -> {
                filteredByQuery
                    .groupBy { it.artist.ifBlank { "Artista desconocido" } }
                    .map { (artistName, tracks) ->
                        AudioGroup(
                            key = artistName,
                            title = artistName,
                            subtitle = "Artista",
                            trackCount = tracks.size
                        )
                    }
                    .sortedBy { it.title.lowercase() }
            }
            LibraryFilter.FOLDERS -> {
                filteredByQuery
                    .groupBy { it.folderPath }
                    .map { (folderPath, tracks) ->
                        val sampleTrack = tracks.first()
                        val storageLabel = if (folderPath.contains("/storage/emulated/0")) {
                            "Interna"
                        } else {
                            "Externa (SD)"
                        }
                        AudioGroup(
                            key = folderPath,
                            title = sampleTrack.folderName,
                            subtitle = storageLabel,
                            trackCount = tracks.size
                        )
                    }
                    .sortedBy { it.title.lowercase() }
            }
            else -> emptyList()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun playPrevious() {
        if (player.currentPosition > 3000L) {
            seekTo(0L)
            return
        }
        if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
            player.play()
        }
    }

    override fun onCleared() {
        super.onCleared()
        player.release()
    }
}