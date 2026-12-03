package com.eldraft.domain.rules

/**
 * Las reglas del perfil de pruebas tal como las publica el backend (contrato de
 * `GET /api/v1/rules` con `-PtestProfile`). En main no existen: la app nunca las
 * inventa, solo las recibe.
 */
val TESTING_RULES = GameRules(
    profile = RulesProfile.TESTING,
    createMinLeadMinutes = 2,
    scanOpensBeforeMinutes = 2,
    scanClosesAfterMinutes = 5,
    matchEndMinutes = 5,
    noShowOpensAfterMinutes = 1,
    noShowClosesAfterMinutes = 30,
    declarationClosesAfterMinutes = 30,
    unrecordedVisibleForMinutes = 10,
    teamWindowOptionsMinutes = listOf(1, 2, 5, 10),
    teamWindowMinLeadMinutes = 2,
    minAttendees = 1,
)

const val TESTING_RULES_JSON =
    """{"profile":"testing","createMinLeadMinutes":2,"scanOpensBeforeMinutes":2,"scanClosesAfterMinutes":5,"matchEndMinutes":5,"noShowOpensAfterMinutes":1,"noShowClosesAfterMinutes":30,"declarationClosesAfterMinutes":30,"unrecordedVisibleForMinutes":10,"teamWindowOptionsMinutes":[1,2,5,10],"teamWindowMinLeadMinutes":2,"minAttendees":1}"""

const val PRODUCTION_RULES_JSON =
    """{"profile":"production","createMinLeadMinutes":60,"scanOpensBeforeMinutes":60,"scanClosesAfterMinutes":45,"matchEndMinutes":45,"noShowOpensAfterMinutes":15,"noShowClosesAfterMinutes":2880,"declarationClosesAfterMinutes":2880,"unrecordedVisibleForMinutes":1440,"teamWindowOptionsMinutes":[30,60,120,360],"teamWindowMinLeadMinutes":60,"minAttendees":4}"""
