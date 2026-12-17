package com.mimusicamusica94.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.mimusicamusica94.data.AudioRepository
import com.mimusicamusica94.model.AudioTrack
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MusicViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = AudioRepository(application)
    val player: ExoPlayer = ExoPlayer.Builder(application).build()

    // Lista maestra completa (se mantiene intacta para la navegación de cola)
    private val _allAudioList = MutableStateFlow<List<AudioTrack>>(emptyList())

    // Texto de búsqueda en tiempo real
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    // Lista filtrada que observa la UI
    val filteredAudioList: StateFlow<List<AudioTrack>> = combine(_allAudioList, _searchQuery) { list, query ->
        if (query.isBlank()) {
            list
        } else {
            val lowerQuery = query.trim().lowercase()
            list.filter { track ->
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

    // Nuevos estados: Shuffle y Repeat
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

    fun toggleShuffle() {
        _isShuffleEnabled.value = !_isShuffleEnabled.value
    }

    fun cycleRepeatMode() {
        val nextMode = when (_repeatMode.value) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        _repeatMode.value = nextMode
    }

    fun playTrack(track: AudioTrack) {
        _currentTrack.value = track
        _currentPosition.value = 0L
        _totalDuration.value = track.duration

        val mediaItem = MediaItem.fromUri(track.uri)
        player.setMediaItem(mediaItem)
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

    private fun handleTrackEnded() {
        if (_repeatMode.value == Player.REPEAT_MODE_ONE) {
            seekTo(0L)
            player.play()
        } else {
            playNext(autoTriggered = true)
        }
    }

    fun playNext(autoTriggered: Boolean = false) {
        val list = _allAudioList.value
        val current = _currentTrack.value ?: return
        if (list.isEmpty()) return

        // Si Shuffle está activo y hay más de 1 canción, elige una distinta al azar
        if (_isShuffleEnabled.value && list.size > 1) {
            val candidates = list.filter { it.id != current.id }
            playTrack(candidates.random())
            return
        }

        val currentIndex = list.indexOfFirst { it.id == current.id }
        if (currentIndex != -1 && currentIndex + 1 < list.size) {
            playTrack(list[currentIndex + 1])
        } else if (!autoTriggered || _repeatMode.value == Player.REPEAT_MODE_ALL) {
            // Vuelve al inicio si el usuario presionó "Siguiente" o si Repeat All está activo
            playTrack(list[0])
        }
    }

    fun playPrevious() {
        if (player.currentPosition > 3000L) {
            seekTo(0L)
            return
        }
        val list = _allAudioList.value
        val current = _currentTrack.value ?: return
        val currentIndex = list.indexOfFirst { it.id == current.id }
        if (currentIndex > 0) {
            playTrack(list[currentIndex - 1])
        }
    }

    override fun onCleared() {
        super.onCleared()
        player.release()
    }
}