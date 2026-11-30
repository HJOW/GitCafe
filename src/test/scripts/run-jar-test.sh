#!/bin/bash
# 실행 jar 검사 스크립트. 배포 형태 그대로 `java -jar target/gitcafe.jar` 를 띄워 검사한다.
#
# 하는 일
#   1. 빈 임시 홈으로 jar 를 띄워 초기설정 화면이 나오는지 확인하고, 초기설정, 로그인, 저장소 생성, git clone/push,
#      게시판, 관리 화면을 확인한다. (jar_test.py fresh, setup)
#   2. 프로세스를 끝낸 뒤 같은 홈으로 다시 띄워 데이터가 남아 있는지 확인한다. (jar_test.py persisted)
#   3. 홈 폴더에 .gitcafe 외의 파일이 생기지 않았는지 확인한다.
#   4. .gitcafe 디렉토리를 통째로 지우고 다시 띄워, 모든 데이터가 초기화되어 초기설정 화면이 다시 나오는지 확인한다. (jar_test.py fresh)
#      시험 포트를 쓰기 위해 지운 뒤 gitcafe.properties 하나만 다시 만든다. (DB, 저장소, 로그는 모두 새로 만들어진다)
#
# 준비: 프로젝트 루트에서 `mvn package` 를 먼저 실행한다.
# 사용법: bash src/test/scripts/run-jar-test.sh [java 실행 파일] [포트]
#   java 실행 파일  생략하면 PATH 의 java
#   포트            생략하면 18083. 127.0.0.1 에만 연다.
# 필요한 도구: bash (Windows 는 Git Bash), curl, python 3, git
#
# 프로세스는 kill 로 끝낸다. (Ctrl+C 와 달리 종료 훅이 실행되지 않는 강제 종료이다)
# 임시 파일은 모두 target/jar-work 아래에만 만든다. 실제 홈 폴더의 .gitcafe 는 건드리지 않는다.
# 종료 코드: 모두 통과하면 0, 하나라도 실패하면 1

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
JAVA="${1:-java}"
PORT="${2:-18083}"

if command -v cygpath > /dev/null 2>&1; then
  NATIVE_ROOT="$(cygpath -m "$ROOT")"
else
  NATIVE_ROOT="$ROOT"
fi
PY=""
for candidate in python python3; do
  if "$candidate" -c "import sys; sys.exit(0 if sys.version_info[0] == 3 else 1)" > /dev/null 2>&1; then
    PY="$candidate"
    break
  fi
done
if [ -z "$PY" ]; then
  echo "python 3 을 찾을 수 없습니다."
  exit 1
fi
if [ ! -f "$ROOT/target/gitcafe.jar" ]; then
  echo "target/gitcafe.jar 가 없습니다. 먼저 mvn package 를 실행하세요."
  exit 1
fi

WORK="$ROOT/target/jar-work"
NATIVE_WORK="$NATIVE_ROOT/target/jar-work"
GC="$WORK/home/.gitcafe"
rm -rf "$WORK"
mkdir -p "$WORK/home"
total_fails=0
PID=""
trap '[ -n "$PID" ] && kill "$PID" 2> /dev/null' EXIT

# 시험 포트와 127.0.0.1 바인딩을 쓰도록 설정 파일만 미리 만든다.
write_props() {
  mkdir -p "$GC"
  printf 'server.port=%s\nserver.bind=127.0.0.1\n' "$PORT" > "$GC/gitcafe.properties"
}

# jar 를 띄우고 응답할 때까지 기다린다. 인자: 실행 번호
start() {
  MSYS_NO_PATHCONV=1 "$JAVA" -Duser.home="$NATIVE_WORK/home" -Dfile.encoding=UTF-8 \
    -Dsun.stdout.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar "$NATIVE_ROOT/target/gitcafe.jar" > "$WORK/run$1.out" 2>&1 &
  PID=$!
  for i in $(seq 1 120); do
    if curl -s -o /dev/null "http://127.0.0.1:$PORT/static/css/gitcafe.css"; then
      echo "PASS 실행 $1: java -jar 기동"
      return 0
    fi
    if ! kill -0 "$PID" 2> /dev/null; then
      break
    fi
    sleep 0.5
  done
  echo "FAIL 실행 $1: 기동하지 않았습니다. 출력:"
  cat "$WORK/run$1.out"
  total_fails=$((total_fails + 1))
  return 1
}

# 프로세스를 끝낸다.
stop() {
  kill "$PID" 2> /dev/null
  wait "$PID" 2> /dev/null
  PID=""
  sleep 1
}

# jar_test.py 의 단계를 실행하고 결과를 센다. 인자: 단계 이름
phase() {
  PYTHONIOENCODING=utf-8 "$PY" "$ROOT/src/test/scripts/jar_test.py" "$PORT" "$1" "$WORK" > "$WORK/$1.out" 2>&1
  grep -E "^FAIL|Traceback" "$WORK/$1.out"
  local pass fail
  pass=$(grep -c "^PASS" "$WORK/$1.out")
  if grep -q "^JAR_FAILS=" "$WORK/$1.out"; then
    fail=$(grep "^JAR_FAILS=" "$WORK/$1.out" | cut -d= -f2)
  else
    fail=1
  fi
  echo "   $1: $pass PASS, $fail FAIL"
  total_fails=$((total_fails + fail))
}

echo "== Java: $("$JAVA" -version 2>&1 | head -1)"
echo "== 1. 처음 실행: 초기설정과 기능"
write_props
start 1 && { phase fresh; phase setup; }
stop

echo "== 2. 같은 홈으로 다시 실행: 데이터 유지"
start 2 && phase persisted
stop

echo "== 3. 파일 위치"
created=$(ls -A "$WORK/home" | tr '\n' ' ')
if [ "$created" == ".gitcafe " ]; then
  echo "PASS 홈 디렉토리에는 .gitcafe 만 생성"
else
  echo "FAIL 홈 디렉토리에 생긴 항목: $created"
  total_fails=$((total_fails + 1))
fi
for item in gitcafe.properties db/gitcafe.mv.db repos/jar_repo.git/HEAD logs/gitcafe.0.log; do
  if [ -e "$GC/$item" ]; then
    echo "PASS .gitcafe/$item"
  else
    echo "FAIL .gitcafe/$item 가 없습니다."
    total_fails=$((total_fails + 1))
  fi
done
severe=$(cat "$GC"/logs/gitcafe.*.log | grep -c "SEVERE")
if [ "$severe" == "0" ]; then
  echo "PASS 파일 로그에 SEVERE 없음"
else
  echo "FAIL 파일 로그의 SEVERE $severe 건"
  total_fails=$((total_fails + 1))
fi

echo "== 4. .gitcafe 를 지우고 다시 실행: 초기화"
rm -rf "$GC"
if [ -e "$GC" ]; then
  echo "FAIL .gitcafe 를 지우지 못했습니다."
  total_fails=$((total_fails + 1))
fi
write_props
start 3 && phase fresh
if [ -d "$GC/repos" ] && [ -z "$(ls -A "$GC/repos")" ]; then
  echo "PASS 저장소 디렉토리가 비어 있음"
else
  echo "FAIL 저장소 디렉토리: $(ls -A "$GC/repos" 2>&1)"
  total_fails=$((total_fails + 1))
fi
stop

echo "== 결과: 실패 $total_fails 건"
[ "$total_fails" == "0" ]
