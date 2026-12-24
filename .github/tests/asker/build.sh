#!/usr/bin/env bash
# Usage: build.sh <output apk>. Builds the small test app that asks Files for a file. Signed with a key made for this run only.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
work="$(mktemp -d)"
jar="$(ls -d "$ANDROID_HOME"/platforms/android-3*/android.jar | sort -V | tail -1)"
tools="$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)"
mkdir "$work/classes"
javac --release 11 -cp "$jar" -d "$work/classes" "$here/Asker.java"
"$tools/d8" --lib "$jar" --min-api 30 --output "$work" "$work"/classes/com/shomer/test/asker/*.class
cat > "$work/AndroidManifest.xml" <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.shomer.test.asker"
    android:versionCode="1" android:versionName="1">
    <uses-sdk android:minSdkVersion="30" android:targetSdkVersion="30" />
    <queries><package android:name="com.shomer.files" /></queries>
    <application android:label="Asker">
        <activity android:name=".Asker" android:exported="true" />
    </application>
</manifest>
XML
"$tools/aapt2" link -o "$work/raw.apk" -I "$jar" --manifest "$work/AndroidManifest.xml"
(cd "$work" && zip -q raw.apk classes.dex)
"$tools/zipalign" -f 4 "$work/raw.apk" "$1"
keytool -genkeypair -keystore "$work/throwaway.jks" -storepass android -keypass android -alias test \
  -dname CN=throwaway -keyalg RSA -validity 30 >/dev/null 2>&1
"$tools/apksigner" sign --ks "$work/throwaway.jks" --ks-pass pass:android "$1"
