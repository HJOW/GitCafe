#!/bin/bash
# GitCafe 통합 테스트 실행 스크립트.
#
# 하는 일
#   1. IntegrationProbe (src/test/java) 를 임시 홈 디렉토리로 실행한다.
#      기동하면서 설정, DB, 로그 기능을 검사하고, 테스트용 주소를 등록한 HTTP 서버를 띄운다.
#   2. curl 로 본문 전송, 스트리밍, 쿠키, 오류 처리 등을 검사한다.
#   3. raw_http_test.py 로 비정상 요청, 한글 입력, 연결 유지 등을 원시 소켓으로 검사한다.
#   4. 서버를 멈추고 결과를 요약한다.
#
# 준비: 프로젝트 루트에서 `mvn package` 를 먼저 실행한다. (target/gitcafe.jar, target/test-classes 가 필요하다)
# 사용법: bash src/test/scripts/run-integration-tests.sh [java 실행 파일] [포트] [slow]
#   java 실행 파일  생략하면 PATH 의 java. Java 8 로 검사하려면 JDK 8 의 java 경로를 준다.
#   포트            생략하면 18081. 127.0.0.1 에만 연다.
#   slow            붙이면 15초가 걸리는 keep-alive 대기 시간 검사도 한다.
# 필요한 도구: bash (Windows 는 Git Bash), curl, python 3
#
# 임시 파일은 모두 target/it-work 아래에만 만든다. 실제 홈 폴더의 .gitcafe 는 건드리지 않는다.
# 종료 코드: 모두 통과하면 0, 하나라도 실패하면 1

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
JAVA="${1:-java}"
PORT="${2:-18081}"
SLOW="$3"

# Windows(Git Bash)에서는 Java 에 넘기는 경로를 Windows 형식으로 바꾸고 클래스패스 구분자로 ; 를 쓴다.
if command -v cygpath > /dev/null 2>&1; then
  NATIVE_ROOT="$(cygpath -m "$ROOT")"
  SEP=";"
else
  NATIVE_ROOT="$ROOT"
  SEP=":"
fi
# 파이썬 3 을 고른다. python 명령을 먼저 쓰고, 없을 때만 python3 을 쓴다.
# (Windows 의 python3 은 스토어 안내용 빈 실행 파일일 수 있으므로, 이름만 보지 않고 직접 실행해 확인한다)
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

JAR="$ROOT/target/gitcafe.jar"
TEST_CLASSES="$ROOT/target/test-classes"
if [ ! -f "$JAR" ] || [ ! -d "$TEST_CLASSES/org" ]; then
  echo "target/gitcafe.jar 또는 target/test-classes 가 없습니다. 먼저 mvn package 를 실행하세요."
  exit 1
fi

WORK="$ROOT/target/it-work"
NATIVE_WORK="$NATIVE_ROOT/target/it-work"
rm -rf "$WORK"
mkdir -p "$WORK/home" "$WORK/data"
OUT="$WORK/probe.out"
STOP="$WORK/stop"
trap 'touch "$STOP"' EXIT

total_fails=0

echo "== Java: $("$JAVA" -version 2>&1 | head -1)"
MSYS_NO_PATHCONV=1 "$JAVA" -Duser.home="$NATIVE_WORK/home" \
  -Dfile.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -Dstdout.encoding=UTF-8 \
  -cp "$NATIVE_ROOT/target/gitcafe.jar$SEP$NATIVE_ROOT/target/test-classes" \
  org.duckdns.hjow.gitcafe.IntegrationProbe "$PORT" "$NATIVE_WORK/stop" > "$OUT" 2>&1 &

for i in $(seq 1 60); do
  grep -q "PROBE_READY" "$OUT" 2> /dev/null && break
  sleep 0.5
done
if ! grep -q "PROBE_READY" "$OUT"; then
  echo "테스트 서버가 뜨지 않았습니다. 출력:"
  cat "$OUT"
  exit 1
