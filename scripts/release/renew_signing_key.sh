#!/usr/bin/env bash
set -euo pipefail

# 仅在获得明确维护者批准的情况下运行；绝不能作为发布的一部分。
: "${SIGNING_FINGERPRINT:?Expected primary signing fingerprint is required}"
: "${GPG_PRIVATE_KEY:?GPG_PRIVATE_KEY is required}"
: "${GPG_PASSPHRASE:?GPG_PASSPHRASE is required}"
: "${GITHUB_REPOSITORY:?GITHUB_REPOSITORY is required}"
: "${GH_TOKEN:?A repository secrets administration token is required}"
[[ "$SIGNING_FINGERPRINT" =~ ^[0-9A-F]{40}$ ]] || {
  echo '::error::Expected a full uppercase OpenPGP primary fingerprint' >&2
  exit 1
}


# 如果维护令牌无法访问仓库的密钥管理API，则应在更改/公开密钥之前失败。
gh api "repos/$GITHUB_REPOSITORY/actions/secrets/public-key" --silent
umask 077
work="$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/renew-signing-key.XXXXXX")"
export GNUPGHOME="$work/keyring"
mkdir "$GNUPGHOME"
cleanup() {
  gpgconf --homedir "$GNUPGHOME" --kill gpg-agent 2>/dev/null || true
  rm -rf "$work"
}
trap cleanup EXIT

printf '%s\n' "$GPG_PRIVATE_KEY" | gpg --batch --import
unset GPG_PRIVATE_KEY
fingerprints="$(gpg --batch --with-colons --list-secret-keys | awk -F: '
  $1 == "sec" { primary = 1; next }
  primary && $1 == "fpr" { print $10; primary = 0 }
')"
[[ "$fingerprints" == "$SIGNING_FINGERPRINT" ]] || {
  echo '::error::Stored secret does not contain exactly the approved primary key' >&2
  exit 1
}

# GnuPG的“*”符号会跳过已过期的子键，因此需要对每个未被撤销的子键进行命名。
subkeys="$(gpg --batch --with-colons --list-secret-keys | awk -F: '
  $1 == "ssb" { include = ($2 != "r"); next }
  $1 == "fpr" && include { print $10; include = 0 }
')"
printf '%s\n' "$GPG_PASSPHRASE" | gpg --batch --yes --pinentry-mode loopback \
  --passphrase-fd 0 --quick-set-expire "$SIGNING_FINGERPRINT" 2y
while IFS= read -r subkey; do
  [[ -n "$subkey" ]] || continue
  printf '%s\n' "$GPG_PASSPHRASE" | gpg --batch --yes --pinentry-mode loopback \
    --passphrase-fd 0 --quick-set-expire "$SIGNING_FINGERPRINT" 2y "$subkey"
done <<< "$subkeys"

# 验证导出的密钥，而不仅仅是上面修改的内存中的密钥。
mkdir "$work/verified-keyring"
printf '%s\n' "$GPG_PASSPHRASE" | gpg --batch --yes --pinentry-mode loopback \
  --passphrase-fd 0 --armor --export-secret-keys "$SIGNING_FINGERPRINT" \
  | GNUPGHOME="$work/verified-keyring" gpg --batch --import
gpgconf --homedir "$GNUPGHOME" --kill gpg-agent
export GNUPGHOME="$work/verified-keyring"
printf 'ta4j signing-key renewal proof\n' > "$work/proof.txt"
printf '%s\n' "$GPG_PASSPHRASE" | gpg --batch --yes --pinentry-mode loopback \
  --passphrase-fd 0 --armor --detach-sign --output "$work/proof.txt.asc" "$work/proof.txt"
gpg --batch --verify "$work/proof.txt.asc" "$work/proof.txt"
gpg --batch --with-colons --list-secret-keys | awk -F: '
  $1 == "sec" || $1 == "ssb" { print "audit:renewed_key=" $5 ",expires_epoch=" $7 }
'

gpg --batch --armor --export "$SIGNING_FINGERPRINT" > "$work/public-key.asc"
jq -n --rawfile keytext "$work/public-key.asc" '{keytext: $keytext}' \
  | curl --fail --silent --show-error --max-time 60 \
    -H 'Content-Type: application/json' --data-binary @- \
    https://keys.openpgp.org/vks/v1/upload > "$work/upload.json"
jq -e --arg expected "$SIGNING_FINGERPRINT" '.key_fpr == $expected' "$work/upload.json" >/dev/null

# 只有公共材料会跨越密钥服务器的边界；私有导出则直接进入GitHub的加密秘密API，绝不会成为任何文件或日志记录。
printf '%s\n' "$GPG_PASSPHRASE" | gpg --batch --yes --pinentry-mode loopback \
  --passphrase-fd 0 --armor --export-secret-keys "$SIGNING_FINGERPRINT" \
  | gh secret set GPG_PRIVATE_KEY --repo "$GITHUB_REPOSITORY"
echo "audit:renewed_signing_fingerprint=$SIGNING_FINGERPRINT"
echo 'audit:signing_key_validity=2y'
echo 'audit:signing_secret_updated=true'
