#!/bin/bash
# Construye el APK sin Gradle: aapt2 + javac + d8 + apksigner.
# Requiere ANDROID_HOME con platforms;android-34 y build-tools;35.0.0, y un JDK.
set -euo pipefail
cd "$(dirname "$0")"
SDK=${ANDROID_HOME:-/opt/android-sdk}
BT=$SDK/build-tools/35.0.0
JAR=$SDK/platforms/android-34/android.jar
OUT=build
rm -rf $OUT && mkdir -p $OUT/classes $OUT/assets/www
# La página web del visor va dentro del APK
cp -r ../visor_vin/index.html ../visor_vin/lib $OUT/assets/www/
$BT/aapt2 compile --dir res -o $OUT/res.zip
$BT/aapt2 link -o $OUT/base.apk -I $JAR --manifest AndroidManifest.xml -A $OUT/assets $OUT/res.zip
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath $JAR -classpath $JAR -d $OUT/classes -Xlint:-options $(find src -name '*.java')
(cd $OUT/classes && jar cf ../classes.jar .)
$BT/d8 --release --min-api 24 --lib $JAR --output $OUT $OUT/classes.jar
(cd $OUT && zip -qj base.apk classes.dex)
$BT/zipalign -f -p 4 $OUT/base.apk $OUT/aligned.apk
KS=${KEYSTORE:-$HOME/.android/visorvin.keystore}
if [ ! -f "$KS" ]; then
  mkdir -p "$(dirname "$KS")"
  keytool -genkeypair -keystore "$KS" -storepass visorvin -keypass visorvin -alias visorvin \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Visor VIN" >/dev/null
fi
$BT/apksigner sign --ks "$KS" --ks-pass pass:visorvin --ks-key-alias visorvin --out VisorVIN.apk $OUT/aligned.apk
$BT/apksigner verify VisorVIN.apk && echo "Listo: $(pwd)/VisorVIN.apk"
