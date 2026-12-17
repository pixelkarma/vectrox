#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

die() { printf 'VECTROX: %s\n' "$*" >&2; exit 1; }
usage='Usage: ./release.sh [--dry-run|--build-only|--publish]'
[[ $# -le 1 ]] || die "$usage"
mode=${1:---dry-run}
version=$(cat VERSION)
[[ $version =~ ^(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})$ ]] ||
    die "VERSION must use MAJOR.MINOR.PATCH with parts from 0 to 999."
code=$((BASH_REMATCH[1] * 1000000 + BASH_REMATCH[2] * 1000 + BASH_REMATCH[3]))
((code > 0)) || die "VERSION must be greater than 0.0.0."
tag="v$version"
apk_name="VECTROX-$version.apk"
package=com.pixelkarma.vectrox
repo=pixelkarma/vectrox

case "$mode" in
    --dry-run)
        printf '%s (%s, Android version code %s)\n' "$apk_name" "$package" "$code"
        printf 'GitHub release target: %s at %s\n' "$repo" "$tag"
        exit 0 ;;
    --build-only|--publish) ;;
    *) die "$usage" ;;
esac

verify_source() {
    [[ $(git branch --show-current) == main && -z $(git status --porcelain) ]] ||
        die "Publish from a clean main branch."
    [[ $(git rev-parse HEAD) == "$commit" && $(git show "$commit:VERSION") == "$version" ]] ||
        die "Commit VERSION and finish the build from that same commit."
    local refs
    refs=$(git ls-remote origin refs/heads/main "refs/tags/$tag" "refs/tags/$tag^{}")
    grep -Fqx "$commit"$'\t'refs/heads/main <<< "$refs" ||
        die "Push this commit to origin/main before publishing."
    if grep -Fq $'\t'"refs/tags/$tag" <<< "$refs"; then
        grep -Fqx "$commit"$'\t'"refs/tags/$tag" <<< "$refs" ||
            grep -Fqx "$commit"$'\t'"refs/tags/$tag^{}" <<< "$refs" ||
            die "$tag points to a different commit. Update VERSION."
    fi
}

if [[ $mode == --publish ]]; then
    origin=$(git remote get-url origin | tr '[:upper:]' '[:lower:]')
    case "${origin%.git}" in
        git@github.com:pixelkarma/vectrox|https://github.com/pixelkarma/vectrox|ssh://git@github.com/pixelkarma/vectrox) ;;
        *) die "Set origin to github.com/$repo before publishing." ;;
    esac
    commit=$(git rev-parse HEAD)
    verify_source
    command -v gh >/dev/null || die "Install the GitHub CLI to publish."
    gh auth status --hostname github.com >/dev/null || die "Sign in to GitHub CLI."
    existing=$(gh api "repos/$repo/releases?per_page=100" --paginate --jq \
        '.[] | [.tag_name, .draft, .prerelease] | @tsv')
    while IFS=$'\t' read -r existing_tag draft prerelease; do
        [[ -n $existing_tag ]] || continue
        if [[ $existing_tag == "$tag" && $draft != true ]]; then
            die "$tag is already published. Update VERSION."
        fi
        [[ $draft == false && $prerelease == false &&
            $existing_tag =~ ^v(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})$ ]] || continue
        existing_code=$((BASH_REMATCH[1] * 1000000 + BASH_REMATCH[2] * 1000 + BASH_REMATCH[3]))
        ((existing_code < code)) || die "VERSION must be newer than $existing_tag."
    done <<< "$existing"
fi

if [[ -z ${JAVA_HOME:-} && -x /opt/homebrew/opt/openjdk@17/bin/java ]]; then
    export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
fi
if [[ -n ${JAVA_HOME:-} ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}"
tools="$ANDROID_HOME/build-tools/35.0.0"
for tool in aapt apksigner zipalign; do
    [[ -x $tools/$tool ]] || die "Set ANDROID_HOME and install Android Build Tools 35.0.0."
done

key=${VECTROX_KEYSTORE:-}
password=${VECTROX_KEYSTORE_PASSWORD_FILE:-}
alias=${VECTROX_KEY_ALIAS:-vectrox}
[[ -f $key && -s $password ]] || die "Set VECTROX_KEYSTORE and VECTROX_KEYSTORE_PASSWORD_FILE."
arguments=(--ks "$key" --ks-key-alias "$alias" --ks-pass "file:$password")
if [[ -n ${VECTROX_KEY_PASSWORD_FILE:-} ]]; then
    arguments+=(--key-pass "file:$VECTROX_KEY_PASSWORD_FILE")
fi
gradle_arguments=(:app:testDebugUnitTest :app:assembleRelease)
if [[ ${VECTROX_OFFLINE:-0} == 1 ]]; then gradle_arguments+=(--offline); fi
./gradlew "${gradle_arguments[@]}"

output_dir="$PWD/build/release"
mkdir -p "$output_dir"
staging=$(mktemp -d "$output_dir/.vectrox.XXXXXX")
trap 'rm -f "$staging/$apk_name" "$staging/uploaded.apk"; rmdir "$staging"' EXIT
"$tools/apksigner" sign "${arguments[@]}" --v4-signing-enabled false \
    --out "$staging/$apk_name" app/build/outputs/apk/release/app-release-unsigned.apk
verify_apk() {
    local badging
    "$tools/zipalign" -c -P 16 4 "$1" || die "APK alignment check failed."
    "$tools/apksigner" verify "$1" || die "APK signature check failed."
    badging=$("$tools/aapt" dump badging "$1")
    [[ $badging == *"name='$package' versionCode='$code' versionName='$version'"* &&
        $badging != *application-debuggable* ]] || die "APK package, version, or build type does not match."
}
verify_apk "$staging/$apk_name"
asset="$output_dir/$apk_name"
cp "$staging/$apk_name" "$staging/uploaded.apk"
mv "$staging/uploaded.apk" "$asset"
printf 'Signed APK: %s\n' "$asset"
[[ $mode == --publish ]] || exit 0

verify_source
if ! git ls-remote --exit-code origin "refs/tags/$tag" >/dev/null; then
    git push origin "$commit:refs/tags/$tag"
fi

if ! grep -Fqx "$tag"$'\ttrue\tfalse' <<< "$existing"; then
    gh release create "$tag" --repo "$repo" --verify-tag --draft --title "VECTROX $version" --generate-notes
fi
apks=$(gh release view "$tag" --repo "$repo" --json assets --jq \
    '.assets[].name | select(ascii_downcase | endswith(".apk"))')
case "$apks" in
    "") gh release upload "$tag" "$staging/$apk_name" --repo "$repo" ;;
    "$apk_name")
        gh release download "$tag" --repo "$repo" --pattern "$apk_name" --output "$staging/uploaded.apk"
        cmp -s "$staging/$apk_name" "$staging/uploaded.apk" ||
            die "The draft already has a different APK. Review its asset before continuing." ;;
    *) die "The draft contains unexpected APK assets." ;;
esac
gh release edit "$tag" --repo "$repo" --draft=false --latest
published=$(gh api "repos/$repo/releases/latest" --jq \
    '.tag_name + " " + ([.assets[] | select(.state == "uploaded" and (.name | ascii_downcase | endswith(".apk"))) | .name] | join(","))')
[[ $published == "$tag $apk_name" ]] || die "Could not verify the latest stable release and APK."
printf 'Published https://github.com/%s/releases/tag/%s\n' "$repo" "$tag"
