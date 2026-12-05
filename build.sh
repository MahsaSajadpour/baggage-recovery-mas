#!/usr/bin/env bash
# Compiles the Multi-Agent Baggage Recovery System into out/.
# Needs Java 17+ and JADE 4.x at lib/jade.jar (included; downloaded only if missing).
set -euo pipefail
cd "$(dirname "$0")"

JADE_URL="https://jade.tilab.com/maven/com/tilab/jade/jade/4.6.0/jade-4.6.0.jar"
if [ ! -f lib/jade.jar ]; then
  echo "lib/jade.jar not found - downloading JADE 4.6.0 ..."
  mkdir -p lib
  if ! curl -fL --silent --show-error --connect-timeout 15 --max-time 120 -o lib/jade.jar "$JADE_URL"; then
    rm -f lib/jade.jar
    echo "Download failed. Copy jade.jar from the JADE distribution (JADE-bin-4.6.0.zip, folder lib/) to lib/jade.jar"
    exit 1
  fi
fi

rm -rf out
mkdir -p out
javac --release 17 -encoding UTF-8 -cp lib/jade.jar -d out $(find src/main/java -name '*.java')
echo "Build OK -> out/   Run: ./run.sh S1   (or ./run-all.sh)"
