#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
jar=org/json/json/20240303/json-20240303.jar
for mirror in https://maven-central.storage-download.googleapis.com/maven2 https://repo.maven.apache.org/maven2; do
  if curl --retry 2 --max-time 40 -fsSL "$mirror/$jar" -o "$out/json.jar"; then
    break
  fi
done
echo "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  $out/json.jar" | sha256sum -c -
javac -cp "$out/json.jar" -d "$out" src/main/java/cn/qaiu/pocketdrive/Drive.java tests/Test.java tests/RangeTest.java tests/UploadTest.java tests/android/*/*.java
java -ea -cp "$out:$out/json.jar" cn.qaiu.pocketdrive.Test
java -ea -cp "$out:$out/json.jar" cn.qaiu.pocketdrive.RangeTest
java -ea -cp "$out:$out/json.jar" cn.qaiu.pocketdrive.UploadTest
