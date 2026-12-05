#!/usr/bin/env bash
# Runs one or more scenarios on one JADE platform, e.g.
#   ./run.sh S1                 main recovery
#   ./run.sh S2 --verbose       disruption and re-planning, with message contents
#   ./run.sh S1 --gui           also opens the JADE RMA (use Tools > Start Sniffer)
#   ./run.sh S1 S2 S5           three passengers at the same time
cd "$(dirname "$0")"
[ -d out ] || ./build.sh
exec java -cp "lib/jade.jar:out" brs.Main "$@"
