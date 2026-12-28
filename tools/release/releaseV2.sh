#!/usr/bin/env bash

# Copyright (c) 2026 Element Creations Ltd.
#
# SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
# Please see LICENSE files in the repository root for full details.

# do not exit when any command fails, failures are handled explicitly by the script
set +e

appName="Tchap Android"

printf "\n================================================================================\n"
printf "|             Welcome to the Tchap release script (V2)!                        |\n"
printf "================================================================================\n"

# Ensure that the script is started from an up to date develop branch. Running an outdated version of
# the release scripts is not safe, and the release would be made from an outdated develop branch.
# Note: pulling develop later would also update this script while it is running, and bash reads the
# script incrementally, so that must be avoided.
printf "Checking that the script is up to date...\n"
if ! git fetch --quiet origin develop main; then
    printf "Fatal: unable to fetch the branches develop and main from origin.\n"
    exit 1
fi
currentBranch=$(git rev-parse --abbrev-ref HEAD)
if [[ "${currentBranch}" != "develop" ]]; then
    printf "Fatal: the release script must be started from the branch develop (current branch: %s). Run 'git checkout develop && git pull', then start the script again.\n" "${currentBranch}"
    exit 1
fi
if [[ -n "$(git status --porcelain --untracked-files=no)" ]]; then
    printf "Fatal: there are uncommitted changes, they would be included in the release commits. Commit or stash them, then start the script again.\n"
    git status --short --untracked-files=no
    exit 1
fi
if [[ "$(git rev-parse HEAD)" != "$(git rev-parse origin/develop)" ]]; then
    read -r developAhead developBehind <<< "$(git rev-list --left-right --count HEAD...origin/develop)"
    printf "Fatal: your local branch develop is not up to date with origin/develop (%s commit(s) ahead, %s commit(s) behind). Run 'git pull' and push or drop your local commits, then start the script again.\n" "${developAhead}" "${developBehind}"
    exit 1
fi
printf "The script is up to date.\n\n"

printf "Checking environment...\n"
envError=0

# Check that bundletool is installed
if ! command -v bundletool &> /dev/null
then
    printf "Fatal: bundletool is not installed. You can install it running \`brew install bundletool\`\n"
    envError=1
fi

# Check that the GitHub CLI is installed.
if ! command -v gh &> /dev/null
then
    printf "Fatal: gh (the GitHub CLI) is not installed. You can install it running \`brew install gh\`\n"
    envError=1
else
    # Check if gh is authenticated
    if ! gh auth status &> /dev/null; then
        printf "GitHub CLI is not authenticated. Checking for token in environment...\n"
        if [[ -z "${TCHAP_GITHUB_TOKEN}" ]]; then
            printf "TCHAP_GITHUB_TOKEN is not defined in the environment.\n"
            read -r -s -p "Please paste your GitHub personal access token : " githubTokenInput
            printf "\n"
            if [[ -z "${githubTokenInput}" ]]; then
                printf "Fatal: No token provided. Cannot authenticate automatically.\n"
                envError=1
            else
                TCHAP_GITHUB_TOKEN="${githubTokenInput}"
            fi
        fi

        if [[ -n "${TCHAP_GITHUB_TOKEN}" ]]; then
            printf "Authenticating GitHub CLI with provided token...\n"
            echo "${TCHAP_GITHUB_TOKEN}" | gh auth login --with-token
            if [ $? -ne 0 ]; then
                printf "Fatal: GitHub CLI authentication failed.\n"
                envError=1
            fi
        fi
    fi
fi

# TCHAP - Use Yubikey instead of local keystore
# PKCS11 configuration for YubiKey
pkcs11Config="${TCHAP_X_PKCS11_CONFIG}"
if [[ -z "${pkcs11Config}" ]]; then
    printf "Fatal: TCHAP_X_PKCS11_CONFIG is not defined in the environment.\n\n"
    printf "To fix this:\n"
    printf " 1. Create a PKCS11 config file (e.g., ~/.yubikey/yubikey_tchap.cfg) with this content:\n"
    printf "    name = TchapYubiKey\n"
    printf "    library = /opt/homebrew/lib/libykcs11.dylib (on macOS with Homebrew)\n"
    printf " 2. Add it to your shell profile (~/.zshrc, ~/.bashrc or ~/.profile):\n"
    printf "    export TCHAP_X_PKCS11_CONFIG=\"\$HOME/.yubikey/yubikey_tchap.cfg\"\n"
    printf " 3. Restart your terminal or run 'source ~/.zshrc'.\n\n"
    envError=1
else
    printf "Using PKCS11 config at %s\n" "${pkcs11Config}"
    # Extract library path to check its existence
    libPath=$(grep "library =" "${pkcs11Config}" | cut -d '=' -f 2 | xargs)
    if [[ ! -f "${libPath}" ]]; then
        printf "Fatal: PKCS11 library not found at %s. Check your config file.\n" "${libPath}"
        envError=1
    fi
fi

# Android home
androidHome="${ANDROID_HOME}"
if [[ -z "${androidHome}" ]]; then
    printf "Fatal: ANDROID_HOME is not defined in the environment.\n"
    envError=1
fi

if [ ${envError} == 1 ]; then
  exit 1
fi

# The applicationId of Tchap on Google Play.
gplayPackageName="fr.gouv.tchap.android.x"

