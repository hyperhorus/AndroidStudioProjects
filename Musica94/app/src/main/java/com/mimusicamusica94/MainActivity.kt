package com.mimusicamusica94

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.mimusicamusica94.model.AudioTrack
import com.mimusicamusica94.ui.MusicViewModel
import com.mimusicamusica94.ui.AudioGroup
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.graphics.Color
import com.mimusicamusica94.data.db.PlaylistWithTracks
import com.mimusicamusica94.ui.LibraryFilter

class MainActivity : ComponentActivity() {
    private val musicViewModel: MusicViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    MusicAppScreen(viewModel = musicViewModel)
                }
            }
        }
    }
}

@Composable
fun MusicAppScreen(viewModel: MusicViewModel) {
    val selectedGroupKey by viewModel.selectedGroupKey.collectAsState()
    val currentGroups by viewModel.currentGroups.collectAsState()

    val audioList by viewModel.displayedAudioList.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val currentFilter by viewModel.currentFilter.collectAsState()
    val selectedPlaylistId by viewModel.selectedPlaylistId.collectAsState()
    val favoriteIds by viewModel.favoriteIds.collectAsState()
    val playlists by viewModel.playlists.collectAsState()

    val currentTrack by viewModel.currentTrack.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val currentPosition by viewModel.currentPosition.collectAsState()
    val totalDuration by viewModel.totalDuration.collectAsState()
    val isShuffleEnabled by viewModel.isShuffleEnabled.collectAsState()
    val repeatMode by viewModel.repeatMode.collectAsState()

    val isShowingGroupsList =
        (currentFilter == LibraryFilter.ARTISTS || currentFilter == LibraryFilter.FOLDERS) &&
                selectedGroupKey == null

    val sleepTimerRemainingMs by viewModel.sleepTimerRemainingMs.collectAsState()
    var showSleepTimerDialog by remember { mutableStateOf(false) }


    // Estados para diálogos modales
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var trackForPlaylistDialog by remember { mutableStateOf<AudioTrack?>(null) }

    var showPlaylistMenu by remember { mutableStateOf(false) }
    var playlistToRename by remember { mutableStateOf<PlaylistWithTracks?>(null) }
    var playlistToDelete by remember { mutableStateOf<PlaylistWithTracks?>(null) }

    // Obtenemos la playlist actualmente seleccionada (si el filtro está en PLAYLIST)
    val activePlaylist = remember(currentFilter, selectedPlaylistId, playlists) {
        if (currentFilter == LibraryFilter.PLAYLIST) {
            playlists.find { it.playlist.playlistId == selectedPlaylistId }
        } else {
            null
        }
    }

    val permissionToRequest = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    var hasPermission by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasPermission = isGranted
        if (isGranted) {
            viewModel.loadAudioFiles()
        }
    }

    LaunchedEffect(Unit) {
        launcher.launch(permissionToRequest)
    }

    Scaffold(
        bottomBar = {
            if (currentTrack != null) {
                PlayerControlsBar(
                    track = currentTrack!!,
                    isPlaying = isPlaying,
                    currentPosition = currentPosition,
                    totalDuration = totalDuration,
                    isShuffleEnabled = isShuffleEnabled,
                    repeatMode = repeatMode,
                    onSeek = { viewModel.seekTo(it) },
                    onPlayPause = { viewModel.togglePlayPause() },
                    onRewind = { viewModel.rewind() },
                    onForward = { viewModel.forward() },
                    onStop = { viewModel.stop() },
                    onPrevious = { viewModel.playPrevious() },
                    onNext = { viewModel.playNext() },
                    onToggleShuffle = { viewModel.toggleShuffle() },
                    onCycleRepeat = { viewModel.toggleRepeatMode() }
                )
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    // Botón Atrás cuando estamos dentro de un Artista o Carpeta
                    if (selectedGroupKey != null &&
                        (currentFilter == LibraryFilter.ARTISTS || currentFilter == LibraryFilter.FOLDERS)
                    ) {
                        IconButton(onClick = { viewModel.clearSelectedGroup() }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Volver")
                        }
                    }

                    val headerTitle = when {
                        activePlaylist != null -> "${activePlaylist.playlist.name} (${audioList.size})"
                        currentFilter == LibraryFilter.ARTISTS && selectedGroupKey == null -> "Artistas (${currentGroups.size})"
                        currentFilter == LibraryFilter.FOLDERS && selectedGroupKey == null -> "Carpetas (${currentGroups.size})"
                        currentFilter == LibraryFilter.ARTISTS && selectedGroupKey != null -> "$selectedGroupKey (${audioList.size})"
                        currentFilter == LibraryFilter.FOLDERS && selectedGroupKey != null -> {
                            val folderName = audioList.firstOrNull()?.folderName ?: "Carpeta"
                            "$folderName (${audioList.size})"
                        }
                        else -> "Mi Biblioteca (${audioList.size})"
                    }

                    Text(
                        text = headerTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Botón de Temporizador de apagado (Sleep Timer)
                TextButton(onClick = { showSleepTimerDialog = true }) {
                    Icon(
                        imageVector = Icons.Default.Timer,
                        contentDescription = "Temporizador de apagado",
                        tint = if (sleepTimerRemainingMs != null) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    if (sleepTimerRemainingMs != null) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = formatDuration(sleepTimerRemainingMs!!),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Solo mostramos el menú de tres puntos cuando estamos dentro de una Playlist
                if (activePlaylist != null) {
                    Box {
                        IconButton(onClick = { showPlaylistMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Opciones de playlist")
                        }
                        DropdownMenu(
                            expanded = showPlaylistMenu,
                            onDismissRequest = { showPlaylistMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Renombrar playlist") },
                                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                onClick = {
                                    showPlaylistMenu = false
                                    playlistToRename = activePlaylist
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Eliminar playlist", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    showPlaylistMenu = false
                                    playlistToDelete = activePlaylist
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Barra de búsqueda
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { viewModel.onSearchQueryChanged(it) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Buscar canción o artista...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Buscar") },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                            Icon(Icons.Default.Clear, contentDescription = "Limpiar búsqueda")
                        }
                    }
                },
                singleLine = true
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Selector horizontal de Filtros y Playlists
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    FilterChip(
                        selected = currentFilter == LibraryFilter.ALL,
                        onClick = { viewModel.selectFilter(LibraryFilter.ALL) },
                        label = { Text("Todas") }
                    )
                }
                item {
                    FilterChip(
                        selected = currentFilter == LibraryFilter.FAVORITES,
                        onClick = { viewModel.selectFilter(LibraryFilter.FAVORITES) },
                        label = { Text("Favoritas (${favoriteIds.size})") },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Favorite,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }

                item {
                    FilterChip(
                        selected = currentFilter == LibraryFilter.ARTISTS,
                        onClick = { viewModel.selectFilter(LibraryFilter.ARTISTS) },
                        label = { Text("Artistas") }
                    )
                }
                item {
                    FilterChip(
                        selected = currentFilter == LibraryFilter.FOLDERS,
                        onClick = { viewModel.selectFilter(LibraryFilter.FOLDERS) },
                        label = { Text("Carpetas") }
                    )
                }

                items(playlists, key = { it.playlist.playlistId }) { item ->
                    FilterChip(
                        selected = currentFilter == LibraryFilter.PLAYLIST &&
                                selectedPlaylistId == item.playlist.playlistId,
                        onClick = {
                            viewModel.selectFilter(LibraryFilter.PLAYLIST, item.playlist.playlistId)
                        },
                        label = { Text("${item.playlist.name} (${item.trackRefs.size})") }
                    )
                }
                item {
                    AssistChip(
                        onClick = { showCreatePlaylistDialog = true },
                        label = { Text("+ Nueva Playlist") }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            if (!hasPermission) {
                Button(onClick = { launcher.launch(permissionToRequest) }) {
                    Text("Conceder permiso de audio")
                }
            } else if (isShowingGroupsList) {
                if (currentGroups.isEmpty()) {
                    Text("No se encontraron grupos.")
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(currentGroups, key = { it.key }) { group ->
                            AudioGroupRow(
                                group = group,
                                isFolder = currentFilter == LibraryFilter.FOLDERS,
                                onClick = { viewModel.selectGroup(group.key) }
                            )
                        }
                    }
                }
            } else if (audioList.isEmpty()) {
                Text(
                    text = when {
                        searchQuery.isNotEmpty() -> "No hay coincidencias para \"$searchQuery\"."
                        currentFilter == LibraryFilter.FAVORITES -> "Aún no tienes canciones favoritas."
                        currentFilter == LibraryFilter.PLAYLIST -> "Esta playlist está vacía."
                        else -> "No se encontraron archivos de audio."
                    }
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(audioList, key = { it.id }) { track ->
                        AudioItemRow(
                            track = track,
                            isSelected = track.id == currentTrack?.id,
                            isFavorite = track.id in favoriteIds,
                            isInsidePlaylist = currentFilter == LibraryFilter.PLAYLIST,
                            onClick = { viewModel.playTrack(track) },
                            onToggleFavorite = { viewModel.toggleFavorite(track.id) },
                            onAddToPlaylistClick = { trackForPlaylistDialog = track },
                            onRemoveFromPlaylistClick = { viewModel.removeTrackFromCurrentPlaylist(track.id) }
                        )
                    }
                }
            }
        }
    }

    // Diálogo para crear una nueva Playlist
    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onDismiss = { showCreatePlaylistDialog = false },
            onConfirm = { name ->
                viewModel.createPlaylist(name)
                showCreatePlaylistDialog = false
            }
        )
    }

    // Diálogo para agregar una canción a una Playlist existente
    trackForPlaylistDialog?.let { selectedTrack ->
        AddToPlaylistDialog(
            track = selectedTrack,
            playlists = playlists,
            onDismiss = { trackForPlaylistDialog = null },
            onSelectPlaylist = { playlistId ->
                viewModel.addTrackToPlaylist(playlistId, selectedTrack.id)
                trackForPlaylistDialog = null
            },
            onCreateNewPlaylist = {
                trackForPlaylistDialog = null
                showCreatePlaylistDialog = true
            }
        )
    }

    //DIalogo aqui
    // Diálogo para Renombrar Playlist
    playlistToRename?.let { target ->
        RenamePlaylistDialog(
            currentName = target.playlist.name,
            onDismiss = { playlistToRename = null },
            onConfirm = { newName ->
                viewModel.renamePlaylist(target.playlist.playlistId, newName)
                playlistToRename = null
            }
        )
    }

    // Diálogo de confirmación para Eliminar Playlist
    playlistToDelete?.let { target ->
        DeletePlaylistDialog(
            playlistName = target.playlist.name,
            onDismiss = { playlistToDelete = null },
            onConfirm = {
                viewModel.deletePlaylist(target.playlist.playlistId)
                playlistToDelete = null
            }
        )
    }

    if (showSleepTimerDialog) {
        SleepTimerDialog(
            remainingMs = sleepTimerRemainingMs,
            onDismiss = { showSleepTimerDialog = false },
            onSelectMinutes = { minutes ->
                viewModel.startSleepTimer(minutes)
                showSleepTimerDialog = false
            },
            onCancelTimer = {
                viewModel.cancelSleepTimer()
                showSleepTimerDialog = false
            }
        )
    }
}


@Composable
fun AudioItemRow(
    track: AudioTrack,
    isSelected: Boolean,
    isFavorite: Boolean,
    isInsidePlaylist: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylistClick: () -> Unit,
    onRemoveFromPlaylistClick: () -> Unit
) {
    val storageType = if (track.path.contains("/storage/emulated/0")) "Interna" else "Externa (SD)"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${track.artist} • [$storageType] • ${formatDuration(track.duration)}",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            // Botón de Favorito (Corazón)
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Favorito",
                    tint = if (isFavorite) Color.Red else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Botón para agregar a playlist o quitar si ya estamos dentro de una
            if (isInsidePlaylist) {
                IconButton(onClick = onRemoveFromPlaylistClick) {
                    Icon(Icons.Default.Delete, contentDescription = "Quitar de playlist")
                }
            } else {
                IconButton(onClick = onAddToPlaylistClick) {
                    Icon(Icons.Default.PlaylistAdd, contentDescription = "Agregar a playlist")
                }
            }
        }
    }
}

@Composable
fun CreatePlaylistDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var playlistName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nueva Playlist") },
        text = {
            OutlinedTextField(
                value = playlistName,
                onValueChange = { playlistName = it },
                label = { Text("Nombre de la lista") },
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(playlistName) }) {
                Text("Crear")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
fun AddToPlaylistDialog(
    track: AudioTrack,
    playlists: List<PlaylistWithTracks>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (Long) -> Unit,
    onCreateNewPlaylist: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Agregar a Playlist") },
        text = {
            if (playlists.isEmpty()) {
                Text(
                    text = "Aún no tienes playlists creadas.",
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(playlists, key = { it.playlist.playlistId }) { playlistWithTracks ->
                        // 👇 Verificamos si el ID de la canción ya está en las referencias de esta playlist
                        val alreadyInPlaylist = playlistWithTracks.trackRefs.any { it.trackId == track.id }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !alreadyInPlaylist) {
                                    onSelectPlaylist(playlistWithTracks.playlist.playlistId)
                                }
                                .padding(vertical = 12.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = playlistWithTracks.playlist.name,
                                    fontWeight = if (alreadyInPlaylist) FontWeight.Bold else FontWeight.Normal,
                                    color = if (alreadyInPlaylist) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (alreadyInPlaylist) "Ya está en esta lista"
                                    else "${playlistWithTracks.trackRefs.size} canciones",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (alreadyInPlaylist) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }

                            // 👇 Palomita visual cuando la canción ya pertenece a la playlist
                            if (alreadyInPlaylist) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Ya agregada",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCreateNewPlaylist) {
                Text("Nueva playlist")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar")
            }
        }
    )
}

@Composable
fun PlayerControlsBar(
    track: AudioTrack,
    isPlaying: Boolean,
    currentPosition: Long,
    totalDuration: Long,
    isShuffleEnabled: Boolean,
    repeatMode: Int,
    onSeek: (Long) -> Unit,
    onPlayPause: () -> Unit,
    onRewind: () -> Unit,
    onForward: () -> Unit,
    onStop: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit
) {
    Surface(
        tonalElevation = 8.dp,
        shadowElevation = 8.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = track.title,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            val safeDuration = totalDuration.coerceAtLeast(1L).toFloat()
            val sliderValue = currentPosition.coerceIn(0L, totalDuration.coerceAtLeast(0L)).toFloat()

            Slider(
                value = sliderValue,
                onValueChange = { newValue -> onSeek(newValue.toLong()) },
                valueRange = 0f..safeDuration,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatDuration(currentPosition),
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    text = formatDuration(totalDuration),
                    style = MaterialTheme.typography.labelSmall
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Fila completa de controles (incluye Shuffle y Repeat en los extremos)
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Botón Shuffle
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        imageVector = Icons.Default.Shuffle,
                        contentDescription = "Modo aleatorio",
                        tint = if (isShuffleEnabled) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onPrevious) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Anterior")
                }
                IconButton(onClick = onRewind) {
                    Icon(Icons.Default.FastRewind, contentDescription = "Retroceder 10s")
                }
                FilledIconButton(onClick = onPlayPause) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pausar" else "Reproducir"
                    )
                }
                IconButton(onClick = onStop) {
                    Icon(Icons.Default.Stop, contentDescription = "Detener")
                }
                IconButton(onClick = onForward) {
                    Icon(Icons.Default.FastForward, contentDescription = "Adelantar 10s")
                }
                IconButton(onClick = onNext) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Siguiente")
                }
                // Botón Repeat (Off -> All -> One)
                IconButton(onClick = onCycleRepeat) {
                    val repeatIcon = if (repeatMode == Player.REPEAT_MODE_ONE) {
                        Icons.Default.RepeatOne
                    } else {
                        Icons.Default.Repeat
                    }
                    val repeatTint = if (repeatMode != Player.REPEAT_MODE_OFF) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Icon(
                        imageVector = repeatIcon,
                        contentDescription = "Modo repetir",
                        tint = repeatTint
                    )
                }
            }
        }
    }
}


