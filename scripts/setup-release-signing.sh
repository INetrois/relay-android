#!/usr/bin/env bash
# Run on the repository owner's trusted machine, not on a public runner.
set +x
set -euo pipefail
umask 077

repo='INetrois/relay-android'
alias_name='relay'
key_dir="${XDG_DATA_HOME:-$HOME/.local/share}/relay-signing"
key_file="$key_dir/relay-release.p12"

die() { printf 'Помилка: %s\n' "$*" >&2; exit 1; }
for bin in gh keytool sha256sum base64 tr; do
    command -v "$bin" >/dev/null || die "Не знайдено $bin. Потрібні GitHub CLI і JDK."
done
[[ -t 0 ]] || die "Запусти цей скрипт в інтерактивному терміналі."
gh auth status --hostname github.com >/dev/null 2>&1 ||
    die "Спочатку увійди: gh auth login --hostname github.com"
owner=$(gh repo view "$repo" --json nameWithOwner --jq '.nameWithOwner') ||
    die "Не вдалося перевірити $repo."
[[ "$owner" == "$repo" ]] || die "Несподіваний цільовий репозиторій."
pin=$(gh variable list --repo "$repo" --json name,value \
    --jq '.[] | select(.name == "RELAY_SIGNER_SHA256") | .value') ||
    die "Неможливо прочитати змінні репозиторію."
secret_names=$(gh secret list --repo "$repo" --json name --jq '.[].name') ||
    die "Неможливо перевірити наявні секрети."
if [[ -n "$pin" ]]; then
    [[ "$pin" =~ ^[[:xdigit:]]{64}$ ]] || die "У репозиторії вже є некоректний відбиток; нічого не перезаписано."
    [[ -f "$key_file" ]] || die "Ключ уже прив’язаний. Віднови його резервну копію в $key_file; новий ключ не створюю."
elif grep -Eq '^RELAY_SIGNING_(STORE_BASE64|PASSWORD)$' <<<"$secret_names"; then
    die "Є секрети підпису без відбитка. Перевір їх вручну, нічого не перезаписано."
fi
[[ ! -L "$key_file" ]] || die "Шлях до ключа є символьним посиланням."
mkdir -p -- "$key_dir"
chmod 700 -- "$key_dir"
export RELAY_LOCAL_KEY_PASSWORD=''
trap 'unset RELAY_LOCAL_KEY_PASSWORD password_confirm' EXIT
if [[ ! -f "$key_file" ]]; then
    printf '%s\n' "Буде створено один постійний ключ Relay: $key_file" \
        'Збережи файл окремою резервною копією, а пароль — у менеджері паролів.'
    read -r -s -p 'Новий пароль ключа, щонайменше 12 символів: ' RELAY_LOCAL_KEY_PASSWORD
    printf '\n'
    [[ ${#RELAY_LOCAL_KEY_PASSWORD} -ge 12 ]] || die 'Пароль закороткий.'
    read -r -s -p 'Повтори пароль: ' password_confirm
    printf '\n'
    [[ "$password_confirm" == "$RELAY_LOCAL_KEY_PASSWORD" ]] || die 'Паролі не збігаються.'
    unset password_confirm
    keytool -genkeypair -storetype PKCS12 -keystore "$key_file" \
        -storepass:env RELAY_LOCAL_KEY_PASSWORD -alias "$alias_name" \
        -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=Relay Android' -noprompt
else
    read -r -s -p 'Пароль наявного ключа Relay: ' RELAY_LOCAL_KEY_PASSWORD
    printf '\n'
fi
chmod 600 -- "$key_file"

fingerprint=$(keytool -exportcert -storetype PKCS12 -keystore "$key_file" \
    -storepass:env RELAY_LOCAL_KEY_PASSWORD -alias "$alias_name" |
    sha256sum | cut -d' ' -f1) || die 'Не вдалося прочитати сертифікат. Секрети не змінено.'
[[ "$fingerprint" =~ ^[a-f0-9]{64}$ ]] || die 'Відбиток сертифіката некоректний.'
if [[ -n "$pin" && "${pin,,}" != "$fingerprint" ]]; then
    die 'Локальний ключ не збігається з ключем проєкту. Секрети не змінено.'
fi
printf 'Репозиторій: %s\nSHA-256 сертифіката: %s\n' "$repo" "$fingerprint"
read -r -p 'Зберегти ключ у зашифрованих GitHub Actions Secrets? [y/N] ' answer
[[ "$answer" == y || "$answer" == Y ]] || exit 2
# Set the public pin first. A failed secret upload can then be resumed using this same key.
if [[ -z "$pin" ]]; then
    gh variable set RELAY_SIGNER_SHA256 --repo "$repo" --body "$fingerprint"
fi
base64 < "$key_file" | tr -d '\n' | gh secret set RELAY_SIGNING_STORE_BASE64 --repo "$repo"
printf '%s' "$RELAY_LOCAL_KEY_PASSWORD" | gh secret set RELAY_SIGNING_PASSWORD --repo "$repo"
printf '\nГотово. Не видаляй ключ. Для публікації: gh workflow run release.yml --repo %s --ref main\n' "$repo"
