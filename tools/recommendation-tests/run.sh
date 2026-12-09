#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
D=app/src/main/java/com/nimaa/hidara
T=tools/recommendation-tests
JAR=$(mktemp -d)/tests.jar
kotlinc "$D/data/model/Models.kt" "$D/data/model/MusicOnly.kt" "$D/data/intelligence/"{AdaptiveRanker,CandidateFusion,DiscoveryPolicy,HyperLearner,LikedPriority,LocalSessionModel,OmniContext,RadioSkipPolicy,SessionRecommendationPolicy}.kt "$T/"*.kt -d "$JAR"
for f in "$T/"*.kt; do kotlin -classpath "$JAR" "com.nimaa.hidara.data.intelligence.$(basename "$f" .kt)Kt"; done
