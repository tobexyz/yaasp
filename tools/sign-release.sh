#!/usr/bin/env bash
# Aligns and signs the unsigned release APK with the key of the project (the same key as YAACC) and checks the result.
#
#   tools/sign-release.sh <unsigned.apk> <signed.apk>
#
# The key comes from the environment (in CI: the repository secrets, see .github/workflows/release.yml):
#   KEYSTORE_BASE64    the keystore file as one line of base64 (base64 -w0 yaacc.jks)
#   KEYSTORE_PASSWORD  the password of the keystore
#   KEY_ALIAS          the alias of the key
#   KEY_PASSWORD       the password of the key (the same as the keystore's for a PKCS12 keystore)
# ANDROID_HOME must point to an Android SDK with build tools. The key is written to a temporary file that is removed on exit.
#
# minSdk is 19: Android 4.4 knows only the JAR signature (v1), so the result must carry v1 and v2; the script fails if it does not.
set -euo pipefail

unsigned="${1:?usage: sign-release.sh <unsigned.apk> <signed.apk>}"
out="${2:?usage: sign-release.sh <unsigned.apk> <signed.apk>}"

for name in KEYSTORE_BASE64 KEYSTORE_PASSWORD KEY_ALIAS KEY_PASSWORD; do
  if [ -z "${!name:-}" ]; then
    echo "::error::The signing secret for ${name} is not set (SIGNING_KEYSTORE_BASE64, SIGNING_KEYSTORE_PASSWORD, SIGNING_KEY_ALIAS, SIGNING_KEY_PASSWORD)." >&2
    exit 1
  fi
done

build_tools="$(ls -d "${ANDROID_HOME:?ANDROID_HOME is not set}"/build-tools/* | sort -V | tail -n1)"
echo "Using build tools ${build_tools}"

work="$(mktemp -d)"
trap 'rm -rf "${work}"' EXIT
keystore="${work}/release.jks"
printf '%s' "${KEYSTORE_BASE64}" | base64 -d > "${keystore}"

"${build_tools}/zipalign" -p -f 4 "${unsigned}" "${work}/aligned.apk"
KEYSTORE_PASSWORD="${KEYSTORE_PASSWORD}" KEY_PASSWORD="${KEY_PASSWORD}" "${build_tools}/apksigner" sign \
  --ks "${keystore}" \
  --ks-key-alias "${KEY_ALIAS}" \
  --ks-pass env:KEYSTORE_PASSWORD \
  --key-pass env:KEY_PASSWORD \
  --out "${out}" \
  "${work}/aligned.apk"

report="$("${build_tools}/apksigner" verify --verbose --print-certs "${out}")"
echo "${report}"
for scheme in "v1 scheme (JAR signing)" "v2 scheme (APK Signature Scheme v2)"; do
  if ! grep -q "Verified using ${scheme}: true" <<<"${report}"; then
    echo "::error::The APK is not signed with the ${scheme}, which Android 4.4 to 6 need." >&2
    exit 1
  fi
done
