#!/usr/bin/env bash
# Проверка, что в git не попадают секреты.
#   bash scripts/check-secrets.sh          — проверить подготовленные к коммиту файлы (pre-commit)
#   bash scripts/check-secrets.sh --all    — проверить все файлы в репозитории
set -euo pipefail

if [[ "${1:-}" == "--all" ]]; then
  mapfile -t files < <(git ls-files)
else
  mapfile -t files < <(git diff --cached --name-only --diff-filter=ACM)
fi

fail=0
for f in "${files[@]}"; do
  [[ -f "$f" ]] || continue
  case "$f" in
    .env.example) ;;
    .env|.env.*|*/.env|*secrets.properties|*local.properties|*.jks|*.keystore|*.p12|*.pem|secrets*.env)
      echo "✗ Файл с секретами не должен быть в git: $f"; fail=1; continue ;;
  esac
  [[ "$f" == "scripts/check-secrets.sh" ]] && continue
  # JWT (ключи Supabase), секретные ключи Supabase, приватные ключи, пароли подписи
  if grep -nEI \
      -e 'eyJ[A-Za-z0-9_-]{10,}\.eyJ[A-Za-z0-9_-]{10,}\.' \
      -e 'sb_secret_[A-Za-z0-9_-]{10,}' \
      -e 'sb_publishable_[A-Za-z0-9_-]{10,}' \
      -e '-----BEGIN [A-Z ]*PRIVATE KEY-----' \
      -e 'VAPID_PRIVATE_KEY=[A-Za-z0-9_-]{20,}' \
      -e 'WEBHOOK_SECRET=[A-Za-z0-9_-]{12,}' \
      -e '(storePassword|keyPassword)=[^[:space:]]{6,}' \
      -e 'ghp_[A-Za-z0-9]{20,}|gho_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}' \
      "$f" >/dev/null 2>&1; then
    echo "✗ Похоже на секрет в $f:"
    grep -nEI -e 'eyJ[A-Za-z0-9_-]{10,}\.eyJ' -e 'sb_(secret|publishable)_' -e 'PRIVATE KEY' \
      -e 'VAPID_PRIVATE_KEY=' -e 'WEBHOOK_SECRET=' -e '(storePassword|keyPassword)=' -e 'gh[po]_|github_pat_' "$f" \
      | sed -E 's/(.{0,60}).*/    \1…/' | head -3
    fail=1
  fi
done

if [[ $fail -ne 0 ]]; then
  echo; echo "Коммит остановлен: убери секреты (они должны жить в .env / secrets.properties / секретах GitHub)."
  exit 1
fi
echo "✓ Секретов не найдено (${#files[@]} файлов)"
