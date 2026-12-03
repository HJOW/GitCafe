# GitCafe

[English](README.md) | **한국어**

GitCafe 는 순수 Java 로 만든, 웹 대시보드를 갖춘 설치형 Git 서버입니다.
내 PC 나 사내 네트워크에서 실행해 `git clone`, `pull`, `push` 를 위한 원격 저장소로 쓸 수 있습니다.
작은 개인용 GitHub 라고 생각하시면 됩니다.
인터넷 접속이 불가능한 망분리 환경에서 유용합니다.
    
실행 jar 파일 하나로 동작하며, Java 런타임만 있으면 됩니다.
시스템에 `git` 을 설치하거나, 서블릿 컨테이너나 별도의 DB 서버를 준비할 필요가 없습니다.

> **현재 상태: 계획한 기능을 모두 구현했습니다.**
> 초기설정, 로그인, 정보수정, 저장소 탐색과 권한 관리, HTTP 또는 HTTPS 를 통한 Git 사용, 커뮤니티 게시판, 관리 화면,
> 영어/한국어 화면, 실행·백업·복원 스크립트를 지원합니다.
> 계획과 진행 상황은 [PROGRESS.md](PROGRESS.md) 에 기록하고 있습니다.

## 기능

### Git 저장소
* HTTP 또는 HTTPS 로 clone, fetch, pull, push 를 할 수 있습니다. (Git Smart HTTP 프로토콜, JGit 라이브러리 사용)
* Git 인증에는 사용자 ID 와 개인 토큰을 쓰며, `credential.helper` 로 Git 에 전달합니다.
  토큰은 웹 로그인 비밀번호와 별개입니다.
* 저장소마다 접근 권한을 관리합니다. 소유자, **읽기 전용** 또는 **푸시 허용** 권한을 받은 사용자, 마스터 관리자가 접근할 수 있습니다.

### 웹 대시보드
* **영어와 한국어.** 브라우저의 언어 설정에 맞춰 화면 언어를 고릅니다. 상단 바의 언어 선택 상자로 바꿀 수 있고, 고른 언어는 브라우저에 저장됩니다.
  Git 클라이언트에 보내는 오류 문구도 Git 의 언어 설정(`LANGUAGE`, `LANG` 등)을 따릅니다.
* **밝은 화면과 어두운 화면.** 기본으로는 운영체제의 밝은/어두운 모드 설정을 따릅니다.
  상단 바의 언어 선택 상자 오른쪽 버튼으로 바꿀 수 있고, 고른 것은 브라우저에 저장됩니다.
  운영체제 설정과 같은 쪽으로 다시 바꾸면 그때부터 다시 운영체제 설정을 따릅니다. 밝은 화면은 따뜻한 카페 분위기(크라프트지 바탕, 크림색 카드,
  에스프레소색 버튼)이고, 어두운 화면은 기술적인 분위기(얇은 선으로 나눈 그래파이트 패널, 주 버튼과 현재 선택만 호박색)입니다.
* **자동 초기설정.** 처음 실행한 뒤 브라우저로 접속하면 초기설정 화면이 나오고, 여기서 마스터 관리자 계정을 만듭니다.
* **로그인 보호.** 5분 안에 비밀번호를 5번 틀리면 5분 동안 로그인이 차단됩니다. 사용자 ID 기준과 접속자 IP 기준이 모두 적용됩니다.
  두 값은 관리자가 바꿀 수 있습니다.
* **저장소 페이지.** 기본 브랜치의 파일과 폴더 목록, 파일 내용, 최상위 `README.md`(GFM 표 포함), clone 주소를 보여줍니다.
* **라이선스 보기.** 하단의 **License** 버튼을 누르면 GitCafe 와 함께 배포되는 라이브러리의 라이선스가 열립니다.
* **저장소 설정.** 소유자는 사용자를 추가하고, 권한(읽기 전용 / 푸시 허용)을 바꾸거나 철회하고, 저장소를 삭제할 수 있습니다.
* **커뮤니티 게시판.** 공지사항과 자유 게시판이 기본으로 만들어집니다. (게시판 이름은 데이터이므로 화면 언어와 상관없이
  처음 이름 그대로 보이며, 관리 > 게시판 관리에서 바꿀 수 있습니다) 게시글은 Markdown 으로 작성하며 HTML 태그는 실행되지 않습니다.
  글은 작성자 본인과 마스터 관리자가 고치거나 지울 수 있습니다. 가장 최근 공지사항은 로그인 직후 첫 화면에 나타납니다.