# :tchap: Google Play auto upload - Add internal release type as default
# # A beta release is published on the open testing track of Google Play, and as a pre-release on GitHub.
# # A prod release is published on the production track of Google Play, and as the latest release on GitHub.
# read -r -p "Is this a beta or a prod release (beta/prod) default to beta? " releaseType
# releaseType=${releaseType:-beta}
# case "${releaseType}" in
#   beta)
#     gplayTrack="beta"
#     gplayTrackLabel="open testing"
#     ghReleaseFlags=(--prerelease)
#     ghReleaseLabel="pre-release"
#     printf "This will be a beta release: Google Play open testing track, pre-release on GitHub.\n"
#     ;;
#   prod)
#     gplayTrack="production"
#     gplayTrackLabel="production"
#     ghReleaseFlags=(--latest)
#     ghReleaseLabel="release"
#     printf "This will be a PROD release: Google Play production track, latest release on GitHub.\n"
#     ;;
#   *)
#     printf "Fatal: unknown release type '%s', expected 'beta' or 'prod'.\n" "${releaseType}"
#     exit 1
#     ;;
# esac
# An internal release is published on the internal testing track of Google Play, and as a pre-release on GitHub.
# A beta release is published on the open testing track of Google Play, and as a pre-release on GitHub.
# A prod release is published on the production track of Google Play, and as the latest release on GitHub.
read -r -p "Is this an internal, beta or prod release (internal/beta/prod) default to internal? " releaseType
releaseType=${releaseType:-internal}
case "${releaseType}" in
  internal)
    gplayTrack="internal"
    gplayTrackLabel="internal testing"
    gplayTrackConsolePath="internal-testing"
    ghReleaseFlags=(--prerelease)
    ghReleaseLabel="pre-release"
    printf "This will be an internal release: Google Play internal testing track, pre-release on GitHub.\n"
    ;;
  beta)
    gplayTrack="beta"
    gplayTrackLabel="open testing"
    gplayTrackConsolePath="open-testing"
    ghReleaseFlags=(--prerelease)
    ghReleaseLabel="pre-release"
    printf "This will be a beta release: Google Play open testing track, pre-release on GitHub.\n"
    ;;
  prod)
    gplayTrack="production"
    gplayTrackLabel="production"
    gplayTrackConsolePath="production"
    ghReleaseFlags=(--latest)
    ghReleaseLabel="release"
    printf "This will be a PROD release: Google Play production track, latest release on GitHub.\n"
    ;;
  *)
    printf "Fatal: unknown release type '%s', expected 'internal', 'beta' or 'prod'.\n" "${releaseType}"
    exit 1
    ;;
esac
# :tchap: end

# Google Play service account key, to publish the release on Google Play / Not mandatory.
# See ./tools/release/gplay_release.sh for how to set it up.
gplayServiceAccountPath="${TCHAP_X_GPLAY_SERVICE_ACCOUNT_PATH}"
if [[ -z "${gplayServiceAccountPath}" ]]; then
    printf "Warning: TCHAP_X_GPLAY_SERVICE_ACCOUNT_PATH is not defined in the environment. You will have to use the GooglePlay console manually.\n"
else
    printf "Checking access to Google Play for %s...\n" "${gplayPackageName}"
    ./tools/release/gplay_release.sh check "${gplayPackageName}" "${gplayTrack}" || exit 1
fi

# Abort the script with an error message.
fail() {
  printf "\nFatal: %s\n" "$1"
  exit 1
}

# PIN of YubiKey
read -r -s -p "PIN of YubiKey : " yubikeyPin
printf "\n"
if [[ -z "${yubikeyPin}" ]]; then
    printf "Fatal: yubikeyPin is not defined.\n"
    exit 1
fi

# TCHAP - PIN of PIV in YubiKey
keyStorePassword="${yubikeyPin}"
# TCHAP - Alias of the key in YubiKey
keyAlias="X.509 Certificate for PIV Authentication"

# Test connection to YubiKey
function check_yubikey() {
    local pin=$1
    while true; do
        printf "Checking YubiKey connection...\n"
        yubico-piv-tool -a verify-pin -P "${pin}" > /dev/null 2>&1
        if [[ $? -eq 0 ]]; then
            printf "YubiKey connection OK.\n"
            return 0
        fi

        printf "\n/!\\ Fatal: Could not connect to YubiKey.\n"
        printf "Please try to:\n"
        printf " 1. Unplug and replug your YubiKey.\n"
        printf " 2. Wait a few seconds.\n"
        printf " 3. Check if the PIN is locked (run 'ykman piv info').\n"
        read -r -p "Press Enter to try again, or Ctrl+C to abort..."
    done
}

# Fetch notes directly via GH API to format them for Tchap
function get_release_notes() {
  local version=$1

  printf "Fetching release notes from GitHub API...\n"
  local rawNotes
  rawNotes=$(gh api -X POST repos/tchapgouv/tchap-x-android/releases/generate-notes -f tag_name="v${version}" -q .body 2>/dev/null)

  if [[ -z "${rawNotes}" ]]; then
      printf "Warning: Could not fetch release notes automatically.\n"
      releaseNotesContent="* [Changelog complet sur GitHub](https://github.com/tchapgouv/tchap-x-android/releases/tag/v${version})"
      return
  fi

  # TCHAP - Clean release notes: extract only what's after "## What's Changed" if it exists
  local notes="$rawNotes"
  if echo "$notes" | grep -qi "## [Ww]hat.s [Cc]hanged"; then
      notes=$(echo "$notes" | sed -n '/## [Ww]hat.s [Cc]hanged/,$p' | sed '1d')
  fi

  # Always remove leading empty lines from the beginning
  notes=$(echo "$notes" | sed '/./,$!d')

  releaseNotesContent="${notes}"
}

check_yubikey "${yubikeyPin}"

# Handle the result of a version check. ${checkError} must be set to 1 when a check has failed.
checkVersionResult() {
  if [[ ${checkError} -ne 0 ]]; then
    printf "\nThe check above has failed, this is not expected.\n"
    read -r -p "Do you want to continue anyway (yes/no) default to no? " doContinue
    doContinue=${doContinue:-no}
    if [ "${doContinue}" != "yes" ]; then
      exit 1
    fi
  else
    printf "The versions are correct.\n"
  fi
}

