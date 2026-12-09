#!/usr/bin/env bash
# 📡 Signals → https://194-242-56-10.sslip.io/m/gh
# Fetch the build dependencies. They are not committed: the API stubs and
# ProGuard are third-party artifacts with their own licences, and pinning them
# by URL keeps the repository to source only.
#
# Same versions as berryssh, deliberately — the two builds should not drift on
# their stubs, or one of them will accept code the other rejects.
set -euo pipefail
cd "$(dirname "$0")"

fetch() {
    local url=$1 out=$2
    if [ -f "$out" ]; then
        echo "  have $out"
        return
    fi
    echo "  fetching $out"
    curl -fsSL -o "$out" "$url"
}

# MIDP 2.0 / CLDC 1.1 API stubs, from microemu (LGPL). Compile-time only.
#
# The E72 reports MIDP 2.1, but compiling against the 2.0 stubs is the point:
# anything that needs 2.1 is something berryssh's shared code cannot use, and
# the compiler should say so here rather than the device saying it later.
MICROEMU=https://repo1.maven.org/maven2/org/microemu
fetch "$MICROEMU/cldcapi11/2.0.4/cldcapi11-2.0.4.jar" cldcapi11.jar
fetch "$MICROEMU/midpapi20/2.0.4/midpapi20-2.0.4.jar" midpapi20.jar

# ProGuard, used only for its -microedition preverifier (GPL-2.0).
fetch "https://repo1.maven.org/maven2/net/sf/proguard/proguard-base/6.2.2/proguard-base-6.2.2.jar" \
      proguard.jar

echo "done"
