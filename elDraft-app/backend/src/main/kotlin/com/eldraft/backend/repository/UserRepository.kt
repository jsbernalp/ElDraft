package com.eldraft.backend.repository

import com.eldraft.backend.auth.VerifiedIdentity
import com.eldraft.backend.db.tables.PlayerProfilesTable
import com.eldraft.backend.db.tables.TeamMembersTable
import com.eldraft.backend.db.tables.TeamsTable
import com.eldraft.backend.db.tables.UsersTable
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.inList
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.lowerCase
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.insertAndGetId
import org.jetbrains.exposed.sql.select
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import java.time.LocalDateTime
import java.util.UUID

/**
 * Nombre con el que queda un usuario tras borrar su cuenta. Lo ven otros jugadores
 * en el historial de partidos donde coincidieron, así que es texto de presentación.
 */
const val ANONYMIZED_NAME = "Jugador eliminado"

/** Prefijo con que [UserRepository.anonymize] invalida el `firebase_uid` de una cuenta borrada. */
const val ANONYMIZED_UID_PREFIX = "deleted:"

/** Vista de dominio de un usuario (sin acoplar a Exposed). */
data class UserRecord(
    val id: UUID,
    val firebaseUid: String,
    val name: String,
    val email: String?,
    val phone: String?,
    val avatarUrl: String?
)

/** Vista de dominio de la ficha técnica (El Cromo). */
data class PlayerProfileRecord(
    val userId: UUID,
    val positionPrimary: String,
    val positionSecondary: String?,
    val dominantFoot: String,
    val height: Int?,
    val build: String?,
    val speedRating: Int,
    val precisionRating: Int,
    val attendancePct: Double,
    val skillScore: Double,
    val sportsmanshipScore: Double,
    val responsibilityScore: Double,
    val totalMatches: Int,
    val cancelPenaltyCount: Int = 0,
)

/** Datos editables por el usuario al configurar su Cromo. */
data class ProfileUpsert(
    val positionPrimary: String,
    val positionSecondary: String?,
    val dominantFoot: String,
    val height: Int?,
    val build: String?
)

/** Destinatario de un push de convocatoria cercana. */
data class NearbyPlayer(
    val userId: UUID,
    val fcmToken: String,
)

open class UserRepository {

    /** Busca un usuario por su Firebase UID, o lo crea si no existe. */
    fun findOrCreateByIdentity(identity: VerifiedIdentity): UserRecord = transaction {
        val existing = UsersTable
            .selectAll()
            .where { UsersTable.firebaseUid eq identity.firebaseUid }
            .singleOrNull()

        if (existing != null) {
            existing.toUserRecord()
        } else {
            val newId = UsersTable.insertAndGetId {
                it[firebaseUid] = identity.firebaseUid
                it[name] = identity.name
                it[email] = identity.email
                it[avatarUrl] = identity.avatarUrl
                it[createdAt] = LocalDateTime.now()
            }.value
            UserRecord(
                id = newId,
                firebaseUid = identity.firebaseUid,
                name = identity.name,
                email = identity.email,
                phone = null,
                avatarUrl = identity.avatarUrl
            )
        }
    }

    open fun findById(userId: UUID): UserRecord? = transaction {
        UsersTable.selectAll()
            .where { UsersTable.id eq userId }
            .singleOrNull()
            ?.toUserRecord()
    }

    /**
     * Busca un usuario por correo sin distinguir mayúsculas. [normalized] debe
     * llegar ya con trim + lowercase (lo hace el servicio). Un usuario anonimizado
     * tiene el correo en null, así que nunca coincide.
     */
    open fun findByEmail(normalized: String): UserRecord? = transaction {
        UsersTable.selectAll()
            .where { UsersTable.email.lowerCase() eq normalized }
            .limit(1)
            .firstOrNull()
            ?.toUserRecord()
    }

    /** True si el usuario completó el onboarding (tiene ficha de jugador). */
    open fun hasProfile(userId: UUID): Boolean = transaction {
        PlayerProfilesTable.selectAll()
            .where { PlayerProfilesTable.userId eq userId }
            .limit(1)
            .any()
    }

    fun updatePhone(userId: UUID, phone: String): Boolean = transaction {
        UsersTable.update({ UsersTable.id eq userId }) {
            it[UsersTable.phone] = phone
        } > 0
    }