# Read minSdkVersion from file plugins/src/main/kotlin/Versions.kt
minSdkVersion=$(grep "MIN_SDK_FOSS =" ./plugins/src/main/kotlin/Versions.kt |cut -d '=' -f 2 |xargs)
# Read buildToolsVersion from file plugins/src/main/kotlin/Versions.kt
buildToolsVersion=$(grep "BUILD_TOOLS_VERSION =" ./plugins/src/main/kotlin/Versions.kt |cut -d '=' -f 2 |xargs)
buildToolsPath="${androidHome}/build-tools/${buildToolsVersion}"

if [[ ! -d ${buildToolsPath} ]]; then
    printf "Fatal: %s folder not found, ensure that you have installed the SDK version %s.\n" "${buildToolsPath}" "${buildToolsVersion}"
    exit 1
fi

# Check that the Matrix Rust SDK is not a nightly version
./tools/release/check_no_nightly_sdk.sh || exit 1

# Check that there is no unmerged PR with the label "Z-NextRelease", else exit
unmergedPrs=$(gh pr list --repo tchapgouv/tchap-x-android --label "Z-NextRelease" --state open --json title,url -q '.[] | "\(.url): \(.title)"')
if [[ ${unmergedPrs} != "" ]]; then
    printf "Fatal: There are unmerged PRs with the label Z-NextRelease:\n%s" "${unmergedPrs}"
    printf "\n"
    exit 1
fi


printf "OK\n"

printf "\n================================================================================\n"
printf "Ensuring main branch is up to date...\n"

git checkout main
git pull
# develop is not pulled here: it has been checked to be up to date at the beginning of the script.
git checkout develop

