#!/bin/sh
# 백업 파일(zip)로 GitCafe 데이터 전체(DB, 저장소, 서버 설정)를 되돌린다. GitCafe 를 종료한 뒤 실행한다.
# 지금 데이터는 지우지 않고 데이터 폴더 안의 before-restore-일시 폴더로 옮겨 둔다.
#
# 사용법: sh gitcafe-restore.sh [백업 파일 경로] [--yes]
#   경로를 주지 않으면 물어본다. --yes 를 주면 확인 없이 복원한다.
# 환경 변수
#   JAVA_HOME    이 값이 있으면 $JAVA_HOME/bin/java 를 쓴다. 없으면 PATH 의 java.
#   GITCAFE_JAR  gitcafe.jar 경로. 없으면 이 스크립트와 같은 폴더의 gitcafe.jar.
#   JAVA_OPTS    java 에 넘길 옵션. (예: -Duser.home=/data 로 데이터 경로를 바꾼다)
DIR="$(cd "$(dirname "$0")" && pwd)"
JAR="${GITCAFE_JAR:-$DIR/gitcafe.jar}"
if [ -n "$JAVA_HOME" ]; then
  JAVA="$JAVA_HOME/bin/java"
else
  JAVA="java"
fi
# shellcheck disable=SC2086
exec "$JAVA" $JAVA_OPTS -cp "$JAR" org.duckdns.hjow.gitcafe.tools.BackupTool restore "$@"
