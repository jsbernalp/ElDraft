#!/usr/bin/env bash
#
# Genera las hojas de sprites de la mascota (una por gesto) desde los GIF
# originales. Cada hoja es una cuadrícula 6x5 de 30 cuadros de 300 px
# (1800x1500) en WebP estático; MascotView la recorta cuadro a cuadro.
# No se usa WebP animado porque minSdk 26 no lo soporta. Los GIF NO se versionan.
#
# Uso:
#   ./scripts/mascot-sprites.sh              # lee ~/Downloads/<gesto>.gif
#   ./scripts/mascot-sprites.sh /ruta/gifs   # lee <carpeta>/<gesto>.gif
#
# Requiere ffmpeg, ffprobe y cwebp (brew install ffmpeg webp).
# Falla si un GIF no tiene 30 cuadros, si la hoja no mide 1800x1500 o si el
# total de las hojas pasa de 5 MB.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SRC_DIR="${1:-$HOME/Downloads}"
OUT_DIR="$SCRIPT_DIR/../androidApp/src/main/res/drawable-nodpi"
GESTOS=(parpadeo tranquilo preocupado celebrando triste picaro guino sorprendido esperando bravo dormido)

FRAMES=30           # cuadros por GIF
SHEET_W=1800        # 6 columnas x 300 px
SHEET_H=1500        # 5 filas x 300 px
MAX_TOTAL=$((5 * 1024 * 1024))

for tool in ffmpeg ffprobe cwebp; do
  command -v "$tool" >/dev/null || { echo "Falta $tool en el PATH" >&2; exit 1; }
done

mkdir -p "$OUT_DIR"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

total=0
for g in "${GESTOS[@]}"; do
  gif="$SRC_DIR/$g.gif"
  [[ -f "$gif" ]] || { echo "No existe $gif" >&2; exit 1; }

  # 1) El GIF debe traer exactamente 30 cuadros.
  n="$(ffprobe -v error -count_frames -select_streams v:0 \
        -show_entries stream=nb_read_frames -of csv=p=0 "$gif")"
  [[ "$n" == "$FRAMES" ]] || { echo "$g.gif tiene $n cuadros, se esperaban $FRAMES" >&2; exit 1; }

  # 2) Recorte centrado en la cara (360x360 desde x=140), 300 px, hoja 6x5.
  ffmpeg -v error -y -i "$gif" -fps_mode passthrough \
    -vf "crop=360:360:140:0,scale=300:300:flags=lanczos,tile=6x5" \
    -frames:v 1 "$TMP/$g.png"

  # 3) La hoja debe medir 1800x1500.
  dim="$(ffprobe -v error -select_streams v:0 -show_entries stream=width,height \
          -of csv=s=x:p=0 "$TMP/$g.png")"
  [[ "$dim" == "${SHEET_W}x${SHEET_H}" ]] || { echo "$g: hoja de $dim, se esperaba ${SHEET_W}x${SHEET_H}" >&2; exit 1; }

  # 4) WebP con pérdida (calidad 80) y conversión de color nítida.
  cwebp -quiet -q 80 -m 6 -sharp_yuv "$TMP/$g.png" -o "$OUT_DIR/mascot_$g.webp"

  size="$(wc -c < "$OUT_DIR/mascot_$g.webp" | tr -d ' ')"
  total=$((total + size))
  printf '%-12s %8d bytes\n' "mascot_$g.webp" "$size"
done

printf 'Total: %d bytes (%s MB)\n' "$total" "$(awk -v t="$total" 'BEGIN{printf "%.2f", t/1048576}')"
(( total < MAX_TOTAL )) || { echo "Las hojas pasan de 5 MB" >&2; exit 1; }