printf "\n================================================================================\n"
# Guessing version to propose a default version
versionsFile="./plugins/src/main/kotlin/Versions.kt"
# The version of the release must match the date of next monday, where the release is supposed to go live
# The command below gets the date of next monday
nextMondayDateCommand="date -v +1w -v -monday"
# Get release year on 2 digits
versionYearCandidate=$(${nextMondayDateCommand} +%y)
currentVersionMonth=$(grep "val versionMonth" ${versionsFile} | cut  -d " " -f6)
# Get release month on 2 digits
versionMonthCandidate=$(${nextMondayDateCommand} +%m)
versionMonthCandidateNoLeadingZero=${versionMonthCandidate/#0/}
currentVersionReleaseNumber=$(grep "val versionReleaseNumber" ${versionsFile} | cut  -d " " -f6)
# if the release month is the same as the current version, we increment the release number, else we reset it to 0
if [[ ${currentVersionMonth} -eq ${versionMonthCandidateNoLeadingZero} ]]; then
  versionReleaseNumberCandidate=$((currentVersionReleaseNumber + 1))
else
  versionReleaseNumberCandidate=0
fi
versionCandidate="${versionYearCandidate}.${versionMonthCandidate}.${versionReleaseNumberCandidate}"

read -r -p "Please enter the release version (example: ${versionCandidate}). Format must be 'YY.MM.x' or 'YY.MM.xy', with year and month matching next Monday. Just press enter if ${versionCandidate} is correct. " version
version=${version:-${versionCandidate}}

# extract year, month and release number for future use
versionYear=$(echo "${version}" | cut  -d "." -f1)
versionMonth=$(echo "${version}" | cut  -d "." -f2)
versionMonthNoLeadingZero=${versionMonth/#0/}
versionReleaseNumber=$(echo "${version}" | cut  -d "." -f3)

printf -v versionReleaseNumber2Digits "%02d" "${versionReleaseNumber}"
versionCode="20${versionYear}${versionMonth}${versionReleaseNumber2Digits}0"

# Check if the tag already exists (Tchap Resume Logic)
tag_exists=$(git tag -l "v${version}")
if [[ -n "${tag_exists}" ]]; then
    printf "Tag v%s already exists. Skipping release creation and resuming from artifact download...\n" "${version}"
    is_resuming=1
else
    is_resuming=0
fi

if [[ ${is_resuming} == 1 ]]; then
    printf "\n================================================================================\n"
    printf "Mmh, it seems that the release is already started and tag for version already pushed.\n"
    printf "Do you want to continue the release using the created tag?\n\n"
    read -r -p "Continue (yes/no) default to yes? " doContinue
    doContinue=${doContinue:-yes}
    if [ "${doContinue}" == "no" ]; then
      read -r -p "Do you want to delete the local tag? (yes/no) default to no: " doDeleteTag
      doDeleteTag=${doDeleteTag:-no}
      if [ "${doDeleteTag}" == "yes" ]; then
        printf "Deleting local tag v%s...\n" "${version}"
        git tag -d "v${version}"
        is_resuming=0
      else
        printf "OK, exiting\n"
        exit 1
      fi
    fi
fi

if [[ ${is_resuming} == 0 ]]; then
    printf "\n================================================================================\n"
    printf "Starting the release %s\n" "${version}"
    git flow release start "${version}"

    # Note: in case the release is already started and the script is started again, checkout the release branch again.
    ret=$?
    if [[ $ret -ne 0 ]]; then
      printf "Mmh, it seems that the release is already started. I'm displaying the changes now:\n"
      git diff --stat "release/${version}" origin/main
      printf "Do you want to continue the release using its contents?\n\n"
      read -r -p "Continue (yes/no) default to yes? " doContinue
      doContinue=${doContinue:-yes}
      if [ "${doContinue}" == "no" ]; then
        printf "OK, exiting, you can start the release again with the command 'git flow release start %s'\n" "${version}"
        exit 1
      fi
      git checkout "release/${version}"
    fi

    # Ensure version is OK
    versionsFileBak="${versionsFile}.bak"
    cp ${versionsFile} ${versionsFileBak}
    sed "s/private const val versionYear = .*/private const val versionYear = ${versionYear}/" ${versionsFileBak} > ${versionsFile}
    sed "s/private const val versionMonth = .*/private const val versionMonth = ${versionMonthNoLeadingZero}/" ${versionsFile}    > ${versionsFileBak}
    sed "s/private const val versionReleaseNumber = .*/private const val versionReleaseNumber = ${versionReleaseNumber}/" ${versionsFileBak} > ${versionsFile}
    rm ${versionsFileBak}

    # Update the file aaptDump.txt with the new version
    aaptDumpFile="./tools/manifest/gplay/release/aaptDump.txt"
    sed "s/versionCode='[0-9]*'/versionCode='${versionCode}'/" ${aaptDumpFile} > ${aaptDumpFile}.bak
    sed "s/versionName='[0-9]*\.[0-9]*\.[0-9]*'/versionName='${version}'/" ${aaptDumpFile}.bak > ${aaptDumpFile}
    rm ${aaptDumpFile}.bak

    git commit -a -m "Version ${version}"

printf "\n================================================================================\n"
printf "OK, finishing the release...\n"
# Merge the release branch into main, tag it, then merge the tag back into develop and delete the
# release branch. The merge messages are provided explicitly to keep the history consistent with
# the previous releases.
git checkout main || fail "unable to checkout main."
git merge --no-ff --no-edit -m "Merge branch 'release/${version}'" "release/${version}" \
  || fail "unable to merge the branch release/${version} into main. Please fix the conflicts and finish the release manually."
git tag -a "v${version}" -m "Release v${version}" || fail "unable to create the tag v${version}."
git checkout develop || fail "unable to checkout develop."
git merge --no-ff --no-edit -m "Merge tag 'v${version}' into develop" "v${version}" \
  || fail "unable to merge the tag v${version} into develop. Please fix the conflicts and finish the release manually."
git branch -d "release/${version}" || fail "unable to delete the branch release/${version}."

    printf "\n================================================================================\n"
    read -r -p "Done, push the branch 'main' and the new tag (yes/no) default to yes? " doPush
    doPush=${doPush:-yes}

    if [ "${doPush}" == "yes" ]; then
      printf "Pushing branch 'main' and tag 'v%s'...\n" "${version}"
      git push origin main
      git push origin "v${version}"
    else
        printf "Not pushing, do not forget to push manually!\n"
    fi
fi

printf "\n================================================================================\n"
printf "Checking out develop...\n"
git checkout develop

printf "\n================================================================================\n"
printf "Downloading the artifacts...\n"

targetPath="./tmp/Tchap/${version}"
fdroidTargetPath="${targetPath}/fdroid"
gplayTargetPath="${targetPath}/gplay"

releaseCommit=$(git rev-parse --verify --quiet "v${version}^{commit}")
if [[ -z "${releaseCommit}" ]]; then
  # Without a commit, `gh run list` would return the latest run of the workflow, which may be another one.
  printf "Fatal: the tag v%s cannot be resolved.\n" "${version}"
  exit 1
fi

printf "Looking for the run of the workflow release.yml for the commit %s...\n" "${releaseCommit}"

runId=""

# The run can take a few seconds to appear after the push, so retry for a couple of minutes.
for _ in $(seq 1 12); do
  runId=$(gh run list --repo tchapgouv/tchap-x-android --workflow release.yml --commit "${releaseCommit}" --limit 1 --json databaseId -q '.[0].databaseId' 2> /dev/null)
  if [[ -n "${runId}" ]]; then
    break
  fi
  printf "No run found yet, waiting...\n"
  sleep 10
done

if [[ -z "${runId}" ]]; then
  printf "Fatal: no run of the workflow release.yml found for the commit %s.\n" "${releaseCommit}"
  exit 1
fi

printf "Found the run https://github.com/tchapgouv/tchap-x-android/actions/runs/%s\n" "${runId}"
printf "Waiting for the run to complete...\n"
gh run watch "${runId}" --repo tchapgouv/tchap-x-android --compact --exit-status

ret=1

while [[ $ret -ne 0 ]]; do
  gh run download "${runId}" --repo tchapgouv/tchap-x-android \
     --dir "${gplayTargetPath}" \
     --name app-gplay-tchap-withpinning-bundle-unsigned

  ret=$?
  if [[ $ret -eq 0 ]]; then
    gh run download "${runId}" --repo tchapgouv/tchap-x-android \
       --dir "${fdroidTargetPath}" \
       --name app-fdroid-tchap-withoutpinning-apks-unsigned

    ret=$?
  fi
  if [[ $ret -eq 0 ]]; then
    # :tchap: Google Play auto upload - Download Tchap R8 mapping artifact
    # gh run download "${runId}" --repo element-hq/element-x-android \
    #    --dir "${gplayTargetPath}" \
    #    --name elementx-app-gplay-mapping
    gh run download "${runId}" --repo tchapgouv/tchap-x-android \
       --dir "${gplayTargetPath}" \
       --name app-gplay-tchap-withpinning-bundle-unsigned-mapping
    # :tchap: end

    ret=$?
  fi
  if [[ $ret -ne 0 ]]; then
    read -r -p "Error while downloading the artifacts. You may want to fix the issue and retry. Retry (yes/no) default to yes? " doRetry
    doRetry=${doRetry:-yes}
    if [ "${doRetry}" == "no" ]; then
      exit 1
    fi
  fi
done

printf "\n================================================================================\n"
printf "Signing the FDroid APKs...\n"

# TCHAP - Final check of YubiKey before starting the signature process
check_yubikey "${yubikeyPin}"

cp "${fdroidTargetPath}"/app-fdroid-tchap-withoutpinning-arm64-v8a-release.apk \
   "${fdroidTargetPath}"/app-fdroid-tchap-withoutpinning-arm64-v8a-release-signed.apk
"${buildToolsPath}"/apksigner -J-add-exports=jdk.crypto.cryptoki/sun.security.pkcs11=ALL-UNNAMED sign \
       -v \
       --alignment-preserved true \
       --ks NONE \
       --ks-type PKCS11 \
       --provider-class sun.security.pkcs11.SunPKCS11 \
       --provider-arg "${pkcs11Config}" \
       --ks-pass pass:"${keyStorePassword}" \
       --ks-key-alias "${keyAlias}" \
       --min-sdk-version "${minSdkVersion}" \
       "${fdroidTargetPath}"/app-fdroid-tchap-withoutpinning-arm64-v8a-release-signed.apk

cp "${fdroidTargetPath}"/app-fdroid-tchap-withoutpinning-armeabi-v7a-release.apk \
   "${fdroidTargetPath}"/app-fdroid-tchap-withoutpinning-armeabi-v7a-release-signed.apk
"${buildToolsPath}"/apksigner -J-add-exports=jdk.crypto.cryptoki/sun.security.pkcs11=ALL-UNNAMED sign \
       -v \
       --alignment-preserved true \
       --ks NONE \
       --ks-type PKCS11 \
       --provider-class sun.security.pkcs11.SunPKCS11 \
       --provider-arg "${pkcs11Config}" \
       --ks-pass pass:"${keyStorePassword}" \
       --ks-key-alias "${keyAlias}" \
       --min-sdk-version "${minSdkVersion}" \
       "${fdroidTargetPath}"/app-fdroid-tchap-withoutpinning-armeabi-v7a-release-signed.apk

cp "${fdroidTargetPath}"/app-fdroid-tchap-withoutpinning-x86-release.apk \
   "${fdroidTargetPath}"/app-fdroid-tchap-withoutpinning-x86-release-signed.apk
"${buildToolsPath}"/apksigner -J-add-exports=jdk.crypto.cryptoki/sun.security.pkcs11=ALL-UNNAMED sign \
       -v \
       --alignment-preserved true \
       --ks NONE \
       --ks-type PKCS11 \
       --provider-class sun.security.pkcs11.SunPKCS11 \
       --provider-arg "${pkcs11Config}" \
       --ks-pass pass:"${keyStorePassword}" \
       --ks-key-alias "${keyAlias}" \
       --min-sdk-version "${minSdkVersion}" \
       "${fdroidTargetPath}"/app-fdroid-tchap-withoutpinning-x86-release-signed.apk

cp "${fdroidTargetPath}"/app-fdroid-tchap-withoutpinning-x86_64-release.apk \
   "${fdroidTargetPath}"/app-fdroid-tchap-withoutpinning-x86_64-release-signed.apk
"${buildToolsPath}"/apksigner -J-add-exports=jdk.crypto.cryptoki/sun.security.pkcs11=ALL-UNNAMED sign \
       -v \
       --alignment-preserved true \
       --ks NONE \
       --ks-type PKCS11 \
       --provider-class sun.security.pkcs11.SunPKCS11 \
       --provider-arg "${pkcs11Config}" \
       --ks-pass pass:"${keyStorePassword}" \
       --ks-key-alias "${keyAlias}" \
       --min-sdk-version "${minSdkVersion}" \
       "${fdroidTargetPath}"/app-fdroid-tchap-withoutpinning-x86_64-release-signed.apk

printf "\n================================================================================\n"
printf "Checking the signed APKs...\n"

checkError=0

# Each APK gets the version code of the app bundle, plus the code of its ABI.
# Must be kept in sync with the abiVersionCodes map in app/build.gradle.kts.
fdroidAbis="armeabi-v7a:1 arm64-v8a:2 x86:3 x86_64:4"

for abiEntry in ${fdroidAbis}; do
  abi="${abiEntry%%:*}"
  abiCode="${abiEntry##*:}"
  expectedApkVersionCode=$((versionCode + abiCode))
  apkFile="${fdroidTargetPath}/app-fdroid-tchap-withoutpinning-${abi}-release-signed.apk"
  apkBadging=$("${buildToolsPath}"/aapt dump badging "${apkFile}" | grep -m 1 "^package")
  apkVersionCode=$(printf "%s" "${apkBadging}" | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p")
  apkVersionName=$(printf "%s" "${apkBadging}" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p")
  printf "File app-fdroid-tchap-withoutpinning-%s-release-signed.apk: version code %s, version name %s\n" "${abi}" "${apkVersionCode}" "${apkVersionName}"
  if [[ "${apkVersionCode}" != "${expectedApkVersionCode}" ]]; then
    printf "Warning: was expecting the version code %s, but got %s.\n" "${expectedApkVersionCode}" "${apkVersionCode}"
    checkError=1
  fi
  if [[ "${apkVersionName}" != "${version}" ]]; then
    printf "Warning: was expecting the version name %s, but got %s.\n" "${version}" "${apkVersionName}"
    checkError=1
  fi
done

checkVersionResult

printf "\n================================================================================\n"
printf "The APKs in %s have been signed!\n" "${fdroidTargetPath}"

unsignedBundlePath="${gplayTargetPath}/app-gplay-tchap-withpinning-release.aab"
signedBundlePath="${gplayTargetPath}/app-gplay-tchap-withpinning-release-signed.aab"

printf "\n================================================================================\n"
printf "Signing file %s with build-tools version %s for min SDK version %s...\n" "${unsignedBundlePath}" "${buildToolsVersion}" "${minSdkVersion}"

cp "${unsignedBundlePath}" "${signedBundlePath}"

"${buildToolsPath}"/apksigner -J-add-exports=jdk.crypto.cryptoki/sun.security.pkcs11=ALL-UNNAMED sign \
    -v \
    --alignment-preserved true \
    --ks NONE \
    --ks-type PKCS11 \
    --provider-class sun.security.pkcs11.SunPKCS11 \
    --provider-arg "${pkcs11Config}" \
    --ks-pass pass:"${keyStorePassword}" \
    --ks-key-alias "${keyAlias}" \
    --min-sdk-version "${minSdkVersion}" \
    "${signedBundlePath}"

printf "\n================================================================================\n"
printf "Checking the signed app bundle...\n"

checkError=0

bundleVersionCode=$(bundletool dump manifest --bundle="${signedBundlePath}" --xpath=/manifest/@android:versionCode)
bundleVersionName=$(bundletool dump manifest --bundle="${signedBundlePath}" --xpath=/manifest/@android:versionName)
printf "File %s: version code %s, version name %s\n" "$(basename "${signedBundlePath}")" "${bundleVersionCode}" "${bundleVersionName}"
if [[ "${bundleVersionCode}" != "${versionCode}" ]]; then
  printf "Warning: was expecting the version code %s, but got %s.\n" "${versionCode}" "${bundleVersionCode}"
  checkError=1
fi
if [[ "${bundleVersionName}" != "${version}" ]]; then
  printf "Warning: was expecting the version name %s, but got %s.\n" "${version}" "${bundleVersionName}"
  checkError=1
fi

checkVersionResult

printf "\n================================================================================\n"
printf "The file %s has been signed and can be uploaded to the PlayStore!\n" "${signedBundlePath}"

printf "\n================================================================================\n"
printf "Collecting all signed artifacts into a single folder...\n"
signedReleaseDir="${targetPath}/SIGNED_RELEASE"
mkdir -p "${signedReleaseDir}"
cp "${fdroidTargetPath}"/*-signed.apk "${signedReleaseDir}/"
cp "${signedBundlePath}" "${signedReleaseDir}/"

printf "All signed artifacts are available in: %s\n" "${signedReleaseDir}"

if [[ "$OSTYPE" == "darwin"* ]]; then
  read -r -p "Do you want to open this folder in Finder (yes/no) default to yes? " doOpenFinder
  doOpenFinder=${doOpenFinder:-yes}
  if [ "${doOpenFinder}" == "yes" ]; then
    open "${signedReleaseDir}"
  fi
fi

printf "\n================================================================================\n"
read -r -p "Do you want to build the APKs from the app bundle? You need to do this step if you want to install the application to your device. (yes/no) default to no " doBuildApks
doBuildApks=${doBuildApks:-no}

if [ "${doBuildApks}" == "yes" ]; then
  printf "Building apks...\n"
  bundletool build-apks --bundle="${signedBundlePath}" --output="${gplayTargetPath}"/tchapx.apks \
      --ks=./app/signature/debug.keystore --ks-pass=pass:android --ks-key-alias=androiddebugkey --key-pass=pass:android \
      --overwrite

  read -r -p "Do you want to install the application to your device? Make sure there is one (and only one!) connected device first. (yes/no) default to yes " doDeploy
  doDeploy=${doDeploy:-yes}
  if [ "${doDeploy}" == "yes" ]; then
    printf "Installing apk for your device...\n"
    bundletool install-apks --apks="${gplayTargetPath}"/tchapx.apks
    read -r -p "Please run the application on your phone to check that the upgrade went well. Press enter to continue. "
  else
    printf "APK will not be deployed!\n"
  fi
else
  printf "APKs will not be generated!\n"
fi

printf "\n================================================================================\n"
printf "Generate Release Notes and Google Play payload...\n"

get_release_notes "${version}"

# TCHAP - Generate Google Play specific notes
googlePlayNotes=$(echo "$releaseNotesContent" | grep "^* " | sed 's/^* /- /' | sed 's/ by @.*//')
printf "Version name :\n${version}\n\n<fr-FR>\nCette version de Tchap apporte les nouveautés suivantes :\n\n${googlePlayNotes}\n</fr-FR>\n\n"

# :tchap: Google Play auto upload - Write release notes file and set universal APK target path
gplayReleaseNotesFile="${gplayTargetPath}/release_notes_fr-FR.txt"
printf "Cette version de Tchap apporte les nouveautés suivantes :\n\n%s\n" "${googlePlayNotes}" > "${gplayReleaseNotesFile}"
universalApkPath="${signedReleaseDir}/app-gplay-tchap-withpinning-universal-release-signed.apk"
# :tchap: end

printf "\n================================================================================\n"
printf "Create the %s release on GooglePlay.\n" "${gplayTrackLabel}"

gplayUploadDone=0
gplaySentForReview=0
if [[ -n "${gplayServiceAccountPath}" ]]; then
  # :tchap: Google Play auto upload - Pass Tchap release notes file
  # ./tools/release/gplay_release.sh upload "${gplayPackageName}" "${gplayTrack}" "${version}" "${versionCode}" "${signedBundlePath}" "${fastlanePathFile}"
  ./tools/release/gplay_release.sh upload "${gplayPackageName}" "${gplayTrack}" "${version}" "${versionCode}" "${signedBundlePath}" "${gplayReleaseNotesFile}"
  # :tchap: end
  case $? in
    0)
      gplayUploadDone=1
      gplaySentForReview=1
      ;;
    2)
      # The release has been committed, but not sent for review.
      gplayUploadDone=1
      ;;
    *)
      printf "\nThe release could not be created using the Google Play API, please do it manually.\n"
      ;;
  esac
fi

if [[ ${gplayUploadDone} -eq 1 ]]; then
  if ! ./tools/release/gplay_release.sh download-universal-apk "${gplayPackageName}" "${versionCode}" "${universalApkPath}"; then
    printf "\nThe universal APK could not be downloaded using the Google Play API, please download it manually: on GooglePlay console, go to \"App bundle explorer\", select the version code %s, click on the \"Downloads\" tab, and download the \"Signed, universal APK\". Save it, without renaming it, to ~/Downloads or directly to %s\n" "${versionCode}" "${universalApkPath}"
    read -r -p "Press enter to continue. "
  fi
  if [[ ${gplaySentForReview} -eq 0 ]]; then
    printf "\nThe release has NOT been sent for review: go to \"Publishing overview\" on GooglePlay console and send the new release for a review by Google.\n"
    read -r -p "Press enter to continue. "
  fi
  printf "\nIf managed publishing is enabled, once Google has approved the release, go to \"Publishing overview\" on GooglePlay console and click on \"Publish changes\" to publish it.\n"
  read -r -p "Press enter to continue. "
else
  # :tchap: Google Play auto upload - Tchap Play Console URL for selected track
  printf "Go to GooglePlay console : https://play.google.com/console/u/0/developers/7057431657963963746/app/4975852839646682683/tracks/%s\n" "${gplayTrackConsolePath}"
  # :tchap: end
  printf "On GooglePlay console, go to the %s section and click on \"Create new release\" button, then:\n" "${gplayTrackLabel}"
  printf " - upload the file %s.\n" "${signedBundlePath}"
  printf " - copy the VersionName & ReleaseNotes displayed above.\n"
  printf " - download the universal APK, to be able to provide it to the GitHub release: click on the right arrow next to the \"App bundle\", then click on the \"Download\" tab, and download the \"Signed, universal APK\".\n"
  read -r -p "Press enter to continue. "

  printf "Click \"next\" to go to \"Publishing overview\" and send the new release for a review by Google.\n"
  read -r -p "Press enter to continue. "
fi

# TCHAP - Try to move and rename the downloaded universal signed APK (if not already downloaded via API)
if [[ ! -f "${universalApkPath}" ]]; then
  baseVersionCode=$(((10#2000 + ${versionYear}) * 10000 + 10#${versionMonthNoLeadingZero} * 100 + 10#${versionReleaseNumber}))
  universalVersionCode=$((baseVersionCode * 10))
  universalApkName="${universalVersionCode}.apk"

  # Check in ~/Downloads and ~/Download
  downloadedApkPath=""
  if [[ -f "${HOME}/Downloads/${universalApkName}" ]]; then
      downloadedApkPath="${HOME}/Downloads/${universalApkName}"
  elif [[ -f "${HOME}/Download/${universalApkName}" ]]; then
      downloadedApkPath="${HOME}/Download/${universalApkName}"
  fi

  if [[ -n "${downloadedApkPath}" ]]; then
      printf "Found universal APK at %s. Moving to %s...\n" "${downloadedApkPath}" "${signedReleaseDir}"
      mv "${downloadedApkPath}" "${universalApkPath}"
  else
      printf "Warning: Universal APK %s not found in ~/Downloads or ~/Download. You will need to move it to %s manually if you want it included.\n" "${universalApkName}" "${signedReleaseDir}"
      read -r -p "Press enter when ready to continue. "
  fi
fi

printf "\n================================================================================\n"
printf "Compressing the R8 mapping file...\n"

# The mapping file is required to retrace the obfuscated stack traces (rageshakes, Sentry) of the GPlay build.
# It is more than 200MB, but compresses well.
mappingPath="${gplayTargetPath}/mapping.txt"
# :tchap: Google Play auto upload - Use Tchap compressed mapping filename
# compressedMappingPath="${gplayTargetPath}/app-gplay-release-mapping.txt.gz"
compressedMappingPath="${gplayTargetPath}/app-gplay-tchap-withpinning-release-mapping.txt.gz"
# :tchap: end
gzip -9 -c "${mappingPath}" > "${compressedMappingPath}" || fail "unable to compress the mapping file ${mappingPath}."

printf "\n================================================================================\n"
printf "Creating the release on GitHub.\n"

releaseAssets=(
  "${signedBundlePath}"
  "${universalApkPath}"
  "${compressedMappingPath}"
  "${signedReleaseDir}/app-fdroid-tchap-withoutpinning-arm64-v8a-release-signed.apk"
  "${signedReleaseDir}/app-fdroid-tchap-withoutpinning-armeabi-v7a-release-signed.apk"
  "${signedReleaseDir}/app-fdroid-tchap-withoutpinning-x86-release-signed.apk"
  "${signedReleaseDir}/app-fdroid-tchap-withoutpinning-x86_64-release-signed.apk"
)

# Set this variable to something other than 0 to enter the loop, and reset it to 0 when all files are found.
missingAsset=-1

while [[ ${missingAsset} -ne 0 ]]; do
  missingAsset=0
  for releaseAsset in "${releaseAssets[@]}"; do
    if [[ ! -f "${releaseAsset}" ]]; then
      printf "Error: the file %s does not exist.\n" "${releaseAsset}"
      missingAsset=1
    fi
  done

  if [[ ${missingAsset} -ne 0 ]]; then
    read -r -p "Some files are missing, please fix the issue and press enter to retry. Press Ctrl+C to exit. "
  fi
done

printf "Creating the %s v%s and uploading the %d files, this can take a while...\n" "${ghReleaseLabel}" "${version}" "${#releaseAssets[@]}"

releaseNotesContentWithHeader="<!-- Release notes generated using configuration in .github/release.yml at v${version} -->\n\n## Qu'est-ce qui a changé ?\n${releaseNotesContent}"

gh release create "v${version}" \
   --repo tchapgouv/tchap-x-android \
   --title "${appName} v${version}" \
   --notes "$(printf "%b" "${releaseNotesContentWithHeader}")" \
   "${ghReleaseFlags[@]}" \
   --verify-tag \
   "${releaseAssets[@]}"

if [[ $? -ne 0 ]]; then
  printf "Fatal: error while creating the GitHub release.\n"
  exit 1
fi

printf "The %s has been created: https://github.com/tchapgouv/tchap-x-android/releases/tag/v%s\n" "${ghReleaseLabel}" "${version}"
printf "Please verify that all files are correctly uploaded.\n"
read -r -p "Press enter to continue. "

printf "\n================================================================================\n"
printf "Update the project release notes:\n\n"

tchapChangesFile="CHANGES_TCHAP.md"
tchapChangesFileBak="${tchapChangesFile}.tmp"
changesTitle="Changements dans ${appName} v${version}"
changesUnderline="${changesTitle//?/=}"

printf "Updating %s...\n" "${tchapChangesFile}"

printf "%s\n%s\n\n%b\n\n" "${changesTitle}" "${changesUnderline}" "${releaseNotesContentWithHeader}" > "${tchapChangesFileBak}"
cat "${tchapChangesFile}" >> "${tchapChangesFileBak}"
mv "${tchapChangesFileBak}" "${tchapChangesFile}"

printf "The file %s has been updated.\n" "${tchapChangesFile}"
read -r -p "Please check the change and press enter to commit it. "

printf "\n================================================================================\n"
printf "Committing...\n"
git commit -a -m "${changesTitle}"

printf "\n================================================================================\n"
read -r -p "Done, push the branch 'develop' (yes/no) default to yes? (A rebase may be necessary in case develop got new commits) " doPush
doPush=${doPush:-yes}

if [ "${doPush}" == "yes" ]; then
  printf "Pushing branch 'develop'...\n"
  git push origin develop
else
    printf "Not pushing, do not forget to push manually!\n"
fi

printf "\n================================================================================\n"
read -r -p "Do you want to create and push a tag for matrix-rust-sdk? (yes/no) default to yes: " doTagRustSdk
doTagRustSdk=${doTagRustSdk:-yes}

if [ "${doTagRustSdk}" == "yes" ]; then
  rustSdkDir="../matrix-rust-sdk"
  if [ ! -d "${rustSdkDir}" ]; then
    printf "Error: Directory %s not found. Skipping matrix-rust-sdk tagging.\n" "${rustSdkDir}"
  else
    (
      cd "${rustSdkDir}" || exit
      currentBranch=$(git branch --show-current)
      proceedToTag=1

      if [ "${currentBranch}" != "tchap-main-android" ]; then
        printf "Warning: Current branch in matrix-rust-sdk is '%s', not 'tchap-main-android'.\n" "${currentBranch}"
        if git rev-parse --verify tchap-main-android >/dev/null 2>&1; then
          read -r -p "Do you want to switch to 'tchap-main-android' automatically? (yes/no) default to yes: " doSwitchBranch
          doSwitchBranch=${doSwitchBranch:-yes}
          if [ "${doSwitchBranch}" == "yes" ]; then
            git checkout tchap-main-android
            if [ $? -ne 0 ]; then
               printf "Error: Failed to checkout 'tchap-main-android'. Skipping tagging.\n"
               proceedToTag=0
            fi
          else
            printf "Skipping matrix-rust-sdk tagging.\n"
            proceedToTag=0
          fi
        else
          printf "Error: Branch 'tchap-main-android' does not exist locally in matrix-rust-sdk. Skipping tagging.\n"
          proceedToTag=0
        fi
      fi

      if [ ${proceedToTag} -eq 1 ]; then
        rustTag="android-tchap-v${version}"
        printf "Creating tag %s in matrix-rust-sdk...\n" "${rustTag}"
        git tag "${rustTag}"
        if [ $? -ne 0 ]; then
            printf "Error: Failed to create tag %s. It may already exist.\n" "${rustTag}"
        else
            read -r -p "Tag created. Do you want to push this tag to 'origin'? (yes/no) default to yes: " doPushRustTag
            doPushRustTag=${doPushRustTag:-yes}
            if [ "${doPushRustTag}" == "yes" ]; then
                printf "Pushing tag %s to origin...\n" "${rustTag}"
                git push origin "${rustTag}"
            else
                printf "Not pushing the tag to origin. You may need to do it manually.\n"
            fi
        fi
      fi
    )
  fi
fi

printf "\n================================================================================\n"
printf "Message for the Android internal room:\n\n"
printf "# ${appName} v${version}\n\n## Qu'est-ce qui a changé ?\n${releaseNotesContent}\n\n[🧑‍💻 Voir la version sur GitHub](https://github.com/tchapgouv/tchap-x-android/releases/tag/v${version})\n[🚀 Forcer la mise à jour manuelle via le Play Store](https://play.google.com/store/apps/details?id=fr.gouv.tchap.android.x)\n\n"
read -r -p "Send the message manually, and press enter to continue. "

printf "\n================================================================================\n"
printf "Generate SHA256 of all signed APKs :\n\n"

printf "Bonjour,\nLa dernière version de ${appName} v${version} est disponible.\n\nVoici la liste des hash SHA256 :\n\n\`\`\`\n"
# Generate SHA256 of all apk in signedReleaseDir
  (
    cd "${signedReleaseDir}" || exit
    for f in *.apk; do
      if [[ "$OSTYPE" == "darwin"* ]]; then
        shasum -a 256 "$f"
      else
        sha256sum "$f"
      fi
    done
  )
printf "\`\`\`\n\n[🧑‍💻 Voir la version sur GitHub](https://github.com/tchapgouv/tchap-x-android/releases/tag/v${version})\n\n"

read -r -p "Send the message manually in required rooms (see the list of required rooms here: https://docs.numerique.gouv.fr/docs/58817f90-248f-45d1-bf00-661fe933058d/). Then, press enter to continue. "

printf "\n================================================================================\n"
read -r -p "Would you like to remove the temporary directory containing the downloaded and signed artifacts (yes/no) default to yes? " doCleanArtifacts
doCleanArtifacts=${doCleanArtifacts:-yes}

if [ "${doCleanArtifacts}" == "yes" ]; then
  printf "Cleaning up temporary directory...\n"
  rm -rf "${targetPath}"
else
    printf "Temporary directory preserved. Don't forget to clean it up later: %s\n" "${targetPath}"
fi

printf "\n================================================================================\n"
printf "Logging out from GitHub CLI...\n"
gh auth logout

printf "\n================================================================================\n"
printf "Congratulation! Kudos for using this script! Have a nice day!\n"
printf "================================================================================\n"
