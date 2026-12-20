package com.mimusicamusica94.model

import android.net.Uri
import java.io.File

data class AudioTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val duration: Long,
    val uri: Uri,
    val path: String
){
    // Extrae el nombre de la carpeta contenedora (ej. "Music", "Download", "Rock 90s")
    val folderName: String
        get() = File(path).parentFile?.name ?: "Desconocida"

    // Ruta completa de la carpeta (útil para diferenciar carpetas con igual nombre en Interna vs SD)
    val folderPath: String
        get() = File(path).parent ?: ""
}