#!/bin/bash
# 백업/복원 도구 검사 스크립트. 배포 형태 그대로 target/gitcafe-backup.sh, gitcafe-restore.sh (Windows 에서는 .bat 도) 를 실행한다.
#
# 하는 일
#   1. 임시 홈으로 java -jar 를 띄워 초기설정, 저장소, push, 공지, 토큰을 만든다. (jar_test.py setup)
#   2. GitCafe 가 실행 중이면 백업과 복원을 거부하는지 확인한다.
#   3. 종료한 뒤 백업한다. (인자로 경로, 표준 입력으로 경로, 덮어쓰기 확인 거절과 --yes) zip 항목과 백업 정보를 확인한다.
#   4. .gitcafe 를 통째로 지운 뒤 복원하고, 다시 띄워 로그인, 저장소, README, 공지, git clone 이 되는지 확인한다. (jar_test.py persisted)
#   5. 데이터가 있는 상태에서 확인을 거절하면 바뀌지 않고, .bat 으로 복원하면 이전 데이터가 before-restore-일시 에 남는지 확인한다.
#   6. 없는 파일, zip 이 아닌 파일, 허용되지 않는 항목(../), 지원하지 않는 형식을 거부하는지, 영어 안내가 나오는지 확인한다.
#
# 준비: 프로젝트 루트에서 `mvn package` 를 먼저 실행한다. (target/gitcafe.jar 와 target/gitcafe-*.sh 가 필요하다)
# 사용법: bash src/test/scripts/run-backup-test.sh [java 실행 파일] [포트]
#   java 실행 파일  생략하면 PATH 의 java
#   포트            생략하면 18084. 127.0.0.1 에만 연다.
# 필요한 도구: bash (Windows 는 Git Bash), curl, python 3, git
#
# 임시 파일은 모두 target/backup-work 아래에만 만든다. 실제 홈 폴더의 .gitcafe 는 건드리지 않는다.
# 종료 코드: 모두 통과하면 0, 하나라도 실패하면 1

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
JAVA="${1:-java}"
PORT="${2:-18084}"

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
if [ ! -f "$ROOT/target/gitcafe.jar" ] || [ ! -f "$ROOT/target/gitcafe-backup.sh" ]; then
  echo "target/gitcafe.jar 또는 target/gitcafe-backup.sh 가 없습니다. 먼저 mvn package 를 실행하세요."
  exit 1
fi

WORK="$ROOT/target/backup-work"
NATIVE_WORK="$NATIVE_ROOT/target/backup-work"
GC="$WORK/home/.gitcafe"
rm -rf "$WORK"
mkdir -p "$WORK/home" "$WORK/out"
total_fails=0
PID=""
trap '[ -n "$PID" ] && kill "$PID" 2> /dev/null' EXIT

# 스크립트가 쓸 java 와 데이터 경로. JAVA 가 경로이면 JAVA_HOME 을 그 JDK 로 정한다.
if [ -x "$JAVA" ] || [ -x "$JAVA.exe" ]; then
  export JAVA_HOME="$(cd "$(dirname "$JAVA")/.." && pwd)"
else
  unset JAVA_HOME
fi
# 출력을 파일로 받으므로 UTF-8 로 쓰게 한다. (Windows 에서 파이프 출력의 기본 문자셋은 MS949)
ENC_OPTS="-Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -Dsun.stderr.encoding=UTF-8"
export JAVA_OPTS="-Duser.home=$NATIVE_WORK/home -Dgitcafe.lang=ko $ENC_OPTS"

# 결과 한 건을 출력하고 실패를 센다. 인자: 이름, 통과 여부(0 이면 통과), 참고 값
check() {
  if [ "$2" == "0" ]; then
    echo "PASS $1"
  else
    echo "FAIL $1 : $3"
    total_fails=$((total_fails + 1))
  fi
}

write_props() {
  mkdir -p "$GC"
  printf 'server.port=%s\nserver.bind=127.0.0.1\n' "$PORT" > "$GC/gitcafe.properties"
}

