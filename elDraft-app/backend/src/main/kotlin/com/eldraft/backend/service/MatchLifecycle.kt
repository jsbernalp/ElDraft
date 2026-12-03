package com.eldraft.backend.service

import com.eldraft.backend.repository.AttendanceDeclarationRepository
import com.eldraft.backend.repository.NoShowContext
import com.eldraft.backend.repository.NoShowRepository
import com.eldraft.backend.repository.RatingRepository
import java.time.LocalDateTime
import java.util.UUID

/**
 * Estado del registro de asistencia de un partido, tal como lo ve la tarjeta.
 *  - [RECORDED]: alguien escaneó el QR o el organizador declaró.
 *  - [UNRECORDED]: nada de lo anterior y ya no va a llegar: venció el plazo de
 *    declarar ([GameRules.declarationClosesAfter]) o el consenso marcó al
 *    organizador ausente (no puede declarar).
 *  - [PENDING]: el resto; el organizador todavía puede declarar.
 */
enum class AttendanceRecord(val key: String) {
    PENDING("pending"),
    RECORDED("recorded"),
    UNRECORDED("unrecorded"),
}

/**
 * Decide si una convocatoria YA TERMINADA sigue mereciendo un sitio en la lista
 * de quien la mira.
 *
 * El problema que resuelve: nada retiraba nunca un partido. `findByOrganizer`
 * filtraba solo por status='active' y `findByPlayer` no filtraba nada, así que
 * cada partido creado se quedaba para siempre entre los que aún no empiezan.
 *
 * El criterio es "¿te queda algo por hacer aquí?", no "¿ya calificaste?". La
 * diferencia importa: calificar exige haber asistido (escanear, o quedar presente
 * en la declaración del organizador: "la declaración manda"), así que con el
 * criterio de "ya calificaste a todos" la tarjeta de quien no puede calificar no
 * se iría jamás. Sin nada que hacer, la tarjeta se va.
 *
 * Los plazos: declarar la asistencia cierra a inicio +
 * [GameRules.declarationClosesAfter] y el reporte de no-show a inicio +
 * [GameRules.noShowClosesAfter]. El organizador conserva la tarjeta hasta ese
 * cierre aunque ya haya declarado, porque puede corregir la declaración.
 * Calificar no caduca: mientras quede alguien por calificar, el partido sigue
 * visible. Mientras el registro de asistencia siga
 * abierto ([AttendanceRecord.PENDING]) el jugador aprobado conserva la tarjeta
 * aunque aún no pueda calificar (ni reportar). Un partido sin registro
 * ([AttendanceRecord.UNRECORDED]) no deja nada por hacer, pero su tarjeta se
 * conserva hasta el cierre de la declaración + [GameRules.unrecordedVisibleFor]
 * para que se vea por qué no se pudo calificar.
 */