    /**
     * Actualiza el nombre y/o avatar URL del usuario.
     * Devuelve el [UserRecord] actualizado, o null si el usuario no existe.
     */
    fun updateAccount(userId: UUID, name: String, avatarUrl: String?): UserRecord? = transaction {
        val updated = UsersTable.update({ UsersTable.id eq userId }) {
            it[UsersTable.name] = name
            it[UsersTable.avatarUrl] = avatarUrl
        }
        if (updated == 0) null else findById(userId)
    }

    /**
     * Borrado de cuenta **por anonimización**. Google Play exige que toda app con
     * cuentas ofrezca borrarlas; aquí no se elimina la fila.
     *
     * El motivo: las calificaciones, asistencias y convocatorias de este usuario
     * están entrelazadas con las de OTROS jugadores. Borrar la fila en cascada les
     * cambiaría el historial —su porcentaje de asistencia y sus puntuaciones se
     * recalcularían sin partidos en los que sí estuvieron—, así que se borran los
     * datos personales y se conserva el nodo del historial.
     *
     * El `firebase_uid` se invalida para que un login posterior con la misma cuenta
     * de Google cree un usuario nuevo en vez de resucitar este. Se prefija con
     * "deleted:" sobre el propio id, que ya es único, para no chocar con el índice.
     *
     * Devuelve false si el usuario no existe.
     */
    fun anonymize(userId: UUID): Boolean = transaction {
        val updated = UsersTable.update({ UsersTable.id eq userId }) {
            it[name] = ANONYMIZED_NAME
            it[email] = null
            it[phone] = null
            it[avatarUrl] = null
            it[fcmToken] = null
            it[lastLat] = null
            it[lastLng] = null
            it[lastLocationAt] = null
            it[firebaseUid] = "$ANONYMIZED_UID_PREFIX$userId"
        }
        if (updated == 0) {
            false
        } else {
            // La columna geográfica de PostGIS se gestiona por SQL crudo, igual que
            // en updateLastLocation: Exposed no la mapea. Si no se limpia aquí, la
            // última ubicación del usuario seguiría viva en el índice espacial.
            exec("UPDATE users SET location = NULL WHERE id = '$userId';")

            // Equipos: a diferencia del historial, no son de nadie más que del
            // dueño, así que se borran. Primero los equipos propios (con todos sus
            // miembros, por la FK) y luego las membresías del usuario en equipos
            // ajenos, para que no siga apareciendo como miembro o invitado.
            val ownedTeams = TeamsTable.select(TeamsTable.id)
                .where { TeamsTable.ownerId eq userId }
                .map { it[TeamsTable.id].value }
            if (ownedTeams.isNotEmpty()) {
                TeamMembersTable.deleteWhere { TeamMembersTable.teamId inList ownedTeams }
                TeamsTable.deleteWhere { TeamsTable.id inList ownedTeams }
            }
            TeamMembersTable.deleteWhere { TeamMembersTable.playerId eq userId }
            true
        }
    }

    /** Guarda (o limpia) el token FCM del dispositivo del usuario. */
    fun updateFcmToken(userId: UUID, token: String?): Boolean = transaction {
        UsersTable.update({ UsersTable.id eq userId }) {
            it[fcmToken] = token
        } > 0
    }

    /** Token FCM del usuario, o null si no tiene uno registrado. */
    open fun getFcmToken(userId: UUID): String? = transaction {
        UsersTable.selectAll()
            .where { UsersTable.id eq userId }
            .singleOrNull()
            ?.get(UsersTable.fcmToken)
    }

    /**
     * Guarda la última ubicación conocida del usuario (lat/lng + timestamp) y
     * sincroniza la geografía PostGIS `location` en la misma transacción.
     * Devuelve false si el usuario no existe.
     */
    open fun updateLastLocation(userId: UUID, lat: Double, lng: Double): Boolean = transaction {
        val updated = UsersTable.update({ UsersTable.id eq userId }) {
            it[lastLat] = lat
            it[lastLng] = lng
            it[lastLocationAt] = LocalDateTime.now()
        }
        if (updated == 0) {
            false
        } else {
            exec(
                """
                UPDATE users
                SET location = ST_SetSRID(ST_MakePoint($lng, $lat), 4326)::geography
                WHERE id = '$userId';
                """.trimIndent()
            )
            true
        }
    }