start() {
  MSYS_NO_PATHCONV=1 "$JAVA" -Duser.home="$NATIVE_WORK/home" -Dfile.encoding=UTF-8 \
    -Dsun.stdout.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar "$NATIVE_ROOT/target/gitcafe.jar" > "$WORK/run$1.out" 2>&1 &
  PID=$!
  for i in $(seq 1 120); do
    if curl -s -o /dev/null "http://127.0.0.1:$PORT/static/css/gitcafe.css"; then
      return 0
    fi
    if ! kill -0 "$PID" 2> /dev/null; then
      break
    fi
    sleep 0.5
  done
  check "실행 $1: java -jar 기동" 1 "$(cat "$WORK/run$1.out")"
  return 1
}

stop() {
  kill "$PID" 2> /dev/null
  wait "$PID" 2> /dev/null
  PID=""
  sleep 1
}

phase() {
  PYTHONIOENCODING=utf-8 "$PY" "$ROOT/src/test/scripts/jar_test.py" "$PORT" "$1" "$WORK" > "$WORK/$1.out" 2>&1
  grep -E "^FAIL|Traceback" "$WORK/$1.out"
  local fail
  if grep -q "^JAR_FAILS=" "$WORK/$1.out"; then
    fail=$(grep "^JAR_FAILS=" "$WORK/$1.out" | cut -d= -f2)
  else
    fail=1
  fi
  check "jar_test.py $1 ($(grep -c "^PASS" "$WORK/$1.out") PASS)" "$fail" "$WORK/$1.out"
}

# 스크립트를 실행하고 종료 코드와 출력을 남긴다. 인자: 출력 이름, 스크립트 이름, 스크립트 인자...
run_tool() {
  local name="$1"
  shift
  local script="$1"
  shift
  sh "$ROOT/target/$script" "$@" > "$WORK/$name.out" 2>&1 < /dev/null
  echo $? > "$WORK/$name.code"
}

code_of() { cat "$WORK/$1.code"; }
out_has() { grep -q "$2" "$WORK/$1.out" && echo 0 || echo 1; }

echo "== Java: $("$JAVA" -version 2>&1 | head -1)"
echo "== 1. 데이터 준비"
write_props
start 1 && phase setup

echo "== 2. 실행 중에는 거부"
run_tool busy_backup gitcafe-backup.sh "$NATIVE_WORK/out/busy.zip"
check "실행 중 백업 거부 (종료 코드 1, 안내)" "$([ "$(code_of busy_backup)" == "1" ] && [ ! -e "$WORK/out/busy.zip" ] && out_has busy_backup "GitCafe 가 실행 중이라")" "$(cat "$WORK/busy_backup.out")"
stop

echo "== 3. 백업"
run_tool backup1 gitcafe-backup.sh "$NATIVE_WORK/out/b1.zip"
check "백업 (경로 인자)" "$([ "$(code_of backup1)" == "0" ] && [ -f "$WORK/out/b1.zip" ] && out_has backup1 "백업을 마쳤습니다")" "$(cat "$WORK/backup1.out")"
"$PY" - "$WORK/out/b1.zip" > "$WORK/zipcheck.out" 2>&1 <<'PYEOF'
import sys, zipfile
z = zipfile.ZipFile(sys.argv[1])
names = z.namelist()
manifest = z.read('gitcafe-backup.properties').decode('utf-8')
sql = z.read('db/gitcafe.sql').decode('utf-8')
ok = (names[0] == 'gitcafe-backup.properties' and 'db/gitcafe.sql' in names and 'gitcafe.properties' in names
      and 'repos/jar_repo.git/HEAD' in names and any(n.startswith('repos/jar_repo.git/objects/') for n in names)
      and not any(n.startswith('logs/') or n.startswith('trash/') or n == 'jgit.config' for n in names)
      and 'format=1' in manifest and 'repo.count=1' in manifest and 'user.count=1' in manifest
      and 'CREATE' in sql and 'jar_admin' in sql and 'INSERT INTO "PUBLIC"."GC_POST"' in sql)
print('OK' if ok else 'BAD', names[:5], manifest)
PYEOF
check "백업 파일 구성: 정보, DB(SQL), 설정, 저장소 / 로그 제외" "$(grep -q '^OK' "$WORK/zipcheck.out" && echo 0 || echo 1)" "$(cat "$WORK/zipcheck.out")"

