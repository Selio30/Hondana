package dev.hondana.app.ui

import dev.hondana.core.model.ReadingStatus

/** Nombre de cada estado de lectura en la interfaz. */
fun ReadingStatus.label(): String = when (this) {
    ReadingStatus.READING -> "Leyendo"
    ReadingStatus.PLAN_TO_READ -> "Por leer"
    ReadingStatus.COMPLETED -> "Completada"
    ReadingStatus.ON_HOLD -> "En pausa"
    ReadingStatus.DROPPED -> "Abandonada"
}
