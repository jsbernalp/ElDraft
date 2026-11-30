#!/usr/bin/env bash
#
# Sintetiza los efectos de sonido de la app (res/raw/sfx_*.ogg) con ffmpeg.
# Las frecuencias, formas de onda, duraciones y envolventes salen del prototipo
# "elDraft jugable" (WebAudio): cada nota es un oscilador con envolvente
# exponencial (ataque 6 ms hasta g, caída hasta 0,0001 en d) y la mezcla final
# se normaliza a un pico de PEAK_DB (-3 dBFS). Aquí cada nota es un aevalsrc, se retrasa con
# adelay, se mezcla con amix y un afade de 2 ms evita el clic inicial.
#
# Uso: ./scripts/sfx-sounds.sh
#
# Salida: estéreo, 44,1 kHz, Vorbis (el vorbis nativo de ffmpeg no codifica
# mono; Opus requiere API 29 y minSdk es 26). Falla si algún archivo pasa de 30 KB.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OUT_DIR="$SCRIPT_DIR/../androidApp/src/main/res/raw"
MAX_BYTES=$((30 * 1024))
MASTER=0.55
SR=44100
PEAK_DB=-3   # cada sonido se normaliza para que su pico quede aquí

command -v ffmpeg >/dev/null || { echo "Falta ffmpeg en el PATH" >&2; exit 1; }
mkdir -p "$OUT_DIR"

# nota f f2 t d tipo g  ->  imprime un filtro "aevalsrc=...,adelay=..." (una nota).
#   f   frecuencia inicial (Hz)          f2  frecuencia final ("0" = sin barrido)
#   t   inicio en segundos               d   duración en segundos
#   tipo sine | triangle | square        g   ganancia pico (antes del master)
nota() {
  local f="$1" f2="$2" t="$3" d="$4" tipo="$5" g="$6" a=0.006
  # Fase: tono fijo 2*pi*f*t; barrido exponencial f->f2 en d segundos.
  local fase
  if [[ "$f2" == "0" ]]; then
    fase="2*PI*$f*t"
  else
    fase="2*PI*$f*$d/log($f2/$f)*(pow($f2/$f,t/$d)-1)"
  fi
  local onda
  case "$tipo" in
    sine)     onda="sin($fase)" ;;
    triangle) onda="2/PI*asin(sin($fase))" ;;
    square)   onda="if(gt(sin($fase),0),1,-1)" ;;
    *) echo "forma de onda desconocida: $tipo" >&2; exit 1 ;;
  esac
  local gm; gm="$(awk -v g="$g" -v m="$MASTER" 'BEGIN{printf "%.5f", g*m}')"
  local e0; e0="$(awk -v m="$MASTER" 'BEGIN{printf "%.7f", 0.0001*m}')"
  # Envolvente: rampa exponencial e0 -> g en a, y e0 al final de d.
  local env="if(lt(t,$a),$e0*pow($gm/$e0,t/$a),$gm*pow($e0/$gm,(t-$a)/($d-$a)))"
  local ms; ms="$(awk -v t="$t" 'BEGIN{printf "%d", t*1000}')"
  printf "aevalsrc='%s*%s':s=%d:d=%s,adelay=%d|%d" "$onda" "$env" "$SR" "$d" "$ms" "$ms"
}

# sfx nombre nota1 nota2 ...  ->  mezcla las notas y codifica el .ogg.
sfx() {
  local nombre="$1"; shift
  local grafo="" etiquetas="" i=0 n
  for n in "$@"; do
    grafo+="$n[n$i];"
    etiquetas+="[n$i]"
    i=$((i + 1))
  done
  grafo+="${etiquetas}amix=inputs=$i:normalize=0:duration=longest,afade=t=in:st=0:d=0.002[mono]"
  local out="$OUT_DIR/$nombre.ogg"
  # Primero se mide el pico de la mezcla y luego se codifica con la ganancia
  # que lo lleva a PEAK_DB, para que todos suenen parejos y no tan bajos.
  local pico; pico="$(ffmpeg -v info -filter_complex "$grafo;[mono]volumedetect[med]" -map "[med]" \
    -f null - 2>&1 | awk '/max_volume/ {print $5}')"
  [[ -n "$pico" ]] || { echo "no se pudo medir el pico de $nombre" >&2; exit 1; }
  local gan; gan="$(awk -v p="$pico" -v t="$PEAK_DB" 'BEGIN{printf "%.2f", t - p}')"
  ffmpeg -v error -y -filter_complex "$grafo;[mono]volume=${gan}dB,pan=stereo|c0=c0|c1=c0[out]" -map "[out]" \
    -ar "$SR" -ac 2 -c:a vorbis -strict -2 -q:a 3 "$out"
  local size; size="$(wc -c < "$out" | tr -d ' ')"
  local dur; dur="$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$out")"
  printf '%-18s %6d bytes  %.2f s\n' "$nombre.ogg" "$size" "$dur"
  (( size <= MAX_BYTES )) || { echo "$nombre.ogg pasa de 30 KB" >&2; exit 1; }
}

# Toque: pop corto que cae de 640 a 300 Hz (~90 ms).
sfx sfx_tap "$(nota 640 300 0 0.09 sine 0.22)"

# Aprobado: dos notas ascendentes (A5 -> E6), triángulo.
sfx sfx_approved \
  "$(nota 880 0 0 0.14 triangle 0.2)" \
  "$(nota 1318.5 0 0.09 0.24 triangle 0.2)"

# QR leído: dos bips brillantes de onda cuadrada.
sfx sfx_qr \
  "$(nota 1200 0 0 0.06 square 0.05)" \
  "$(nota 1800 0 0.08 0.1 square 0.05)"

# Insignia: arpegio ascendente G5-B5-D6-G6, seno.
sfx sfx_badge \
  "$(nota 783.99 0 0 0.28 sine 0.13)" \
  "$(nota 987.77 0 0.06 0.28 sine 0.13)" \
  "$(nota 1174.66 0 0.12 0.28 sine 0.13)" \
  "$(nota 1567.98 0 0.18 0.28 sine 0.13)"

# Cancelado ("se cayó"): dos notas descendentes con barrido hacia abajo.
sfx sfx_cancelled \
  "$(nota 392 330 0 0.26 triangle 0.18)" \
  "$(nota 311 207 0.28 0.55 triangle 0.18)"

# Fanfarria: acorde ascendente C5-E5-G5-C6 más un brillo de G6.
sfx sfx_fanfare \
  "$(nota 523.25 0 0 0.16 triangle 0.18)" \
  "$(nota 659.25 0 0.09 0.16 triangle 0.18)" \
  "$(nota 783.99 0 0.18 0.16 triangle 0.18)" \
  "$(nota 1046.5 0 0.27 0.5 triangle 0.18)" \
  "$(nota 1568 0 0.36 0.45 sine 0.06)"