printf '%s\n' "$NATIVE_WORK/out" | sh "$ROOT/target/gitcafe-backup.sh" > "$WORK/prompt.out" 2>&1
code=$?
check "백업 경로를 물어보고 폴더를 주면 그 안에 만듦" "$([ "$code" == "0" ] && ls "$WORK"/out/gitcafe-backup-*.zip > /dev/null 2>&1 && grep -q "백업 파일을 저장할 경로를 입력하세요" "$WORK/prompt.out" && echo 0 || echo 1)" "$(cat "$WORK/prompt.out")"
before_size=$(wc -c < "$WORK/out/b1.zip")
printf 'no\n' | sh "$ROOT/target/gitcafe-backup.sh" "$NATIVE_WORK/out/b1.zip" > "$WORK/overwrite_no.out" 2>&1
code=$?
check "이미 있는 파일: 덮어쓰기를 거절하면 취소 (종료 코드 3)" "$([ "$code" == "3" ] && grep -q "덮어쓸까요" "$WORK/overwrite_no.out" && echo 0 || echo 1)" "$code $(cat "$WORK/overwrite_no.out")"
run_tool overwrite_yes gitcafe-backup.sh "$NATIVE_WORK/out/b1.zip" --yes
check "--yes 이면 확인 없이 덮어씀" "$([ "$(code_of overwrite_yes)" == "0" ] && echo 0 || echo 1)" "$(cat "$WORK/overwrite_yes.out")"
check "임시 파일(.part)이 남지 않음" "$(ls "$WORK"/out/*.part > /dev/null 2>&1 && echo 1 || echo 0)" "$(ls "$WORK/out")"

echo "== 4. .gitcafe 를 지우고 복원"
rm -rf "$GC"
write_props
run_tool restore1 gitcafe-restore.sh "$NATIVE_WORK/out/b1.zip" --yes
check "복원 (--yes)" "$([ "$(code_of restore1)" == "0" ] && [ -f "$GC/db/gitcafe.mv.db" ] && [ -f "$GC/repos/jar_repo.git/HEAD" ] && out_has restore1 "복원을 마쳤습니다")" "$(cat "$WORK/restore1.out")"
check "복원 후 준비 폴더가 남지 않음" "$(ls -d "$GC"/restore-tmp-* > /dev/null 2>&1 && echo 1 || echo 0)" "$(ls "$GC")"
grep -q "server.port=$PORT" "$GC/gitcafe.properties"
check "복원한 서버 설정" "$?" "$(cat "$GC/gitcafe.properties")"
start 3 && phase persisted
stop

echo "== 5. 데이터가 있을 때 복원"
befores=$(ls -d "$GC"/before-restore-* 2> /dev/null | wc -l)
db_sum=$(cksum < "$GC/db/gitcafe.mv.db")
printf 'no\n' | sh "$ROOT/target/gitcafe-restore.sh" "$NATIVE_WORK/out/b1.zip" > "$WORK/restore_no.out" 2>&1
code=$?
check "복원 확인을 거절하면 취소 (종료 코드 3), 데이터 그대로" "$([ "$code" == "3" ] && grep -q "계속하려면 yes" "$WORK/restore_no.out" && [ "$(ls -d "$GC"/before-restore-* 2> /dev/null | wc -l)" == "$befores" ] && [ "$(cksum < "$GC/db/gitcafe.mv.db")" == "$db_sum" ] && echo 0 || echo 1)" "$code $(cat "$WORK/restore_no.out")"
if command -v cmd > /dev/null 2>&1 && command -v cygpath > /dev/null 2>&1; then
  JAVA_HOME_WIN=""
  [ -n "$JAVA_HOME" ] && JAVA_HOME_WIN="$(cygpath -w "$JAVA_HOME")"
  JAVA_HOME="$JAVA_HOME_WIN" MSYS_NO_PATHCONV=1 cmd /c "$(cygpath -w "$ROOT/target/gitcafe-restore.bat")" \
    "$(cygpath -w "$WORK/out/b1.zip")" --yes > "$WORK/restore_bat.out" 2>&1
  code=$?
  before_dir=$(ls -d "$GC"/before-restore-* 2> /dev/null | sort | tail -1)
  check ".bat 으로 복원, 이전 데이터는 before-restore 폴더에 (DB, 저장소, 설정)" "$([ "$code" == "0" ] && [ -n "$before_dir" ] && [ -f "$before_dir/db/gitcafe.mv.db" ] && [ -d "$before_dir/repos/jar_repo.git" ] && [ -f "$before_dir/gitcafe.properties" ] && echo 0 || echo 1)" "$code $(cat "$WORK/restore_bat.out")"
  JAVA_HOME="$JAVA_HOME_WIN" MSYS_NO_PATHCONV=1 cmd /c "$(cygpath -w "$ROOT/target/gitcafe-backup.bat")" "$(cygpath -w "$WORK/out/b2.zip")" > "$WORK/backup_bat.out" 2>&1
  check ".bat 으로 백업" "$([ "$?" == "0" ] && [ -f "$WORK/out/b2.zip" ] && echo 0 || echo 1)" "$(cat "$WORK/backup_bat.out")"