* **정보수정.** 닉네임, 이메일, 비밀번호를 바꿉니다. Git 토큰을 발급하거나 재발급하고,
  내 계정 정보가 채워진 `git config` 명령을 복사할 수 있습니다. Git 설정을 모든 저장소(전역)에 등록할지,
  저장소 하나에만 등록할지 탭으로 고릅니다.

### 관리 (마스터 관리자 전용)
사용자 관리, 저장소 관리, 게시판 관리 화면은 목록만 보여 줍니다. 목록 위의 생성 버튼을 누르면 생성 폼이 레이어 팝업으로 열리고,
목록에서 항목을 누르면 그 항목을 고치는 레이어 팝업이 열립니다. (저장소 관리의 생성 버튼은 저장소 생성 화면으로 이동합니다)

* **사용자 관리:** 생성, 수정, 비밀번호 변경(Git 토큰도 함께 무효화할 수 있음), 토큰 무효화, 잠금/해제, 삭제. 회원가입 기능은 없습니다.
  마스터 관리자 본인의 비밀번호는 현재 비밀번호를 확인하는 정보수정 화면에서 바꿉니다.
* **저장소 관리:** 서버의 모든 저장소 조회, 삭제, 소유자 변경, 사용자 권한 부여.
* **게시판 관리:** 게시판 신설과 삭제, 이름과 메뉴 순서 변경, 관리자만 글을 등록하도록 하는 설정. 공지사항 게시판은 삭제할 수 없습니다.
* **기본 설정:** 로그인 차단 기준, 세션 만료 시간, 로그 보관 기간(바로 적용), 서버 포트와 바인딩 주소(재시작 후 적용),
  현재 HTTPS 사용 여부와 인증서 상태를 확인할 수 있습니다.
* **로그 조회:** DB 에 기록된 인증, Git 접근, 관리 작업, 오류 로그를 유형, 기간, 키워드로 찾아봅니다.
  로그 문구는 화면 언어와 상관없이 한국어로 기록됩니다.

## 설계 원칙

