#!/usr/bin/env bash
# One-time bootstrap. Requires gh authenticated as the owner and JDK 17.
set -euo pipefail
umask 077
owner=DevAbdoTolba
repo=$owner/ivy-wallet
url="https://github.com/$repo.git"
test "$(gh api user --jq .login)" = "$owner" || { echo "Sign in as $owner with gh first." >&2; exit 1; }
test "$(git symbolic-ref --short HEAD)" = main
test -z "$(git status --porcelain)" || { echo 'Commit local edits before publishing.' >&2; exit 1; }
# The first signed release already exists. An unrelated key would prevent Android updates.
keys="$HOME/.ivy-wallet-signing"
test -s "$keys/release.jks" && test -s "$keys/password" || {
    echo "Restore the original offline signing backup in $keys before publishing." >&2
    exit 1
}
cert=$(keytool -exportcert -keystore "$keys/release.jks" -storepass:file "$keys/password" -alias ivy |
    openssl dgst -sha256 -r | cut -d' ' -f1)
test "$cert" = "$(cat scripts/release-cert.sha256)" || {
    echo 'Signing key does not match the installed release.' >&2
    exit 1
}
# A GET for the requested name can follow a redirect to ivy-wallet-old.
# Create explicitly and require an exact canonical match before configuring secrets or Git.
actual=$(gh api "repos/$repo" --jq .full_name 2>/dev/null || true)
if [[ "$actual" != "$repo" && "${1:-}" != --signing-only ]]; then
    gh api -X POST user/repos -f name=ivy-wallet -F private=false -F auto_init=false --silent
fi
test "$(gh api "repos/$repo" --jq .full_name)" = "$repo"
test "$(gh api "repos/$repo" --jq .fork)" = false
# Use the same identity for the Git API and Git transport, even without a global helper.
github_git() {
    git -c credential.https://github.com.helper= \
        -c 'credential.https://github.com.helper=!gh auth git-credential' "$@"
}
heads=$(github_git ls-remote --heads "$url")
if [[ "${1:-}" == --signing-only ]]; then
    test "$(gh api "repos/$repo" --jq .id)" = 1505037768
    test "$(gh api "repos/$repo/commits/main" --jq .sha)" = "$(git rev-parse HEAD)" || {
        echo 'Review the latest main commit before configuring signing.' >&2
        exit 1
    }
else
    test -z "$heads" || { echo 'Destination already contains branches.' >&2; exit 1; }
fi
base64 < "$keys/release.jks" | tr -d '\n' | gh secret set SIGNING_STORE_BASE64 --repo "$repo"
printf ivy | gh secret set SIGNING_KEY_ALIAS --repo "$repo"
for secret in SIGNING_STORE_PASSWORD SIGNING_KEY_PASSWORD; do
    tr -d '\n' < "$keys/password" | gh secret set "$secret" --repo "$repo"
done
echo "Back up $keys privately to retain signing access for updates."
if [[ "${1:-}" == --signing-only ]]; then
    gh workflow run apk.yml --repo "$repo" --ref main
    exit 0
fi
if git remote get-url origin >/dev/null 2>&1; then
    git remote set-url origin "$url"
    git remote set-url --push origin "$url"
else
    git remote add origin "$url"
fi
github_git push -u origin HEAD:refs/heads/main
