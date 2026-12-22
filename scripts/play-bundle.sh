#!/usr/bin/env bash
# Run from the project root on a trusted signing machine.
set -euo pipefail
umask 077
: "${GC_API_URL:?Provide the HTTPS origin}"
: "${GC_VERSION_CODE:?Provide a new Play version code}"
: "${GC_VERSION_NAME:?Provide the release version}"
: "${GC_UPLOAD_STORE:?Provide an absolute path to a PKCS12 upload keystore}"
: "${GC_UPLOAD_ALIAS:?Provide the upload key alias}"
[[ "$GC_UPLOAD_STORE" = /* && -f "$GC_UPLOAD_STORE" ]]
[[ "$GC_VERSION_CODE" =~ ^[1-9][0-9]*$ ]]
[[ "$GC_VERSION_NAME" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
if [[ "${GC_SMOKE_TEST:-0}" == 1 ]]; then
    [[ "$GC_API_URL" == https://ci.invalid ]]
    name=smoke-only
else
    [[ "$GC_API_URL" =~ ^https://([A-Za-z0-9-]+\.)+[A-Za-z]{2,}(:[0-9]+)?/?$ ]]
    host=${GC_API_URL#https://}
    host=${host%%[:/]*}
    case "${host,,}" in
        *.invalid|*.localhost|*.local|*.example|*.test|example.com|*.example.com|example.net|*.example.net|example.org|*.example.org)
            echo 'Choose a production origin' >&2
            exit 1;;
    esac
    name=GullyCricket
fi
# Keep passwords out of arguments, Gradle, and files. A missing password prompts locally.
password=()
if [[ -n "${GC_UPLOAD_PASSWORD:-}" ]]; then
    password=(-storepass:env GC_UPLOAD_PASSWORD)
fi
env -u GC_UPLOAD_PASSWORD gradle --no-daemon :app:testReleaseUnitTest :app:lintRelease :app:bundleRelease \
    "-PGC_API_URL=$GC_API_URL" "-PGC_VERSION_CODE=$GC_VERSION_CODE" "-PGC_VERSION_NAME=$GC_VERSION_NAME"
out="app/build/play/$name-$GC_VERSION_CODE.aab"
mkdir -p app/build/play
temp=$(mktemp -d app/build/play/temp.XXXXXX)
trap 'rm -rf "$temp"' EXIT
jarsigner -keystore "$GC_UPLOAD_STORE" -storetype PKCS12 "${password[@]}" \
    -signedjar "$temp/signed.aab" app/build/outputs/bundle/release/app-release.aab "$GC_UPLOAD_ALIAS"
jarsigner -verify -strict -keystore "$GC_UPLOAD_STORE" -storetype PKCS12 "${password[@]}" "$temp/signed.aab" "$GC_UPLOAD_ALIAS"
unzip -tq "$temp/signed.aab"
mv "$temp/signed.aab" "$out"
sha256sum "$out" | tee "$out.sha256"
