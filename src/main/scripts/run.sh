#!/bin/sh
# 사용법: sh run.sh [-p 포트 | --port=포트] [--help]
# JAVA_HOME, GITCAFE_JAR, JAVA_OPTS 는 백업/복원 스크립트와 같은 방식으로 쓴다.
DIR="$(CDPATH= cd "$(dirname "$0")" && pwd)" || exit 1
JAR="${GITCAFE_JAR:-$DIR/gitcafe.jar}"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
# shellcheck disable=SC2086
exec "$JAVA" $JAVA_OPTS -jar "$JAR" "$@"