    /**
     * Jugadores a notificar cuando se crea una convocatoria: dentro de
     * [radiusMeters] del punto, con token FCM y ficha de jugador creada,
     * excluyendo al organizador. Usa el índice GIST vía ST_DWithin.
     */
    open fun findNearbyPlayersToNotify(
        lat: Double,
        lng: Double,
        radiusMeters: Double,
        excludeUserId: UUID,
    ): List<NearbyPlayer> = transaction {
        val results = mutableListOf<NearbyPlayer>()
        val point = "ST_SetSRID(ST_MakePoint($lng, $lat), 4326)::geography"
        exec(
            """
            SELECT u.id, u.fcm_token
            FROM users u
            JOIN player_profiles p ON p.user_id = u.id
            WHERE u.fcm_token IS NOT NULL
              AND u.location IS NOT NULL
              AND u.id <> '$excludeUserId'
              AND ST_DWithin(u.location, $point, $radiusMeters);
            """.trimIndent()
        ) { rs ->
            while (rs.next()) {
                val token = rs.getString("fcm_token")
                if (!token.isNullOrBlank()) {
                    results.add(NearbyPlayer(UUID.fromString(rs.getString("id")), token))
                }
            }
        }
        results
    }

    fun getProfile(userId: UUID): PlayerProfileRecord? = transaction {
        PlayerProfilesTable.selectAll()
            .where { PlayerProfilesTable.userId eq userId }
            .singleOrNull()
            ?.toProfileRecord()
    }

    /** Crea o actualiza la ficha técnica del jugador. */
    fun upsertProfile(userId: UUID, data: ProfileUpsert): PlayerProfileRecord = transaction {
        val exists = PlayerProfilesTable.selectAll()
            .where { PlayerProfilesTable.userId eq userId }
            .empty().not()

        if (exists) {
            PlayerProfilesTable.update({ PlayerProfilesTable.userId eq userId }) {
                it[positionPrimary] = data.positionPrimary
                it[positionSecondary] = data.positionSecondary
                it[dominantFoot] = data.dominantFoot
                it[height] = data.height
                it[build] = data.build
            }
        } else {
            PlayerProfilesTable.insert {
                it[PlayerProfilesTable.userId] = userId
                it[positionPrimary] = data.positionPrimary
                it[positionSecondary] = data.positionSecondary
                it[dominantFoot] = data.dominantFoot
                it[height] = data.height
                it[build] = data.build
            }
        }

        getProfile(userId) ?: error("Perfil no encontrado tras upsert")
    }

    private fun ResultRow.toUserRecord() = UserRecord(
        id = this[UsersTable.id].value,
        firebaseUid = this[UsersTable.firebaseUid],
        name = this[UsersTable.name],
        email = this[UsersTable.email],
        phone = this[UsersTable.phone],
        avatarUrl = this[UsersTable.avatarUrl]
    )

    /** Incrementa en 1 el contador de penalizaciones por cancelación tardía. `open` para los tests de servicio. */
    open fun incrementCancelPenalty(userId: UUID): Unit = transaction {
        exec(
            """
            UPDATE player_profiles
            SET cancel_penalty_count = cancel_penalty_count + 1
            WHERE user_id = '$userId';
            """.trimIndent()
        )
    }

    private fun ResultRow.toProfileRecord() = PlayerProfileRecord(
        userId = this[PlayerProfilesTable.userId].value,
        positionPrimary = this[PlayerProfilesTable.positionPrimary],
        positionSecondary = this[PlayerProfilesTable.positionSecondary],
        dominantFoot = this[PlayerProfilesTable.dominantFoot],
        height = this[PlayerProfilesTable.height],
        build = this[PlayerProfilesTable.build],
        speedRating = this[PlayerProfilesTable.speedRating],
        precisionRating = this[PlayerProfilesTable.precisionRating],
        attendancePct = this[PlayerProfilesTable.attendancePct],
        skillScore = this[PlayerProfilesTable.skillScore],
        sportsmanshipScore = this[PlayerProfilesTable.sportsmanshipScore],
        responsibilityScore = this[PlayerProfilesTable.responsibilityScore],
        totalMatches = this[PlayerProfilesTable.totalMatches],
        cancelPenaltyCount = this[PlayerProfilesTable.cancelPenaltyCount],
    )
}