fi

# ---------------------------------------------------------------------------------------------
echo "== 1. 기반 기능 검사 (설정, DB, 로그)"
grep -E "^FAIL" "$OUT"
unit_pass=$(grep -c "^PASS" "$OUT")
unit_fail=$(grep -c "^FAIL" "$OUT")
echo "   $unit_pass PASS, $unit_fail FAIL"
total_fails=$((total_fails + unit_fail))

# ---------------------------------------------------------------------------------------------
echo "== 2. HTTP 검사 (curl)"
U="http://127.0.0.1:$PORT"
cd "$WORK/data" || exit 1
"$PY" - << 'PYEOF'
import gzip, os
open('big.bin', 'wb').write(os.urandom(3 * 1024 * 1024 + 123))
text = b'hello gitcafe ' * 5000
open('text.bin', 'wb').write(text)
open('text.gz', 'wb').write(gzip.compress(text, mtime=0))
open('bigform.txt', 'wb').write(b'a=' + b'x' * (2 * 1024 * 1024 + 10))
PYEOF
sum_of() { "$PY" -c "import hashlib,sys;d=open(sys.argv[1],'rb').read();print('len=%d md5=%s'%(len(d),hashlib.md5(d).hexdigest()))" "$1"; }
size_of() { wc -c < "$1" | tr -d ' '; }
BIG=$(sum_of big.bin)
BIG_LEN=$(size_of big.bin)
TXT=$(sum_of text.bin)
GZ_LEN=$(size_of text.gz)

curl_fails=0
t() {
  if [ "$2" == "$3" ]; then
    echo "PASS $1"
  else
    echo "FAIL $1 : got [$2] want [$3]"
    curl_fails=$((curl_fails + 1))
  fi
}
t "Content-Length 본문 3MB" "$(curl -s --data-binary @big.bin -H 'Expect:' $U/echo)" "$BIG cl=$BIG_LEN"
t "chunked 본문 3MB" "$(curl -s --data-binary @big.bin -H 'Transfer-Encoding: chunked' -H 'Expect:' $U/echo)" "$BIG cl=-1"
t "gzip 본문" "$(curl -s --data-binary @text.gz -H 'Content-Encoding: gzip' $U/echo)" "$TXT cl=$GZ_LEN"
t "gzip + chunked 본문" "$(curl -s --data-binary @text.gz -H 'Content-Encoding: gzip' -H 'Transfer-Encoding: chunked' $U/echo)" "$TXT cl=-1"
t "Expect: 100-continue" "$(curl -s -v --data-binary @big.bin -H 'Expect: 100-continue' $U/echo 2>&1 | grep -cE "< HTTP/1.1 100 Continue|^len=$BIG_LEN")" "2"
t "지원 안 하는 Content-Encoding -> 415" "$(curl -s -o /dev/null -w '%{http_code}' --data-binary @text.bin -H 'Content-Encoding: br' $U/echo)" "415"
t "폼 2MB 초과 -> 413" "$(curl -s -o /dev/null -w '%{http_code}' -H 'Expect:' --data-binary @bigform.txt $U/form)" "413"
t "쿠키 읽기" "$(curl -s -H 'Cookie: a=1; GCSESSION=xyz; b="q v"; a=2' $U/cookie)" "cookies={a=1, GCSESSION=xyz, b=q v}"
t "Set-Cookie 기본 속성" "$(curl -s -i $U/cookie | grep -c 'Set-Cookie: GCSESSION=abc123; Path=/; HttpOnly; SameSite=Lax')" "1"
curl -s -D h.txt -o stream.out "$U/stream?n=500"
t "chunked 스트리밍 응답 5MB" "$(grep -ci 'transfer-encoding: chunked' h.txt) $(size_of stream.out)" "1 5000000"
curl -s --http1.0 -D h.txt -o stream10.out "$U/stream?n=50"
t "HTTP/1.0 스트리밍" "$(grep -ci 'connection: close' h.txt) $(size_of stream10.out)" "1 500000"
t "길이 지정 스트림" "$(curl -s $U/fixed)" "0123456789"
t "빈 응답은 Content-Length: 0" "$(curl -s -i $U/empty | grep -ci 'content-length: 0')" "1"
curl -s -o partial.out $U/partial
code=$?
t "응답 도중 오류 -> 연결 비정상 종료 (curl 종료 코드 18)" "$code $(cat partial.out)" "18 partial"
t "500 화면에 내부 정보 없음" "$(curl -s -i $U/boom | grep -cE 'secret-detail|IllegalState|at org')" "0"
t "오류 메시지 HTML 이스케이프" "$(curl -s $U/xss | grep -c '&lt;script&gt;alert(1)&lt;/script&gt; &amp; &quot;q&quot;')" "1"
t "응답 헤더 삽입 차단 -> 500" "$(curl -s -i $U/inject | grep -ciE 'evil')$(curl -s -o /dev/null -w '%{http_code}' $U/inject)" "0500"
t "리다이렉트 303 + 인코딩된 Location" "$(curl -s -i $U/redirect | grep -cE 'HTTP/1.1 303|Location: /repo/abcd/tree/%EB%AC%B8%EC%84%9C/%EC%83%88%20%ED%8F%B4%EB%8D%94')" "2"
t "필터 순서와 차단" "$(curl -s -i $U/repo/new | grep -ci 'x-filter') $(curl -s $U/blocked)" "2 blocked by filter"
t "라우터: 고정 조각 우선, 빈 나머지, 중복 슬래시, 405" "$(curl -s $U/repo/new)|$(curl -s $U/repo/abcd/tree | cut -d' ' -f1-3)|$(curl -s $U//repo//abcd/)|$(curl -s -o /dev/null -w '%{http_code}' -X POST $U/repo/abcd)" "route=new|route=tree id=abcd path=[]|route=repo id=abcd|405"
echo "   $curl_fails FAIL"
total_fails=$((total_fails + curl_fails))

