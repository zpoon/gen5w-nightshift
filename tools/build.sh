#!/bin/sh
# dist/nightshift.zip (the NEMESIS package) and dist/nightshift-hello.zip (the example).
# ANDROID_SDK: with platform 19 and build-tools 34; JAVA_HOME: a JDK 17 (d8 34 fails on 21).
# NS_SUFFIX: ".<build>" for a test build: above the last release, below nothing but the next VERSION.
set -e
cd "$(dirname "$0")/.."
SDK=${ANDROID_SDK:-/root/tools/sdk}; AJ=$SDK/platforms/android-19/android.jar
[ -n "$JAVA_HOME" ] && PATH=$JAVA_HOME/bin:$PATH
rm -rf build dist; mkdir -p build/classes build/pkg dist
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$AJ" -d build/classes $(find src -name '*.java')
"$SDK/build-tools/34.0.0/d8" --release --min-api 19 --lib "$AJ" --output build/nightshift.zip $(find build/classes -name '*.class')
cp -R package/. build/pkg
cp build/nightshift.zip build/pkg/bin/nightshift.jar
sed -i "s/^package-version=.*/package-version=$(cat VERSION)$NS_SUFFIX/" build/pkg/NEMESIS.data
for d in build/pkg examples/hello; do python3 -I tools/check_descriptor.py $d; done
( cd build/pkg && zip -qrX ../../dist/nightshift.zip . )
( cd examples/hello && zip -qrX ../../dist/nightshift-hello.zip . )
ls -l dist