class MatchLifecycle(
    private val ratings: RatingRepository,
    private val declarations: AttendanceDeclarationRepository,
    private val noShow: NoShowRepository,
    private val rules: GameRules = GameRules.PRODUCTION,
) {

    /** True si el partido ya terminó ([GameRules.isOver]). */
    fun isOver(scheduledAt: LocalDateTime, now: LocalDateTime = LocalDateTime.now()): Boolean =
        rules.isOver(scheduledAt, now)

    /** Estado del registro de asistencia ([AttendanceRecord]). PENDING si la convocatoria no existe. */
    fun attendanceRecord(convocatoryId: UUID, now: LocalDateTime = LocalDateTime.now()): AttendanceRecord {
        val ctx = noShow.context(convocatoryId) ?: return AttendanceRecord.PENDING
        return attendanceRecord(convocatoryId, ctx, now)
    }

    /**
     * True si [userId] puede calificar en la convocatoria: escaneó, o quedó
     * presente en la declaración del organizador ([RatingRepository.canRate]).
     */
    fun canRate(convocatoryId: UUID, userId: UUID): Boolean =
        ratings.canRate(convocatoryId, userId)

    /**
     * Al organizador le queda algo mientras pueda declarar o CORREGIR la
     * asistencia (hasta [GameRules.declarationClosesAfter], haya declarado ya o
     * no, salvo que el consenso lo marcara ausente), o si le faltan jugadores por
     * calificar. Un partido sin registro sigue visible un margen
     * ([GameRules.unrecordedVisibleFor]).
     *
     * Sin jugadores aprobados no hay nada que declarar ni a quién calificar: ese
     * es el partido que nadie llegó a jugar, y se va en cuanto termina.
     */
    fun organizerHasPending(
        convocatoryId: UUID,
        organizerId: UUID,
        now: LocalDateTime = LocalDateTime.now(),
    ): Boolean {
        val ctx = noShow.context(convocatoryId) ?: return false
        if (declarations.approvedPlayers(convocatoryId).isEmpty()) return false
        if (unrecordedStillVisible(convocatoryId, ctx, now)) return true

        // Si el consenso ya lo marcó ausente no puede declarar: no estuvo, no
        // puede dar fe de quién llegó.
        // La declaración se puede corregir hasta que cierra el plazo, así que
        // haber declarado ya (organizerConfirmed) no retira la tarjeta.
        val canDeclare = !ctx.organizerNoShow &&
            now.isBefore(declarationClosesAt(ctx))
        return canDeclare || pendingRatings(convocatoryId, organizerId) > 0
    }

    /**
     * Al jugador (aprobado) le queda algo si puede calificar a alguien, si todavía
     * puede reportar que el organizador no llegó, o si el registro de asistencia
     * sigue abierto ([AttendanceRecord.PENDING]) y el partido ya terminó. Un
     * partido sin registro sigue visible un margen ([GameRules.unrecordedVisibleFor]).
     *
     * Lo segundo y lo tercero no son un detalle: si el organizador no apareció,
     * nadie escaneó el QR ni hay declaración, nadie puede calificar. Sin estas
     * condiciones la tarjeta desaparecería justo cuando el jugador más necesita
     * actuar. En particular, quien ya reportó el no-show sin consenso conserva la
     * tarjeta (con Calificar deshabilitado) hasta que el organizador declare, el
     * consenso lo marque ausente o venza el plazo de declaración. Con el registro
     * hecho ([AttendanceRecord.RECORDED]) quien no puede calificar no tiene nada
     * que hacer y la tarjeta se va.
     */
    fun playerHasPending(
        convocatoryId: UUID,
        playerId: UUID,
        now: LocalDateTime = LocalDateTime.now(),
    ): Boolean {
        val ctx = noShow.context(convocatoryId) ?: return false

        val reportClosesAt = ctx.scheduledAt.plus(rules.noShowClosesAfter)
        val canReportNoShow = now.isBefore(reportClosesAt) &&
            !ctx.organizerConfirmed &&
            !ctx.organizerNoShow &&
            !noShow.hasReported(convocatoryId, playerId)

        val awaitingRecord = isOver(ctx.scheduledAt, now) &&
            attendanceRecord(convocatoryId, ctx, now) == AttendanceRecord.PENDING

        return canReportNoShow ||
            awaitingRecord ||
            unrecordedStillVisible(convocatoryId, ctx, now) ||
            pendingRatings(convocatoryId, playerId) > 0
    }

    /**
     * True si el usuario ya tiene la asistencia registrada (escaneó el QR). La
     * UI lo usa para dejar de ofrecerle "Ya llegué" cuando ya llegó. Solo QR: la
     * declaración no cuenta aquí.
     */
    fun hasAttended(convocatoryId: UUID, userId: UUID): Boolean =
        ratings.attended(convocatoryId, userId)

    private fun declarationClosesAt(ctx: NoShowContext): LocalDateTime =
        ctx.scheduledAt.plus(rules.declarationClosesAfter)

    private fun attendanceRecord(convocatoryId: UUID, ctx: NoShowContext, now: LocalDateTime): AttendanceRecord =
        when {
            ctx.organizerConfirmed || ratings.hasAnyScan(convocatoryId) -> AttendanceRecord.RECORDED
            ctx.organizerNoShow || !now.isBefore(declarationClosesAt(ctx)) -> AttendanceRecord.UNRECORDED
            else -> AttendanceRecord.PENDING
        }

    /** True si el partido está sin registro y su tarjeta aún no cumple el margen de visibilidad. */
    private fun unrecordedStillVisible(convocatoryId: UUID, ctx: NoShowContext, now: LocalDateTime): Boolean =
        attendanceRecord(convocatoryId, ctx, now) == AttendanceRecord.UNRECORDED &&
            now.isBefore(declarationClosesAt(ctx).plus(rules.unrecordedVisibleFor))

    /**
     * Cuántas personas le faltan por calificar. Cero si no puede calificar
     * ([canRate]): ese partido ya no le pide nada.
     */
    private fun pendingRatings(convocatoryId: UUID, viewerId: UUID): Int {
        if (!ratings.canRate(convocatoryId, viewerId)) return 0
        return ratings.teammates(convocatoryId, viewerId).count { !it.alreadyRated }
    }
}