# ---------------------------------------------------------------------------------------------
echo "== 3. HTTP 검사 (원시 소켓)"
PYTHONIOENCODING=utf-8 "$PY" "$ROOT/src/test/scripts/raw_http_test.py" "$PORT" $SLOW > "$WORK/raw.out" 2>&1
grep -E "^FAIL|Traceback|Error" "$WORK/raw.out"
raw_pass=$(grep -c "^PASS" "$WORK/raw.out")
if grep -q "^RAW_FAILS=" "$WORK/raw.out"; then
  raw_fail=$(grep "^RAW_FAILS=" "$WORK/raw.out" | cut -d= -f2)
else
  echo "FAIL 원시 소켓 테스트가 끝까지 실행되지 않았습니다. ($WORK/raw.out 참고)"
  raw_fail=1
fi
echo "   $raw_pass PASS, $raw_fail FAIL"
total_fails=$((total_fails + raw_fail))

# ---------------------------------------------------------------------------------------------
echo "== 4. 서버 정지"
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
logged=$(grep -c "SEVERE.*GET /partial" "$WORK/home/.gitcafe/logs/gitcafe.0.log")
if [ "$logged" == "1" ]; then
  echo "PASS 응답 도중 오류는 파일 로그에 한 번만 기록"
else
  echo "FAIL 응답 도중 오류의 파일 로그 기록 횟수: $logged (1 이어야 함)"
  total_fails=$((total_fails + 1))
fi
created=$(ls -A "$WORK/home" | tr '\n' ' ')
if [ "$created" == ".gitcafe " ]; then
  echo "PASS 홈 디렉토리에는 .gitcafe 만 생성"
else
  echo "FAIL 홈 디렉토리에 생긴 항목: $created"
  total_fails=$((total_fails + 1))
fi

echo "== 결과: 실패 $total_fails 건"
[ "$total_fails" == "0" ]
