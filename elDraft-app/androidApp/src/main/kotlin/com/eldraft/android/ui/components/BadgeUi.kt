package com.eldraft.android.ui.components

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmOn
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Support
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.eldraft.android.R
import com.eldraft.domain.season.BadgeKey
import com.eldraft.domain.season.QuestFamily
import com.eldraft.domain.season.QuestTier

/*
 * Presentación de insignias y retos (capa 3b): nombre, cómo se gana, frase de la
 * mascota e ícono por clave, igual que PointReasonUi hace con los motivos de puntos.
 * Las reglas (qué cuenta, metas, orden) viven en shared/domain/season/Badges.kt.
 */

/** Nombre de la insignia ("Salvavidas"). */
@StringRes
fun BadgeKey.nameRes(): Int = when (this) {
    BadgeKey.DEBUT -> R.string.badge_debut_name
    BadgeKey.SALVAVIDAS -> R.string.badge_salvavidas_name
    BadgeKey.TROTAMUNDOS -> R.string.badge_trotamundos_name
    BadgeKey.RECOCHERO -> R.string.badge_recochero_name
    BadgeKey.PUNTUAL -> R.string.badge_puntual_name
    BadgeKey.MURO -> R.string.badge_muro_name
    BadgeKey.ORGANIZADOR_DE_HIERRO -> R.string.badge_organizador_de_hierro_name
    BadgeKey.COMPANERO_DE_ORO -> R.string.badge_companero_de_oro_name
    BadgeKey.MADRUGADOR -> R.string.badge_madrugador_name
    BadgeKey.UNKNOWN -> R.string.badge_unknown_name
}

/** Cómo se gana (hoja de detalle de una bloqueada). */
@StringRes
fun BadgeKey.howRes(): Int = when (this) {
    BadgeKey.DEBUT -> R.string.badge_debut_how
    BadgeKey.SALVAVIDAS -> R.string.badge_salvavidas_how
    BadgeKey.TROTAMUNDOS -> R.string.badge_trotamundos_how
    BadgeKey.RECOCHERO -> R.string.badge_recochero_how
    BadgeKey.PUNTUAL -> R.string.badge_puntual_how
    BadgeKey.MURO -> R.string.badge_muro_how
    BadgeKey.ORGANIZADOR_DE_HIERRO -> R.string.badge_organizador_de_hierro_how
    BadgeKey.COMPANERO_DE_ORO -> R.string.badge_companero_de_oro_how
    BadgeKey.MADRUGADOR -> R.string.badge_madrugador_how
    BadgeKey.UNKNOWN -> R.string.badge_unknown_how
}

/** La frase pícara de la mascota cuando ya es tuya (hoja de detalle y celebración). */
@StringRes
fun BadgeKey.quoteRes(): Int = when (this) {
    BadgeKey.DEBUT -> R.string.badge_debut_quote
    BadgeKey.SALVAVIDAS -> R.string.badge_salvavidas_quote
    BadgeKey.TROTAMUNDOS -> R.string.badge_trotamundos_quote
    BadgeKey.RECOCHERO -> R.string.badge_recochero_quote
    BadgeKey.PUNTUAL -> R.string.badge_puntual_quote
    BadgeKey.MURO -> R.string.badge_muro_quote
    BadgeKey.ORGANIZADOR_DE_HIERRO -> R.string.badge_organizador_de_hierro_quote
    BadgeKey.COMPANERO_DE_ORO -> R.string.badge_companero_de_oro_quote
    BadgeKey.MADRUGADOR -> R.string.badge_madrugador_quote
    BadgeKey.UNKNOWN -> R.string.badge_unknown_quote
}

/** Ícono Material de la insignia, dentro de su medallón ([BadgeMedallion]). */
fun BadgeKey.icon(): ImageVector = when (this) {
    BadgeKey.DEBUT -> Icons.Filled.RocketLaunch
    BadgeKey.SALVAVIDAS -> Icons.Filled.Support
    BadgeKey.TROTAMUNDOS -> Icons.Filled.Explore
    BadgeKey.RECOCHERO -> Icons.Filled.Celebration
    BadgeKey.PUNTUAL -> Icons.Filled.AlarmOn
    BadgeKey.MURO -> Icons.Filled.Shield
    BadgeKey.ORGANIZADOR_DE_HIERRO -> Icons.Filled.Campaign
    BadgeKey.COMPANERO_DE_ORO -> Icons.Filled.Handshake
    BadgeKey.MADRUGADOR -> Icons.Filled.WbTwilight
    BadgeKey.UNKNOWN -> Icons.Filled.EmojiEvents
}

/**
 * Nombres de varias insignias en una frase ("Debut", "Debut y Muro", "Debut,
 * Muro y Salvavidas") para la celebración.
 */
@Composable
fun badgeNames(keys: List<BadgeKey>): String {
    val names = keys.map { stringResource(it.nameRes()) }
    return when (names.size) {
        0 -> ""
        1 -> names.first()
        else -> stringResource(
            R.string.badges_names_join,
            names.dropLast(1).joinToString(stringResource(R.string.badges_names_separator)),
            names.last(),
        )
    }
}

/** Título y mensaje de la celebración de insignias nuevas (una o varias). */
@Composable
fun badgeCelebrationTitle(keys: List<BadgeKey>): String =
    if (keys.size == 1) {
        stringResource(R.string.badges_celebration_title_one)
    } else {
        pluralStringResource(R.plurals.badges_celebration_title_many, keys.size, keys.size)
    }

@Composable
fun badgeCelebrationMessage(keys: List<BadgeKey>): String =
    if (keys.size == 1) {
        val key = keys.first()
        stringResource(R.string.badges_celebration_message_one, stringResource(key.nameRes()), stringResource(key.quoteRes()))
    } else {
        stringResource(R.string.badges_celebration_message_many, badgeNames(keys))
    }

// ---------------------------------------------------------------------------
// Retos de la semana
// ---------------------------------------------------------------------------

/** Texto del reto según su familia, con la meta como cantidad ("Juega 2 partidos con QR"). */
@PluralsRes
fun QuestFamily.textRes(): Int = when (this) {
    QuestFamily.PLAY -> R.plurals.quest_play
    QuestFamily.EARLY -> R.plurals.quest_early
    QuestFamily.NEW_VENUE -> R.plurals.quest_new_venue
    QuestFamily.FAIR_PLAY -> R.plurals.quest_fair_play
    QuestFamily.UNKNOWN -> R.plurals.quest_unknown
}

/** Ícono del reto según su familia. */
fun QuestFamily.icon(): ImageVector = when (this) {
    QuestFamily.PLAY -> Icons.Filled.SportsSoccer
    QuestFamily.EARLY -> Icons.Filled.Schedule
    QuestFamily.NEW_VENUE -> Icons.Filled.Place
    QuestFamily.FAIR_PLAY -> MetricIcons.Sportsmanship
    QuestFamily.UNKNOWN -> Icons.Filled.Flag
}

/** Rótulo del nivel ("Fácil", "Media", "Difícil"). */
@StringRes
fun QuestTier.labelRes(): Int = when (this) {
    QuestTier.EASY -> R.string.quest_tier_easy
    QuestTier.MEDIUM -> R.string.quest_tier_medium
    QuestTier.HARD -> R.string.quest_tier_hard
    QuestTier.UNKNOWN -> R.string.quest_tier_unknown
}