* **순수 Java.** Git 처리는 [JGit](https://www.eclipse.org/jgit/) 으로 합니다. 서버는 시스템의 `git` 을 호출하지 않습니다.
* **Java 8 이상.** 소스는 Java 8 문법으로 작성하며, Java 8 과 Java 25 에서 테스트합니다.
* **최소한의 의존성.** 스프링과 서블릿 컨테이너를 쓰지 않습니다. HTTP 서버는 `java.net.ServerSocket` 위에 직접 구현했습니다.
  사용하는 라이브러리는 H2, JGit, commonmark-java, SLF4J 뿐이며, 모두 제약이 적은 오픈소스 라이선스입니다.
* **데이터 폴더 하나.** DB, 설정, 저장소, 로그 파일을 모두 사용자 홈 폴더의 `.gitcafe` 에 보관합니다.
  GitCafe 를 종료한 뒤 이 폴더를 지우면 모든 설정과 데이터가 초기화됩니다.

## 요구 사항

* 실행: Java 8 이상
* 빌드: JDK 8 이상, Apache Maven 3
* 사용: Git 클라이언트

## 빌드와 실행

```
mvn package
java -jar target/gitcafe.jar
```

그다음 브라우저로 `http://localhost:9905/` 에 접속합니다.

기본값으로 모든 네트워크 인터페이스(`0.0.0.0`)의 `9905` 포트를 사용합니다.
바꾸려면 관리 > 기본 설정 화면에서 저장하거나, GitCafe 를 종료하고 `~/.gitcafe/gitcafe.properties` 의 `server.port`, `server.bind` 값을 고칩니다.
어느 쪽이든 GitCafe 를 다시 시작해야 적용됩니다. 이 파일은 처음 실행할 때 기본값으로 만들어집니다.

`mvn package` 는 jar 옆에 `run.sh` 와 `run.bat` 을 복사합니다. 두 스크립트는 기동 옵션을 전달하며,
백업·복원 스크립트와 같은 `JAVA_HOME`, `JAVA_OPTS`, `GITCAFE_JAR` 환경 변수를 사용합니다.

```text
sh target/run.sh -p 9901
target\run.bat -p 9901
java -jar target/gitcafe.jar --port=9901
```

`-p 포트`, `--port 포트`, `--port=포트` 로 1~65535 사이의 포트를 지정합니다. 마스터 계정을 만들기 전에는
포트를 성공적으로 연 뒤 그 값을 저장합니다. 초기설정 후에 지정하면 그 실행에만 적용됩니다.
`-h` 와 `--help` 는 사용법을 표시합니다. 매개변수가 잘못되면 종료 코드 2를 반환합니다.

### HTTPS

HTTPS 를 사용하려면 `~/.gitcafe/gitcafe.properties` 에 아래 두 방식 중 하나를 설정합니다. 경로는 절대 경로나
`~/.gitcafe` 기준 상대 경로를 씁니다. Windows 경로는 슬래시(`/`)로 구분하세요.

**PKCS12 또는 JKS 키 저장소**

```properties
server.ssl.keystore=ssl/gitcafe.p12
server.ssl.keystore.password=change-this-password
# 선택 항목. 기본값은 .jks 이면 JKS, 그 밖에는 PKCS12.
# server.ssl.keystore.type=PKCS12
# 선택 항목. 기본값은 첫 개인키 항목.
# server.ssl.key.alias=gitcafe
# 선택 항목. 기본값은 키 저장소 비밀번호.
# server.ssl.key.password=change-this-password
```

**PEM 인증서와 개인키**

```properties
server.ssl.certificate=ssl/cert.pem
server.ssl.certificate.key=ssl/privkey.pem
# 중간 인증서 파일은 선택 항목. 서버 인증서 뒤에 발급 순서대로 붙여 쓸 수도 있습니다.
# server.ssl.certificate.chain=ssl/chain.pem
```

PEM 개인키는 암호화하지 않은 PKCS#8, RSA PKCS#1 또는 EC SEC1 형식을 지원합니다. 설정이나 인증서를 바꾸면 재시작하세요.
지정한 포트에서 TLS 1.2 이상으로 접속할 수 있습니다. 인증서 설정이 잘못되면 기동을 중단하고 종료 코드 1을 반환합니다.
인증서가 만료되었거나 아직 유효 기간 전이면 경고를 출력합니다. 자체 서명 인증서는 관리자에게 공개 PEM 파일을 받으세요.
정보수정 화면에서 이 서버에 적용할 Git `sslCAInfo` 명령을 확인할 수 있습니다. 브라우저에서도 인증서를 신뢰하도록 설정해야 경고 없이 접속할 수 있습니다.

## 처음 사용하기

1. GitCafe 를 실행하고 브라우저로 접속하면 초기설정 화면이 나옵니다. 마스터 관리자의 ID 와 비밀번호를 정합니다.
   (비밀번호는 모든 계정에서 6자 이상 128자 이하이며 조합 규칙은 없습니다)
2. 마스터 관리자로 로그인해 **관리 > 사용자 관리** 에서 사용자 계정을 만듭니다. (회원가입 기능은 없습니다)
3. 각 사용자는 **저장소 생성** 메뉴에서 저장소를 만들고, 저장소 설정에서 다른 사용자에게 읽기 전용 또는 푸시 허용 권한을 줍니다.
4. 각 사용자는 **정보수정** 화면에서 Git 토큰을 발급받고, 화면에 나온 명령으로 Git 을 설정합니다. (아래 "GitCafe 에서 Git 사용하기")
5. 공지는 **커뮤니티 > 공지사항** 에 씁니다. 가장 최근 공지가 로그인 직후 첫 화면에 나옵니다.

화면 언어는 브라우저 설정을 따릅니다. 오른쪽 위의 언어 선택 상자에서 English 를 고르면 영어 화면으로 바뀝니다.

## 보안 참고 사항

* TLS 항목을 설정하지 않으면 일반 HTTP 를 사용하며 웹 및 Git 인증 정보가 암호화 없이 전송됩니다.
  신뢰할 수 없는 네트워크에서 접속할 때는 HTTPS 를 설정하세요.
* 웹 로그인 비밀번호는 PBKDF2 로 해시해서 저장합니다. **Git 토큰은 정보수정 화면에서 다시 볼 수 있도록 DB 에 평문으로 저장**하므로
  데이터 폴더(`~/.gitcafe`)와 백업 파일은 다른 사람이 읽지 못하게 보관하세요.
  사용자 컴퓨터에서도 Git 이 토큰을 평문으로 저장합니다. 정보수정 화면에서 고른 탭에 따라 `~/.gitconfig` 또는 저장소의 `.git/config` 에 들어갑니다.
* 모든 변경 요청은 CSRF 토큰으로 확인하고, 화면에는 GitCafe 의 스크립트와 스타일만 쓰도록 Content-Security-Policy 를 보냅니다.
  예외로 웹 글꼴(Nanum Gothic, Nanum Gothic Coding, Noto Sans 계열)은 Google Fonts(`fonts.googleapis.com`, `fonts.gstatic.com`)에서 받습니다.
  그래서 브라우저가 화면을 열 때 Google 서버에 접속합니다. 인터넷에 연결되지 않은 환경에서는 PC 에 설치된 글꼴로 표시되며 기능에는 영향이 없습니다.
* 키 저장소 비밀번호는 `gitcafe.properties` 에 평문으로 보관되고 백업에도 포함됩니다. 설정 파일, 백업과 개인키에 대한 접근을 제한하세요.

## 데이터 디렉토리

| 경로 | 내용 |
|---|---|
| `~/.gitcafe/gitcafe.properties` | 서버 기동 설정 (포트, 바인딩 주소, 선택 HTTPS 설정) |
| `~/.gitcafe/ssl/` | HTTPS 인증서와 키를 두기 위한 권장 위치 |
| `~/.gitcafe/db/` | H2 DB 파일 |
| `~/.gitcafe/repos/{고유ID}.git` | bare Git 저장소 |
| `~/.gitcafe/logs/` | 로그 파일 (5MB 마다 교체, 최대 5개 보관) |
| `~/.gitcafe/jgit.config` | JGit 내부 설정 (파일 시스템 측정값 등) |
| `~/.gitcafe/trash/` | 삭제 중인 저장소를 잠시 옮겨 두는 곳 (시작할 때 비움) |
| `~/.gitcafe/before-restore-{일시}/` | 복원하기 전의 데이터 (복원할 때만 생김. 확인한 뒤 지워도 됨) |

`~` 는 사용자 홈 폴더입니다. Windows 에서는 `%USERPROFILE%` 이며, 예를 들어 `C:\Users\사용자명\.gitcafe` 입니다.

## 백업과 복원

`mvn package` 를 실행하면 `target/` 에 `gitcafe.jar` 와 함께 백업/복원 스크립트가 만들어집니다. **GitCafe 를 종료한 뒤** 실행합니다.

| 스크립트 | 하는 일 |
|---|---|
| `gitcafe-backup.sh`, `gitcafe-backup.bat` | DB, 모든 저장소, `gitcafe.properties` 를 zip 파일 하나로 백업합니다. |
| `gitcafe-restore.sh`, `gitcafe-restore.bat` | 백업 파일로 데이터를 되돌립니다. 지금 데이터는 `~/.gitcafe/before-restore-{일시}/` 로 옮겨 둡니다. |

```
sh target/gitcafe-backup.sh                     # 저장할 경로를 물어봅니다
sh target/gitcafe-backup.sh /backup/gitcafe.zip
target\gitcafe-restore.bat D:\backup\gitcafe.zip
```

* 경로를 주지 않으면 물어봅니다. `--yes` 를 붙이면 덮어쓰기와 복원 확인을 건너뜁니다.
* 스크립트는 같은 폴더의 `gitcafe.jar` 를 씁니다. jar 위치는 `GITCAFE_JAR`, java 는 `JAVA_HOME`,
  데이터 경로는 `JAVA_OPTS=-Duser.home=...` 로 바꿀 수 있습니다.
* 파일 로그(`logs/`)는 백업하지 않습니다. DB 에 기록된 로그는 포함됩니다.
* HTTPS 인증서, 개인키와 키 저장소 파일은 백업에서 제외합니다. 복원된 `gitcafe.properties` 에는 경로와 비밀번호가
  남으므로, HTTPS 로 다시 기동하기 전에 해당 파일을 설정된 위치에 별도로 복사하세요.
* 안내 문구는 OS 언어가 한국어이면 한국어, 그 밖에는 영어로 나옵니다. (`JAVA_OPTS=-Dgitcafe.lang=ko` 또는 `en` 으로 바꿀 수 있음)
* 종료 코드: 0 성공, 1 실패, 2 사용법 오류, 3 취소.

## GitCafe 에서 Git 사용하기

정보수정 화면에서 Git 토큰을 발급받고 사용하는 셸에 맞는 명령을 복사합니다. clone 주소는 저장소 화면에서 확인할 수 있습니다.
`{서버}` 는 `https://gitcafe.example.org:9901` 처럼 GitCafe 에 접속하는 주소입니다.
정보수정 화면의 Git 설정 방법에는 탭이 두 개 있습니다. Git 이 사용자 ID 와 토큰을 어디에 저장할지 고릅니다.

* **모든 저장소에 등록**: 사용자 전역 설정(`~/.gitconfig`)에 저장합니다. 한 번만 실행하면 그 컴퓨터의 모든 GitCafe 저장소에 적용됩니다.
* **저장소 하나에만 등록**: 저장소의 설정 파일(`.git/config`)에만 저장하고 전역 설정은 바꾸지 않습니다.
  컴퓨터를 다른 사람과 함께 쓰거나 저장소마다 다른 계정을 쓸 때 알맞습니다.

### 모든 저장소에 등록

```bash
git config --global user.name '{닉네임}'
git config --global user.email '{이메일}'
git config --global --unset-all 'credential.{서버}.helper'
git config --global --add 'credential.{서버}.helper' ""
git config --global --add 'credential.{서버}.helper' '!f() { echo username={사용자ID}; echo password={토큰}; }; f'
git clone '{서버}/git/{저장소고유ID}.git'
```

* `--unset-all` 줄은 전에 등록한 helper 를 지웁니다. (토큰을 재발급한 뒤 다시 실행할 때 필요합니다)
  처음 실행할 때는 지울 항목이 없어 오류 코드가 나오지만 무시해도 됩니다.
* 빈 helper 는 Windows 의 Git Credential Manager 같은 다른 helper 가 GitCafe 주소에 끼어들지 않게 합니다.
* 마지막 helper 줄은 GitCafe 주소에 대해서만 사용자 ID 와 토큰을 Git 에 알려줍니다.
* 위 명령은 Bash 용입니다. 정보수정 화면에는 PowerShell, `cmd` 용 명령도 나타납니다.
  PowerShell 용 명령은 셸의 인자 전달 방식에 맞춰 빈 helper 인자를 전달합니다.

다른 방법으로, `git config --global credential.helper store` 를 실행한 뒤
처음 clone 할 때 Git 이 묻는 사용자 ID 와 토큰을 직접 입력해도 됩니다.

### 저장소 하나에만 등록

새로 clone 할 때는 `git clone` 명령에 `-c` 로 설정을 함께 줍니다. Git 은 이 값을 새 저장소의 `.git/config` 에 기록한 뒤
내용을 받으므로 clone 할 때부터 이 설정을 씁니다.

```bash
git clone \
  -c 'user.name={닉네임}' \
  -c 'user.email={이메일}' \
  -c 'credential.{서버}.helper=' \
  -c 'credential.{서버}.helper=!f() { echo username={사용자ID}; echo password={토큰}; }; f' \
  '{서버}/git/{저장소고유ID}.git'
```

이미 clone 한 저장소에는 저장소 폴더 안에서 다음 명령을 실행합니다.

```bash
git config user.name '{닉네임}'
git config user.email '{이메일}'
git config --unset-all 'credential.{서버}.helper'
git config --add 'credential.{서버}.helper' ""
git config --add 'credential.{서버}.helper' '!f() { echo username={사용자ID}; echo password={토큰}; }; f'
```

* 빈 helper(`helper=`)는 전역 방식과 같이 다른 인증 도구가 GitCafe 주소에 끼어들지 않게 합니다.
  `git clone` 명령에서는 인자 하나로 넘기므로 PowerShell 에서도 따로 처리할 필요가 없습니다.
* 토큰은 각 저장소의 `.git/config` 에 평문으로 저장됩니다. 저장소 폴더를 압축하거나 복사해 다른 사람에게 주면 토큰도 함께 전달됩니다.
* 토큰을 재발급했다면 이 방식으로 등록한 저장소마다 폴더 안에서 두 번째 명령을 다시 실행합니다.
* 정보수정 화면에는 PowerShell(줄 이음 `` ` ``), `cmd`(줄 이음 `^`) 용 명령도 나타납니다.

## 개발자용: 검사 실행

JUnit 같은 테스트 라이브러리 없이, 스크립트로 실제 서버를 띄워 검사합니다. Git Bash 에서 프로젝트 루트 기준으로 실행합니다.
bash, curl, python 3, git 이 필요합니다.

```
mvn package
bash src/test/scripts/run-integration-tests.sh   # 설정, DB, 로그, HTTP 서버
bash src/test/scripts/run-web-tests.sh           # 웹 화면과 Git 전송 (단위 검사 포함)
bash src/test/scripts/run-jar-test.sh            # java -jar 실행, 재기동, .gitcafe 삭제 후 초기화
bash src/test/scripts/run-backup-test.sh         # 백업/복원 스크립트
python -B src/test/scripts/startup_test.py      # 기동 옵션, HTTPS, TLS Git 전송 (keytool 및 OpenSSL 필요)
```

각 스크립트의 첫 인자로 java 실행 파일을 주면 그 런타임으로 검사합니다. 자세한 내용은 [PROGRESS.md](PROGRESS.md) 의 6.2 절에 있습니다.

## 사용한 라이브러리

| 라이브러리 | 버전 | 라이선스 |
|---|---|---|
| [H2 Database Engine](https://h2database.com/) | 2.2.224 | MPL 2.0 / EPL 1.0 |
| [Eclipse JGit](https://www.eclipse.org/jgit/) | 5.13.5 | EDL 1.0 (BSD-3-Clause) |
| [JavaEWAH](https://github.com/lemire/javaewah) (JGit 이 사용) | 1.1.13 | Apache 2.0 |
| [commonmark-java](https://github.com/commonmark/commonmark-java) | 0.21.0 | BSD 2-Clause |
| [commonmark GFM 표](https://central.sonatype.com/artifact/org.commonmark/commonmark-ext-gfm-tables/0.21.0) | 0.21.0 | BSD 2-Clause |
| [SLF4J](https://www.slf4j.org/) | 1.7.36 | MIT |

모든 라이브러리는 Java 8 에서 동작하는 버전으로 고정했습니다.

## Maven

이 프로젝트는 Maven Central 에 배포되었습니다.

```xml
<dependency>
    <groupId>org.duckdns.hjow</groupId>
    <artifactId>gitcafe</artifactId>
    <version>0.1.0</version>
</dependency>
```

## 프로젝트 문서

* [AGENTS.md](AGENTS.md): 요구사항
* [PROGRESS.md](PROGRESS.md): 설계 결정사항, 진행 상황, 인수인계 사항

## 라이선스

GitCafe 는 [Apache License 2.0](LICENSE) 을 따릅니다.

GitCafe 에 포함된 서드파티 라이브러리에는 각 라이브러리의 라이선스가 적용됩니다.
[LICENSE](LICENSE) 의 "THIRD-PARTY COMPONENTS" 항목, [NOTICE](NOTICE), [licenses](licenses) 디렉토리를 참고하세요.
