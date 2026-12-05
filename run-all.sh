#!/usr/bin/env bash
# Self-test of the decision components, then every scenario in its own JADE platform.
cd "$(dirname "$0")"
[ -d out ] || ./build.sh || exit 1
java -cp "lib/jade.jar:out" brs.SelfTest || exit 1
echo
fail=0
for s in S1 S2 S3 S4 S5 S6 S7 S8; do
  out=$(java -cp "lib/jade.jar:out" brs.Main "$s" --no-color 2>&1)
  code=$?
  line=$(echo "$out" | grep '^    expected' | sed 's/.*-> //')
  printf '%-3s %s\n' "$s" "${line:-no result (exit $code)}"
  [ $code -eq 0 ] || fail=1
done
echo
[ $fail -eq 0 ] && echo "All scenarios passed. Transcripts are in logs/." || echo "Some scenarios failed; see logs/."
exit $fail
