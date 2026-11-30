#!/bin/bash
# GitCafe 웹 화면 테스트 실행 스크립트. (단계 3 이후: 초기설정, 로그인, 화면 기능)
#
# 하는 일
#   1. WebProbe (src/test/java) 를 빈 임시 홈 디렉토리로 실행한다.
#      직접 호출로 검사할 항목(해시, 토큰, 입력 검증, 시간에 따른 차단과 세션 만료, 초기설정)을 검사하고,
#      운영 코드와 똑같이 조립한 웹 화면을 띄운다.
#   2. web_test.py 로 브라우저처럼 요청을 보내 화면 기능을 검사한다.
#   3. 서버를 정상 종료 절차대로 멈추고, 홈 디렉토리에 .gitcafe 외의 파일이 생기지 않았는지 확인한다.
#
# 준비: 프로젝트 루트에서 `mvn package` 를 먼저 실행한다. (target/gitcafe.jar, target/test-classes 가 필요하다)
# 사용법: bash src/test/scripts/run-web-tests.sh [java 실행 파일] [포트]
#   java 실행 파일  생략하면 PATH 의 java. Java 8 로 검사하려면 JDK 8 의 java 경로를 준다.
#   포트            생략하면 18082. 127.0.0.1 에만 연다.
# 필요한 도구: bash (Windows 는 Git Bash), python 3, git. Windows 에서는 PowerShell 5.1 과 cmd 도 쓴다.
#
# 임시 파일은 모두 target/web-work 아래에만 만든다. 실제 홈 폴더의 .gitcafe 는 건드리지 않는다.
# 종료 코드: 모두 통과하면 0, 하나라도 실패하면 1

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
JAVA="${1:-java}"
PORT="${2:-18082}"

if command -v cygpath > /dev/null 2>&1; then
  NATIVE_ROOT="$(cygpath -m "$ROOT")"
  SEP=";"
else
  NATIVE_ROOT="$ROOT"
  SEP=":"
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
if [ ! -f "$ROOT/target/gitcafe.jar" ] || [ ! -f "$ROOT/target/test-classes/org/duckdns/hjow/gitcafe/WebProbe.class" ]; then
  echo "target/gitcafe.jar 또는 WebProbe 클래스가 없습니다. 먼저 mvn package 를 실행하세요."
  exit 1
fi

WORK="$ROOT/target/web-work"
NATIVE_WORK="$NATIVE_ROOT/target/web-work"
rm -rf "$WORK"
mkdir -p "$WORK/home" "$WORK/unit"
OUT="$WORK/probe.out"
STOP="$WORK/stop"
trap 'touch "$STOP"' EXIT
total_fails=0

echo "== Java: $("$JAVA" -version 2>&1 | head -1)"
MSYS_NO_PATHCONV=1 "$JAVA" -Duser.home="$NATIVE_WORK/home" \
  -Dfile.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -Dstdout.encoding=UTF-8 \
  -cp "$NATIVE_ROOT/target/gitcafe.jar$SEP$NATIVE_ROOT/target/test-classes" \
  org.duckdns.hjow.gitcafe.WebProbe "$PORT" "$NATIVE_WORK/stop" "$NATIVE_WORK/unit" > "$OUT" 2>&1 &

for i in $(seq 1 120); do
  grep -q "PROBE_READY" "$OUT" 2> /dev/null && break
  grep -q "Exception" "$OUT" 2> /dev/null && break
  sleep 0.5
done
if ! grep -q "PROBE_READY" "$OUT"; then
  echo "테스트 서버가 뜨지 않았습니다. 출력:"
  cat "$OUT"
  exit 1
fi

echo "== 1. 단위 검사 (직접 호출)"
grep -E "^FAIL" "$OUT"
unit_pass=$(grep -c "^PASS" "$OUT")
unit_fail=$(grep -c "^FAIL" "$OUT")
echo "   $unit_pass PASS, $unit_fail FAIL  ($(grep -o '해시 1회 [0-9]*ms' "$OUT"))"
total_fails=$((total_fails + unit_fail))

echo "== 2. 웹 화면 검사"
PYTHONIOENCODING=utf-8 "$PY" "$ROOT/src/test/scripts/web_test.py" "$PORT" "$WORK/home/.gitcafe" > "$WORK/web.out" 2>&1
grep -E "^==|^FAIL|Traceback|Error" "$WORK/web.out"
web_pass=$(grep -c "^PASS" "$WORK/web.out")
if grep -q "^WEB_FAILS=" "$WORK/web.out"; then
  web_fail=$(grep "^WEB_FAILS=" "$WORK/web.out" | cut -d= -f2)
else
  echo "FAIL 웹 화면 테스트가 끝까지 실행되지 않았습니다. ($WORK/web.out 참고)"
  web_fail=1
fi
echo "   $web_pass PASS, $web_fail FAIL"
total_fails=$((total_fails + web_fail))

echo "== 3. 서버 정지와 파일 위치"
touch "$STOP"
for i in $(seq 1 40); do
  grep -q "PROBE_STOPPED" "$OUT" && break
  sleep 0.5
done
if grep -q "PROBE_STOPPED" "$OUT"; then
  echo "PASS 서버 정지"
else
  echo "FAIL 서버 정지"
  total_fails=$((total_fails + 1))
fi
created=$(ls -A "$WORK/home" | tr '\n' ' ')
if [ "$created" == ".gitcafe " ]; then
  echo "PASS 홈 디렉토리에는 .gitcafe 만 생성"
else
  echo "FAIL 홈 디렉토리에 생긴 항목: $created"
  total_fails=$((total_fails + 1))
fi
severe=$(grep -c "SEVERE" "$WORK/home/.gitcafe/logs/gitcafe.0.log")
if [ "$severe" == "0" ]; then
  echo "PASS 파일 로그에 SEVERE 없음"
else
  echo "FAIL 파일 로그의 SEVERE $severe 건"
  grep -A3 "SEVERE" "$WORK/home/.gitcafe/logs/gitcafe.0.log" | head -20
  total_fails=$((total_fails + 1))
fi

echo "== 결과: 실패 $total_fails 건"
[ "$total_fails" == "0" ]