@Composable
fun RenamePlaylistDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var updatedName by remember { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Renombrar Playlist") },
        text = {
            OutlinedTextField(
                value = updatedName,
                onValueChange = { updatedName = it },
                label = { Text("Nuevo nombre") },
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(updatedName) },
                enabled = updatedName.isNotBlank()
            ) {
                Text("Guardar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
fun DeletePlaylistDialog(
    playlistName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Eliminar Playlist") },
        text = {
            Text("¿Estás seguro de que deseas eliminar la lista \"$playlistName\"? Tus archivos de audio no se borrarán del dispositivo.")
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Eliminar", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}



@Composable
fun AudioGroupRow(
    group: AudioGroup,
    isFolder: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isFolder) Icons.Default.Folder else Icons.Default.Person,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.title,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val countLabel = if (group.trackCount == 1) "1 canción" else "${group.trackCount} canciones"
                Text(
                    text = "${group.subtitle} • $countLabel",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = "Abrir"
            )
        }
    }
}

@Composable
fun SleepTimerDialog(
    remainingMs: Long?,
    onDismiss: () -> Unit,
    onSelectMinutes: (Int) -> Unit,
    onCancelTimer: () -> Unit
) {
    val options = listOf(15, 30, 60)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Temporizador de apagado") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (remainingMs != null) {
                    Text(
                        text = "La música se detendrá en ${formatDuration(remainingMs)}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                } else {
                    Text(
                        text = "Elige en cuánto tiempo deseas pausar la reproducción automáticamente:",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }

                options.forEach { minutes ->
                    TextButton(
                        onClick = { onSelectMinutes(minutes) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "$minutes minutos",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (remainingMs != null) {
                TextButton(onClick = onCancelTimer) {
                    Text("Desactivar", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar")
            }
        }
    )
}

fun formatDuration(durationMs: Long): String {
    val totalSeconds = durationMs / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%02d:%02d", minutes, seconds)
}