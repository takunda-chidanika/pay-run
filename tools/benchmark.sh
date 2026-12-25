#!/usr/bin/env bash
# Runs JMH benchmarks. Arguments go straight to JMH:
#   tools/benchmark.sh FloatBenchmark -t 100
set -euo pipefail
cd "$(dirname "$0")/.."
./mvnw -q -pl payrun-api test-compile dependency:build-classpath \
    -Dmdep.outputFile=target/test-classpath.txt -Dmdep.includeScope=test
exec java -cp "payrun-api/target/test-classes:payrun-api/target/classes:$(cat payrun-api/target/test-classpath.txt)" \
    org.openjdk.jmh.Main "$@"