else
  echo "(cmd 가 없어 .bat 검사를 건너뜁니다)"
fi
start 4
run_tool busy_restore gitcafe-restore.sh "$NATIVE_WORK/out/b1.zip" --yes
check "실행 중 복원 거부" "$([ "$(code_of busy_restore)" == "1" ] && out_has busy_restore "GitCafe 가 실행 중이라")" "$(cat "$WORK/busy_restore.out")"
stop

echo "== 6. 잘못된 백업 파일"
run_tool missing gitcafe-restore.sh "$NATIVE_WORK/out/none.zip" --yes
check "없는 파일" "$([ "$(code_of missing)" == "1" ] && out_has missing "백업 파일이 없습니다")" "$(cat "$WORK/missing.out")"
echo "plain text" > "$WORK/out/text.zip"
run_tool notzip gitcafe-restore.sh "$NATIVE_WORK/out/text.zip" --yes
check "zip 이 아닌 파일" "$([ "$(code_of notzip)" == "1" ] && out_has notzip "GitCafe 백업 파일이 아닙니다")" "$(cat "$WORK/notzip.out")"
"$PY" - "$WORK/out" <<'PYEOF'
import os, sys, zipfile
out = sys.argv[1]
manifest = 'format=1\ncreated.at=2026-01-01 00:00:00\n'
for name, extra, fmt in [('evil1.zip', '../evil.txt', manifest), ('evil2.zip', 'repos/ok_repo.git/../../evil.txt', manifest),
                         ('evil3.zip', 'logs/gitcafe.0.log', manifest), ('format.zip', None, 'format=99\n')]:
    with zipfile.ZipFile(os.path.join(out, name), 'w') as z:
        z.writestr('gitcafe-backup.properties', fmt)
        z.writestr('db/gitcafe.sql', 'SELECT 1;')
        if extra:
            z.writestr(extra, 'x')
PYEOF
for f in evil1 evil2 evil3; do
  run_tool "$f" gitcafe-restore.sh "$NATIVE_WORK/out/$f.zip" --yes
  check "허용되지 않는 항목 거부: $f" "$([ "$(code_of "$f")" == "1" ] && out_has "$f" "허용되지 않는 항목")" "$(cat "$WORK/$f.out")"
done
check "경로 조작 항목이 풀리지 않음" "$([ ! -e "$WORK/home/evil.txt" ] && [ ! -e "$GC/evil.txt" ] && [ ! -e "$WORK/evil.txt" ] && echo 0 || echo 1)" ""
run_tool format gitcafe-restore.sh "$NATIVE_WORK/out/format.zip" --yes
check "지원하지 않는 형식" "$([ "$(code_of format)" == "1" ] && out_has format "지원하지 않는 백업 형식")" "$(cat "$WORK/format.out")"
JAVA_OPTS="-Duser.home=$NATIVE_WORK/home -Dgitcafe.lang=en $ENC_OPTS" run_tool english gitcafe-restore.sh "$NATIVE_WORK/out/none.zip" --yes
check "영어 안내 (-Dgitcafe.lang=en)" "$([ "$(code_of english)" == "1" ] && out_has english "The backup file does not exist")" "$(cat "$WORK/english.out")"
run_tool usage gitcafe-restore.sh a b c
check "잘못된 사용법은 종료 코드 2" "$([ "$(code_of usage)" == "2" ] && out_has usage "사용법")" "$(cat "$WORK/usage.out")"

echo "== 7. 파일 위치"
created=$(ls -A "$WORK/home" | tr '\n' ' ')
check "홈 디렉토리에는 .gitcafe 만 생성" "$([ "$created" == ".gitcafe " ] && echo 0 || echo 1)" "$created"

echo "== 결과: 실패 $total_fails 건"
[ "$total_fails" == "0" ]
