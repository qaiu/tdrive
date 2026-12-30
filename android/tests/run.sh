#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
curl -fsSL https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar -o "$out/json.jar"
javac -cp "$out/json.jar" -d "$out" src/main/java/cn/qaiu/pocketdrive/Drive.java tests/Test.java tests/RangeTest.java tests/UploadTest.java tests/android/*/*.java
java -ea -cp "$out:$out/json.jar" cn.qaiu.pocketdrive.Test
java -ea -cp "$out:$out/json.jar" cn.qaiu.pocketdrive.RangeTest
java -ea -cp "$out:$out/json.jar" cn.qaiu.pocketdrive.UploadTest
