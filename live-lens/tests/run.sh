#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -Xlint:-options -d "$classes" \
    app/src/main/java/com/xcology/livelens/MeshMath.java tests/MeshMathTest.java
java -cp "$classes" com.xcology.livelens.MeshMathTest

