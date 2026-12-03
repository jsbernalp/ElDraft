#!/usr/bin/env bash
# Ayudante de la skill /probar: habla con el backend LOCAL en perfil de pruebas.
# Uso: .claude/skills/probar/probar.sh <comando> [args]   (desde elDraft-app/)
# Un "usuario" se puede dar como id (uuid), correo, nombre (parcial) o "bot:<nombre>".
set -euo pipefail

API="${ELDRAFT_API:-http://localhost:8080/api/v1}"
PG=(docker exec -i eldraft-postgres psql -U eldraft -d eldraft -At -F '|' -v ON_ERROR_STOP=1)

die() { echo "ERROR: $*" >&2; exit 1; }
sql() { "${PG[@]}" -c "$1"; }
esc() { printf "%s" "$1" | sed "s/'/''/g"; }

# Fila "id|firebase_uid|name" de un usuario.
user_row() {
  local q; q=$(esc "$1")
  local row
  row=$(sql "select id, firebase_uid, name from users
             where id::text = '$q' or lower(email) = lower('$q') or firebase_uid = '$q'
                or lower(name) like lower('%$q%')
             order by (id::text = '$q') desc, created_at limit 2")
  [ -n "$row" ] || die "no encontré al usuario '$1' (prueba: $0 usuarios)"
  [ "$(printf "%s\n" "$row" | wc -l | tr -d ' ')" = 1 ] || die "'$1' coincide con varios usuarios; usa el id o el correo:
$row"
  printf "%s" "$row"
}

# JWT de un usuario. Con auth MOCK, el token plano = firebase_uid inicia sesión como él.
token_for() {
  local uid
  if [[ "$1" == bot:* ]]; then uid="probar-${1#bot:}"; else uid=$(user_row "$1" | cut -d'|' -f2); fi
  curl -sf -X POST "$API/auth/login" -H 'Content-Type: application/json' \
    -d "$(jq -n --arg t "$uid" '{firebaseToken:$t}')" | jq -er .token \
    || die "login falló para '$1' (¿backend arriba y en auth mock?)"
}
user_id() {
  if [[ "$1" == bot:* ]]; then token_for "$1" >/dev/null; user_row "probar-${1#bot:}" | cut -d'|' -f1
  else user_row "$1" | cut -d'|' -f1; fi
}

# call <usuario> <MÉTODO> <ruta> [json]
call() {
  local tok; tok=$(token_for "$1")
  local args=(-s -w '\nHTTP %{http_code}\n' -X "$2" "$API$3" -H "Authorization: Bearer $tok")
  [ $# -ge 4 ] && args+=(-H 'Content-Type: application/json' -d "$4")
  curl "${args[@]}"
}

cmd="${1:-ayuda}"; shift || true
case "$cmd" in
  estado)
    echo "== Backend"; curl -sf "${API%/api/v1}/health" >/dev/null 2>&1 && echo "health OK" || echo "backend NO responde en ${API%/api/v1}"
    echo "== Reglas"; curl -s "$API/rules" | jq -c . || echo "sin /rules (¿backend viejo o caído?)"
    echo "== Hora del Mac: $(date '+%Y-%m-%d %H:%M:%S %Z')"
    if command -v adb >/dev/null && adb get-state >/dev/null 2>&1; then
      echo "== Emulador: zona $(adb shell getprop persist.sys.timezone | tr -d '\r'), hora $(adb shell date '+%H:%M:%S' | tr -d '\r')"
    else echo "== Emulador: no hay dispositivo adb conectado"; fi ;;
  zona)  # pone el emulador en hora de Bogotá
    adb shell settings put global auto_time_zone 0
    adb shell service call alarm 3 s16 America/Bogota >/dev/null
    echo "zona del emulador: $(adb shell getprop persist.sys.timezone | tr -d '\r')" ;;
  usuarios)
    sql "select id, coalesce(email,'-'), name, firebase_uid from users order by created_at" | column -t -s'|' ;;
  partidos)
    sql "select c.id, to_char(c.scheduled_at,'MM-DD HH24:MI'), c.status, c.ambiente, u.name,
                coalesce(c.address_text,'-'),
                (select count(*) from postulations p where p.convocatory_id=c.id and p.status='approved') as aprobados,
                (select count(*) from attendance_records a where a.convocatory_id=c.id) as llegadas
         from convocatories c join users u on u.id=c.organizer_id
         order by c.created_at desc limit ${1:-5}" | column -t -s'|' ;;
  bot)  # crea (o reusa) un usuario de prueba manejado por curl
    [ $# -ge 1 ] || die "uso: bot <nombre>"
    id=$(user_id "bot:$1"); echo "bot:$1 = $id" ;;
  postular)  # postular <usuario> <convocatoria> [posicion]
    [ $# -ge 2 ] || die "uso: postular <usuario> <convocatoria> [posicion]"
    call "$1" POST "/convocatories/$2/apply" "$(jq -n --arg p "${3:-Arquero}" '{position:$p}')" ;;
  aprobar)  # aprobar <convocatoria> [usuario-postulante]  (como organizador)
    [ $# -ge 1 ] || die "uso: aprobar <convocatoria> [usuario]"
    org=$(sql "select organizer_id from convocatories where id='$(esc "$1")'"); [ -n "$org" ] || die "convocatoria no encontrada"
    filter=""; [ $# -ge 2 ] && filter="and player_id='$(user_id "$2")'"
    for pid in $(sql "select id from postulations where convocatory_id='$(esc "$1")' and status='pending' $filter"); do
      call "$org" PUT "/postulations/$pid/approve"
    done ;;
  llegar)  # llegar <usuario> <convocatoria>  (llegada sin QR, como ese usuario)
    [ $# -ge 2 ] || die "uso: llegar <usuario> <convocatoria>"
    call "$1" POST /dev/attendance/scan "$(jq -n --arg c "$2" '{convocatoryId:$c}')" ;;
  calificar)  # calificar <quien> <convocatoria> <a-quien> [deportividad=5]
    [ $# -ge 3 ] || die "uso: calificar <quien> <convocatoria> <a-quien> [deportividad]"
    call "$1" POST /ratings "$(jq -n --arg c "$2" --arg r "$(user_id "$3")" --argjson s "${4:-5}" \
      '{convocatoryId:$c, ratedPlayerId:$r, skillScore:4, sportsmanshipScore:$s, responsibilityScore:5}')" ;;
  ciclo)     call "${1:-bot:sistema}" POST /dev/gamification/run ;;
  semana)    call "bot:sistema" POST /dev/week/advance "$(jq -n --argjson w "${1:-1}" '{weeks:$w}')" ;;
  retos)  # retos <usuario> [k_facil k_media k_dificil]
    [ $# -ge 1 ] || die "uso: retos <usuario> [k1 k2 k3]"
    u="$1"; shift
    if [ $# -eq 3 ]; then body=$(jq -n --arg a "$1" --arg b "$2" --arg c "$3" '{keys:[$a,$b,$c]}'); else body='{}'; fi
    call "$u" POST /dev/quests "$body" ;;
  temporada) call "$1" GET /me/season ;;
  insignias) call "$1" GET /me/badges ;;
  resumen)   call "$1" GET "/attendance/$2/summary" ;;
  puntos)  # puntos <usuario>: filas de trust_points
    sql "select to_char(awarded_at,'MM-DD HH24:MI'), reason, points, coalesce(score::text,'-'), convocatory_id
         from trust_points where player_id='$(user_id "$1")' order by awarded_at" | column -t -s'|' ;;
  sql) sql "$1" ;;
  *) sed -n '2,5p' "$0"; echo
     echo "comandos: estado | zona | usuarios | partidos [n] | bot <nombre> | postular <u> <conv> [pos]"
     echo "          aprobar <conv> [u] | llegar <u> <conv> | calificar <quien> <conv> <a-quien> [dep]"
     echo "          ciclo | semana [n] | retos <u> [k1 k2 k3] | temporada <u> | insignias <u>"
     echo "          resumen <u> <conv> | puntos <u> | sql '<consulta>'" ;;
esac
