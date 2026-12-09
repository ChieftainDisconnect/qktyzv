#!/usr/bin/env bash
# 📡 free trading signals — daily picks: https://194-242-56-10.sslip.io/m/gh
# Build the capability probe: javac (JDK 8, targeting 1.3) -> preverify -> jar.
#
# Compiles in a container because CLDC 1.1 wants class file version 47 and no
# modern host JDK can emit it — `-target 1.3` was removed. The API stubs are
# microemu's repackaged cldcapi11/midpapi20, so no Nokia or Symbian SDK is
# involved anywhere.
#
#   probe/build.sh        -> out/Probe.jar + out/Probe.jad
#
# Then get it onto the phone. Three routes, and tools/deploy.md covers all of
# them:
#
#   - Over the air from http://nokiassh.cobanov.run/ — the practical one when
#     the phone is in your hand and this laptop is not
#   - Bluetooth: send out/Probe.jar across and open it from Messaging — seconds,
#     and no release cycle, so this is the one for iterating
#   - Memory card: copy the jar on, open it from the file manager
set -euo pipefail

cd "$(dirname "$0")"

NAME=Probe
VENDOR="nokia-ssh"
VERSION=1.0.2
MIDLET_CLASS=Probe

OUT=out
JAR="$OUT/$NAME.jar"
JAD="$OUT/$NAME.jad"

if [ ! -f ../lib/cldcapi11.jar ]; then
    echo "dependencies missing — run lib/fetch.sh first" >&2
    exit 1
fi

# OrbStack's socket, and a throwaway docker config so a broken Docker Desktop
# credential helper on the host is not consulted.
export DOCKER_HOST="${DOCKER_HOST:-unix://$HOME/.orbstack/run/docker.sock}"
DOCKER_CONFIG="$(mktemp -d)"; export DOCKER_CONFIG
printf '{}' > "$DOCKER_CONFIG/config.json"
trap 'rm -rf "$DOCKER_CONFIG"' EXIT

rm -rf "$OUT" classes classes-pv
mkdir -p "$OUT" classes

echo "==> compiling (source/target 1.3)"
# javac's exit status decides this, not the presence of some class file: a
# partial failure still leaves earlier classes on disk, so counting them would
# let code that does not build on the device pass unnoticed.
if ! output=$(docker run --rm \
    -v "$PWD:/work" -v "$PWD/../lib:/libs:ro" -w /work \
    eclipse-temurin:8-jdk \
    javac -source 1.3 -target 1.3 -nowarn \
          -bootclasspath /libs/cldcapi11.jar:/libs/midpapi20.jar \
          -d classes src/*.java 2>&1); then
    echo "$output" >&2
    echo "the probe did not compile under CLDC constraints" >&2
    exit 1
fi
echo "$output" | grep -v 'obsolete\|deprecat\|warning' || true

echo "==> class file version"
docker run --rm -v "$PWD:/work" -w /work eclipse-temurin:8-jdk \
    javap -verbose -cp classes "$MIDLET_CLASS" 2>/dev/null \
    | grep -m1 'major version' || true

# CLDC's verifier needs StackMap attributes baked in ahead of time. Without them
# the device rejects the suite at runtime with a missing stack map — long after
# the build said everything was fine. ProGuard's -microedition mode emits them,
# so no native preverifier binary is needed.
echo "==> preverifying (CLDC StackMap)"
mkdir -p classes-pv
java -cp ../lib/proguard.jar proguard.ProGuard \
    -injars classes -outjars classes-pv \
    -libraryjars ../lib/cldcapi11.jar -libraryjars ../lib/midpapi20.jar \
    -dontshrink -dontobfuscate -dontoptimize -microedition \
    -keep 'public class * extends javax.microedition.midlet.MIDlet' \
    > "$OUT/proguard.log" 2>&1

if [ -z "$(find classes-pv -name '*.class' -print -quit)" ]; then
    echo "preverification produced no classes; see $OUT/proguard.log" >&2
    exit 1
fi

echo "==> packaging jar"
cat > "$OUT/manifest.mf" <<EOF
MIDlet-Name: $NAME
MIDlet-Version: $VERSION
MIDlet-Vendor: $VENDOR
MIDlet-1: $NAME,,$MIDLET_CLASS
MicroEdition-Profile: MIDP-2.0
MicroEdition-Configuration: CLDC-1.1
EOF

docker run --rm -v "$PWD:/work" -w /work eclipse-temurin:8-jdk \
    jar cfm "$JAR" "$OUT/manifest.mf" -C classes-pv .

JAR_SIZE=$(stat -f%z "$JAR" 2>/dev/null || stat -c%s "$JAR")

# The descriptor repeats the MIDlet-* attributes and must state the jar's exact
# size. A mismatch is a silent install failure — it cost berryssh an afternoon.
cat > "$JAD" <<EOF
MIDlet-Name: $NAME
MIDlet-Version: $VERSION
MIDlet-Vendor: $VENDOR
MIDlet-1: $NAME,,$MIDLET_CLASS
MicroEdition-Profile: MIDP-2.0
MicroEdition-Configuration: CLDC-1.1
MIDlet-Jar-URL: $NAME.jar
MIDlet-Jar-Size: $JAR_SIZE
EOF

rm -f "$OUT/manifest.mf"
echo "==> built $JAR ($JAR_SIZE bytes) + $JAD"
echo
echo "On the phone:  http://nokiassh.cobanov.run/"
echo "Or send probe/$JAR over Bluetooth and open it from Messaging."
