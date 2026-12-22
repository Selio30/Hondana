#!/usr/bin/env bash
# Genera las notas de una Release a partir de los commits desde la versión anterior.
# Agrupa por tipo de Conventional Commit (feat, fix, ...) y quita el prefijo del mensaje.
# Si existe .github/release-notes/<tag>.md, su texto va delante de la lista de cambios.
#
# Uso: release-notes.sh <tag> [repo owner/name]
set -euo pipefail

TAG="${1:?Falta el tag, p. ej. v0.2.0}"
REPO="${2:-${GITHUB_REPOSITORY:-}}"

# Tag anterior (el más reciente alcanzable desde el commit previo); vacío en la primera versión.
PREV="$(git describe --tags --abbrev=0 --match 'v*' "${TAG}^" 2>/dev/null || true)"
RANGE="${PREV:+$PREV..}$TAG"

declare -A TITLES=(
  [feat]="✨ Novedades"
  [fix]="🐛 Correcciones"
  [perf]="⚡ Rendimiento"
  [refactor]="♻️ Mejoras internas"
  [docs]="📚 Documentación"
  [build]="🔧 Compilación"
  [ci]="🔧 Compilación"
  [chore]="🔧 Compilación"
  [test]="🧪 Tests"
)
ORDER=("✨ Novedades" "🐛 Correcciones" "⚡ Rendimiento" "♻️ Mejoras internas" "🧪 Tests" "📚 Documentación" "🔧 Compilación" "Otros cambios")
declare -A SECTIONS=()

while IFS=$'\t' read -r sha subject; do
  [ -z "$sha" ] && continue
  if [[ "$subject" =~ ^([a-z]+)(\(([^\)]+)\))?(!)?:[[:space:]]*(.+)$ ]]; then
    type="${BASH_REMATCH[1]}"; scope="${BASH_REMATCH[3]}"; text="${BASH_REMATCH[5]}"
    title="${TITLES[$type]:-Otros cambios}"
  else
    scope=""; text="$subject"; title="Otros cambios"
  fi
  text="$(tr '[:lower:]' '[:upper:]' <<< "${text:0:1}")${text:1}"
  line="- ${scope:+**$scope:** }$text ($sha)"
  SECTIONS[$title]+="$line"$'\n'
done < <(git log --no-merges --reverse --format='%h%x09%s' "$RANGE")

if [ -n "$PREV" ]; then
  echo "Cambios desde **$PREV**."
else
  echo "Primera versión publicada."
fi
echo

EXTRA="$(dirname "$0")/../release-notes/$TAG.md"
if [ -f "$EXTRA" ]; then
  cat "$EXTRA"
  echo
fi

for title in "${ORDER[@]}"; do
  if [ -n "${SECTIONS[$title]:-}" ]; then
    echo "### $title"
    printf '%s' "${SECTIONS[$title]}"
    echo
  fi
done

echo "### 📦 Instalación"
echo "Descarga \`hondana-$TAG.apk\` en el móvil e instálalo. Las actualizaciones se instalan encima de la versión anterior sin perder los datos."

if [ -n "$REPO" ] && [ -n "$PREV" ]; then
  echo
  echo "**Historial completo**: https://github.com/$REPO/compare/$PREV...$TAG"
fi
