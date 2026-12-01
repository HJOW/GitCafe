GitCafe 작업 계획 및 진행 상황
-------------------------------------------------------------

# 0. 이 문서에 대하여

* 이 문서는 GitCafe 의 개발 계획, 결정사항, 진행 상황, 인수인계 사항을 기록한다.
* 요구사항의 원본은 AGENTS.md 이다. 이 문서의 결정사항은 AGENTS.md 에 없거나 모호한 부분을 보충한다.
  AGENTS.md 와 이 문서가 충돌하면 AGENTS.md 를 우선하고, 충돌 사실을 "6. 임시 인수인계 사항" 에 적는다.
  단, Git 인증 방식은 AGENTS.md 118행이 이 문서를 따르도록 지정했다. (1.5 절)
* 작업 전 AGENTS.md 와 이 문서를 읽는다.
  작업 후 "5. 진행 상황" 에서 완료한 항목을 `[x]` 로 표시하고, "6. 임시 인수인계 사항" 을 갱신한다.
* 결정사항의 등급
  * **확정**: 사용자가 직접 결정했거나 AGENTS.md 가 이 문서에 맡긴 사항. 사용자 동의 없이 바꾸지 않는다.
  * **잠정**: Claude 가 제안했고 사용자가 아직 반대하지 않은 사항. 이 내용대로 진행하되, 사용자가 다르게 정하면 바꾼다.
  * **미결정**: 구현 전에 사용자 확인이 필요한 사항.

-------------------------------------------------------------

# 1. 확정 결정사항

## 1.1 기술 방향
* Git 프로토콜과 저장소 처리는 **순수 Java** 로 구현한다. 서버의 시스템 git 설치에 의존하지 않는다.
* 구현량을 줄이기 위해 Java 라이브러리를 사용해도 된다. 다만 의존성은 최소화한다.
  * **스프링은 사용하지 않는다.**
  * **상용(커머셜), GPL, AGPL 라이선스 라이브러리는 사용하지 않는다.**
* 소스는 Java 8 문법으로 작성한다. **Java 8 이상의 모든 런타임에서 구동**되어야 하므로
  사용하는 라이브러리도 모두 Java 8 을 지원하는 버전이어야 한다. (2.1 절의 검증 결과 참고)
* **HTTP 서버는 `java.net.ServerSocket` 위에 직접 구현**한다. 서블릿 컨테이너(Jetty 등)는 쓰지 않는다. (세부 범위는 2.2 절)
* `com.sun` 으로 시작하는 패키지는 사용하지 않는다. (`com.sun.net.httpserver` 포함)
* **디렉토리 구조는 Maven 표준을 따른다.**
  | 디렉토리 | 내용 |
  |---|---|
  | `src/main/java` | Java 소스 |
  | `src/main/resources` | 리소스 (HTML 조각, CSS, JS 등) |
  | `src/test/java` | 테스트 코드 (Java) |
  | `src/test/scripts` | 테스트 실행 스크립트 (bash, python) |
  * 사용자는 테스트 코드 위치를 `src/main/test/` 라고 말했지만, "Maven 규칙대로" 라는 요청 취지에 맞춰 Maven 표준인 `src/test/java` 에 두었다.
    (`src/main/` 아래는 배포물에 들어가는 영역이라 Maven 이 테스트 코드로 취급하지 않는다.) 사용자가 다르게 정하면 옮긴다.

## 1.2 계정 / 권한
* 관리자는 **마스터 관리자 단 1명**이다. 일반 사용자를 관리자로 승격하는 기능은 없다.
* 관리 > 사용자 관리에서 사용자 생성, 수정(비밀번호 포함), 토큰 무효화, **잠금/해제, 삭제**를 할 수 있다.
* **Git 토큰은 비밀번호와 별개로 관리**한다.
  * 토큰은 사용자가 직접 발급받는다. **랜덤 발급만 가능**하고 값을 직접 입력할 수 없다.
  * 토큰은 **DB 에 평문으로 저장**하고, 사용자는 정보수정 화면에서 언제든 자기 토큰을 **조회**할 수 있다.
  * 관리자는 사용자의 토큰을 무효화(삭제)할 수 있다. 무효화된 사용자는 다시 발급받아야 한다.

## 1.3 화면 / 기능
* 로그인 직후 보이는 공지사항 문구는 **공지사항 게시판의 최상위 게시글 내용**이다. 게시글이 없으면 빈 공간으로 둔다.
* 저장소 **이름은 중복될 수 있다.** 저장소 2레벨 메뉴는 `소유자닉네임/저장소이름` 형태로 표시한다.
* 저장소 페이지는 **기본 브랜치(HEAD)만** 보여준다. 브랜치 선택 기능은 없다.
* 관리 메뉴의 2레벨: 사용자 관리, 저장소 관리, 게시판 관리, 기본 설정, 로그 조회
  * 게시판 관리와 기본 설정의 세부 사항은 AGENTS.md 에 없는 부분을 Claude 가 구상한다. (2.4, 2.5 절)
* 저장소 페이지의 README.md 는 HTML 로 렌더링해서 보여준다.

## 1.4 로그
* 로그는 **유형별로 DB 에 저장**하고, 로그 조회 화면은 **DB 에서만** 조회한다.
* 오류가 나면 DB 에 로그 기록을 시도한다. 기록에 실패해도 다시 시도하지 않는다.
* 조회 대상 유형: 인증, Git 접근, 관리 작업, 오류 등 전부 (2.5 절의 유형 표 참고)

## 1.5 Git 인증 방식 (AGENTS.md 118행이 이 절을 따르도록 지정함)

git 클라이언트의 `credential.helper` 기능으로 인증 정보를 넘기고, 서버는 HTTP Basic 인증으로 검증한다.

### 서버 측
* `/git/...` 로 오는 모든 요청은 HTTP Basic 인증을 요구한다.
  * **username = 사용자 ID**, **password = 토큰**
  * 웹 로그인 비밀번호로는 git 인증을 할 수 없다.
* 응답 규칙
  | 상황 | 응답 |
  |---|---|
  | 인증 헤더 없음 | `401` + `WWW-Authenticate: Basic realm="GitCafe"` |
  | ID 없음, 토큰 불일치, 토큰 미발급/무효화, 잠긴 사용자 | `401` (위와 같음) |
  | 인증 성공, 저장소 권한 없음 | `403` |
  | 저장소 없음 | `404` |
* 토큰 형식: `SecureRandom` 32바이트를 16진수 소문자 64자로 표현한다.
  셸 특수문자가 없어서 명령어에 그대로 붙여 넣어도 안전하다.
* git 인증 실패는 AUTH 로그에 남긴다. 토큰이 충분히 길어 무차별 대입이 의미가 없으므로
  웹 로그인 실패 차단 횟수에는 포함하지 않는다.
* `user.name`, `user.email` 은 커밋 작성자 정보일 뿐이며, 서버는 이 값으로 인증하지 않는다.

### 클라이언트 측 (정보수정 화면에 안내)
정보수정 화면에는 **로그인한 사용자의 닉네임, 이메일, ID, 토큰, 서버 주소가 채워진 명령**을 복사할 수 있게 보여준다.
`{서버}` 는 요청의 Host 헤더와 실제 연결 방식으로 만든 `http://호스트:포트` 또는 `https://호스트:포트` 이다.
```
git config --global user.name "{닉네임}"
git config --global user.email "{이메일}"
git config --global --unset-all credential.{서버}.helper
git config --global --add credential.{서버}.helper ""
git config --global --add credential.{서버}.helper '!f() { echo username={ID}; echo password={토큰}; }; f'
git clone {서버}/git/{고유ID}.git
```
* 3번째 줄: 이전에 등록한 GitCafe 용 helper 를 지운다. (토큰을 재발급한 뒤 다시 실행해도 항목이 쌓이지 않게 함)
  처음 실행할 때는 지울 항목이 없어 오류 코드가 나오지만 무시해도 된다.
* 4번째 줄: 빈 값은 앞에서 등록된 helper 목록을 비운다. Git for Windows 의 기본 helper(`manager`)가
  GitCafe 서버 주소에 끼어들지 않게 하기 위한 것이다.
* 5번째 줄: GitCafe 서버 주소에만 적용되는 helper 를 등록한다. git 은 `get` 요청일 때만 helper 출력을 읽으므로
  단순히 ID 와 토큰을 출력해도 된다.
* 작은따옴표 형식은 bash 와 PowerShell 에서 쓴다. cmd 용으로는 큰따옴표 버전도 함께 보여준다.
* 대안으로 `git config --global credential.helper store` 를 쓰고 처음 clone 할 때 ID 와 토큰을 직접 입력하는 방법도 함께 안내한다.
* **단계 4 에서 셸별로 실제 실행해 확인한 결과** (2026-11-30, git 2.47.1, Windows PowerShell 5.1)
  * bash, cmd 는 위 명령 그대로 동작한다.
  * **Windows PowerShell 5.1 은 빈 문자열 인자(`""`)를 git 에 넘기지 않아** 4번째 줄이 "wrong number of arguments" (종료 코드 129) 로 실패한다.
    단계 4 에서는 중지 구문을 써서 `git --% config --global --add credential.{서버}.helper ""` 로 처리했다.
  * 정보수정 화면은 bash / PowerShell / cmd 세 벌을 보여준다. 값과 설정 키는 셸에 맞는 따옴표(bash, PowerShell 은 작은따옴표, cmd 는 큰따옴표)로 감싼다.
  * 시스템 설정에 `credential.helper=manager` 가 있는 상태에서 세 셸 모두 명령을 두 번 실행한 뒤 `git credential fill` 이 GitCafe 의 ID 와 토큰을 돌려주는 것을 확인했다.
* **단계 6 의 PowerShell 안내**: PowerShell 7.6 의 기본 Windows 모드에서는 위 중지 구문이 빈 값 대신 따옴표 두 글자를 등록했다.
  정보수정 화면은 `$PSNativeCommandArgumentPassing` 값이 `Standard` 또는 `Windows` 이면 빈 문자열 `''` 을 직접 전달하고,
  Windows PowerShell 5.1 등 기존 방식에서는 `--%` 를 쓴다. 실제 clone / push 검증 결과는 6.1 절에 있다.

## 1.6 추가 요구사항 (2026-11-30 사용자 요청, 단계 9 마무리 전에 구현)
* **웹 UI 는 영어와 한국어를 모두 지원한다.**
  * 언어는 사용자 계정 설정이 아니라 **브라우저의 언어 설정을 탐지**해 정한다.
  * 상단 네비게이션 바 안의 **콤보박스로 언어를 바꿀 수 있고**, 바꾸면 **localStorage 에 저장**한다.
* **저장소 전체 백업/복원 기능**을 만든다. 웹 UI 가 아니라 **별도의 sh, bat 스크립트**로 실행하며, 저장하거나 불러올 파일 경로를 입력받는다.
* **런타임 검사 기준 변경**: "Java 21 런타임 구동 테스트" 는 **작업하는 PC 에 있는 최신 Java** 로 한다. (이 PC 는 Java 25. Java 21 이 설치되어 있지 않음)

## 1.7 기동 매개변수와 HTTPS 요구사항 (2026-11-30 사용자 요청, 단계 10)
* **기동 매개변수로 기본 포트 지정**: 초기설정이 아예 안 되어 있을 때 `java -jar target/gitcafe.jar -p 9901` 처럼 매개변수로 기본 포트를 정할 수 있어야 한다.
* **SSL(HTTPS) 선택 적용**: `gitcafe.properties` 에 SSL 인증서 경로(필요한 파일 모두)를 **선택적으로** 넣을 수 있게 하고, 인증서를 쓸 수 있으면 SSL 을 적용한다.
* **사용자 결정 (2026-11-30)**
  1. 초기설정 **뒤에** `-p` 를 주면 저장된 포트보다 **매개변수가 우선**한다. 단 **설정 파일에 저장하지 않고 그 실행에만** 쓴다.
     (초기설정 전에는 2.15 절대로 그 포트를 기본 포트로 저장한다)
  2. 인증서를 설정했지만 쓸 수 없으면 **기동하지 않고, 문제를 콘솔에 출력**한다.
  3. HTTP 포트를 함께 열어 HTTPS 로 보내는(redirect) 기능은 **만들지 않는다.**
  4. 인증서 파일은 **백업에 넣지 않는다.**
* 설계안은 2.15 절, 작업 목록은 5 절의 단계 10 에 있다.

## 1.8 실행 스크립트와 대시보드 바닥글 (2026-11-30 사용자 요청, 단계 11)
* 실행 jar 와 함께 `run.sh`, `run.bat` 을 배포한다. 기동 매개변수는 jar 로 전달한다.
* 웹 대시보드 하단 왼쪽에 `Copyright 2026 HJOW`, 오른쪽에 `License` 버튼을 둔다.
  버튼을 누르면 GitCafe 와 배포 라이브러리의 라이선스를 선택해 읽을 수 있는 레이어 팝업을 열어 준다.

## 1.9 기본 포트와 관리 화면 레이어 팝업 (2026-12-01 사용자 요청, 단계 12)
* **기본 포트를 8080 에서 9905 로 바꾼다.** 기동 매개변수(`-p`)도 없고 초기설정도 하지 않아 저장된 포트가 없을 때 쓰는 값이다.
* **관리 메뉴의 목록 관리 화면(사용자 관리, 저장소 관리, 게시판 관리)**
  * 목록 화면 안에 생성 폼을 두지 않는다. 생성 버튼을 두고, 누르면 **레이어 팝업**으로 생성 폼을 연다.
  * 목록 화면에서 바로 고치지 못하게 한다. 목록에서 항목을 누르면 레이어 팝업이 뜨고, 그 안에서 고친다.
  * **저장소 관리의 생성 버튼은 기존 저장소 생성 화면(`/repo/new`)으로 가는 링크만 둔다.** (사용자 결정. 팝업을 만들지 않으며, 만든 저장소의 소유자는 마스터가 된다)
* 설계는 2.17 절, 작업 목록은 5 절의 단계 12 에 있다.

-------------------------------------------------------------

# 2. 잠정 결정사항 (Claude 제안, 이의 없으면 이대로 진행)

## 2.1 라이브러리 구성 (2026-11-30 검증 완료)
Maven Central 에서 jar 를 받아 모든 class 파일의 버전을 검사했다. (class major 52 = Java 8, 55 = Java 11)

| 용도 | 좌표 | 사용 버전 | 라이선스 | 검증 결과 |
|---|---|---|---|---|
| DB | `com.h2database:h2` | **2.2.224** | MPL 2.0 / EPL 1.0 (이중) | major 52. 2.3.x 이상은 major 55 (Java 11 필요) |
| Git | `org.eclipse.jgit:org.eclipse.jgit` | **5.13.5.202508271544-r** | EDL 1.0 (BSD-3-Clause) | major 52. 6.x 이상은 Java 11 필요 |
| Git (JGit 전이 의존성) | `com.googlecode.javaewah:JavaEWAH` | 1.1.13 | Apache 2.0 | major 52 |
| 로깅 API (JGit 전이 의존성) | `org.slf4j:slf4j-api` | **1.7.36** 으로 고정 | MIT | major 49. JGit 기본값은 1.7.30 |
| 로깅 연결 | `org.slf4j:slf4j-jdk14` | **1.7.36** | MIT | major 49. slf4j 로그를 `java.util.logging` 으로 보냄 |
| Markdown | `org.commonmark:commonmark` | **0.21.0** | BSD-2-Clause | major 51. 0.22.0 이상은 major 55 |
| README GFM 표 | `org.commonmark:commonmark-ext-gfm-tables` | **0.21.0** | BSD-2-Clause | major 51. 본체와 동일한 라이선스 원문 |

* 위에 없는 라이브러리를 추가하려면 먼저 사용자 승인을 받고, Java 8 지원 여부와 라이선스를 같은 방식으로 확인한다.
* slf4j 는 2.x 를 쓰지 않는다. (JGit 5.13 은 1.7 계열 API 기준)
* 배포 형태: `java -jar gitcafe.jar` 로 실행되는 **단일 실행 jar** (maven-shade-plugin 사용 예정)
* 빌드: pom.xml 의 컴파일러 설정을 `<release>8</release>` 로 바꿔 Java 9 이상 API 사용을 컴파일 단계에서 막는다.

## 2.2 HTTP 서버 세부 (직접 구현 방침은 1.1 절에서 확정)
* 지원 범위: 요청 라인/헤더 파싱, Content-Length 본문, **chunked 요청/응답**, **gzip 요청 본문 해제**
  (git 클라이언트가 사용), keep-alive, 쿠키, URL 인코딩 폼(UTF-8), 정적 리소스(클래스패스)
* 요청은 스레드 풀(`ExecutorService`)로 처리한다.
* 요청 헤더 크기, 폼 본문 크기 등에 상한을 둔다. (git pack 본문은 스트리밍 처리하므로 상한 없음)
* HTTPS 는 단계 10 에서 선택 기능으로 추가했다. (1.7 절, 2.15 절)

## 2.3 Git 연동 (JGit)
* 저장소는 bare 저장소로 `~/.gitcafe/repos/{고유ID}.git` 에 만든다.
* Smart HTTP 프로토콜: JGit `UploadPack` / `ReceivePack` 을 **stateless RPC 모드**로 직접 호출한다.
  * `GET  /git/{고유ID}.git/info/refs?service=git-upload-pack|git-receive-pack`
  * `POST /git/{고유ID}.git/git-upload-pack`
  * `POST /git/{고유ID}.git/git-receive-pack`
  * 프로토콜 v0/v1 만 지원한다. v2 는 클라이언트가 v0 으로 자동 전환하므로 1차 범위에서 제외한다.
* clone 주소: 실제 연결 방식과 요청의 Host 헤더로 만든 `http://…/git/{고유ID}.git` 또는 `https://…/git/{고유ID}.git`
* 인증 방식은 1.5 절을 따른다.
* 권한
  * 읽기(clone/fetch/pull): 소유자, 읽기 전용 권한 사용자, 푸시 허용 권한 사용자, 마스터
  * 쓰기(push): 소유자, 푸시 허용 권한 사용자, 마스터
* 저장소 페이지의 파일 목록과 내용은 JGit `TreeWalk` / `ObjectLoader` 로 기본 브랜치 HEAD 에서 읽는다.
  * 빈 저장소이면 "아직 커밋이 없습니다" 안내와 clone 주소만 표시한다.
  * 바이너리 파일이나 1MB 를 넘는 파일은 내용 대신 안내 문구를 표시한다.

## 2.4 계정 / 권한 / 게시판 세부
* **닉네임**: 고유값, 2~40자, `/` 사용 불가, `MASTER` 는 예약어 (마스터 전용)
* **마스터 이메일**: 초기설정에서 받지 않으므로 NULL 을 허용한다. 정보수정에서 입력한다.
  비어 있으면 git 설정 안내 화면에 경고를 표시한다. 일반 사용자는 이메일이 필수이다.
* **비밀번호 정책**: 최소 8자, 조합 규칙 없음. PBKDF2WithHmacSHA256 + 사용자별 salt 로 저장한다.
* **토큰 화면 위치**: 토큰 발급/재발급/조회는 **정보수정** 화면에서 한다. (AGENTS.md 70행 기준)
* **사용자 삭제**: 그 사용자가 소유한 저장소가 있으면 삭제를 막고 소유자를 먼저 변경하도록 안내한다.
  삭제할 때 그 사용자의 토큰과 저장소 권한 행은 함께 삭제한다. 게시글은 남기고 작성자를 "(삭제된 사용자)" 로 표시한다.
* **잠금**: 잠긴 사용자는 웹 로그인과 git 접근이 모두 막힌다. 잠그는 순간 그 사용자의 웹 세션도 끊는다. 마스터는 잠글 수 없다.
* **마스터의 저장소 권한**: 모든 저장소를 읽고 push 할 수 있다.
  저장소 페이지의 설정 버튼은 AGENTS.md 대로 **소유자에게만** 보인다. 마스터는 관리 > 저장소 관리에서 관리한다.
* **권한 없는 접근**: 저장소 페이지, 파일 보기, 설정 페이지에 권한 없이 접근하면 403 화면을 보여준다.
* **저장소 설정 > 사용자 추가**: 사용자 **ID** 를 입력하고 권한 종류(읽기 전용/푸시 허용)를 선택한다.
* **게시판**
  * 초기설정 때 "공지사항"(관리자만 글 등록)과 "자유 게시판"(모든 사용자 등록)을 만든다.
  * 공지사항은 로그인 후 첫 화면에 쓰이므로 **시스템 게시판**으로 지정하고 삭제할 수 없게 한다.
  * "최상위 게시글"은 **가장 최근에 등록된 게시글**로 해석한다.
  * 게시판 설정 항목: 이름, 표시 순서, 관리자만 등록 허용 여부
  * 게시판을 삭제하면 그 게시판의 게시글도 함께 삭제한다. (삭제 전 확인)
  * 게시글 기능: 목록(페이징), 읽기, 쓰기, 수정, 삭제. 수정과 삭제는 작성자 본인과 마스터만 할 수 있다.
  * 게시글 본문은 Markdown 으로 작성하고 렌더링해서 보여준다. (HTML 원문 입력은 막는다)
  * 댓글과 첨부파일은 1차 범위에서 제외한다.

## 2.5 설정 / 로그 / 저장 경로
* `~/.gitcafe` 디렉토리 구성
  ```
  ~/.gitcafe/
    gitcafe.properties     서버 기동 설정 (포트, 바인딩 주소)
    db/gitcafe.mv.db       H2 데이터 파일
    repos/{고유ID}.git     bare 저장소
    logs/gitcafe.0.log     파일 로그 (java.util.logging, UTF-8). 5MB 를 넘으면 gitcafe.1.log ... 로 밀려나며 최대 5개 유지
    trash/                 삭제 중인 저장소를 잠시 옮겨 두는 곳 (단계 5). 기동할 때 남은 것을 지운다.
    jgit.config            JGit 내부 설정 (파일 시스템 측정값 등, 단계 5). JGit 기본 위치 ~/.config/jgit/config 대신 쓴다.
  ```
* **서버 기동 설정** (`gitcafe.properties`): 포트 기본값 9905 (2026-12-01 에 8080 에서 바꿈, 1.9 절), 바인딩 주소 기본값 `0.0.0.0`.
  서버를 띄우기 전에 필요한 값이므로 DB 가 아닌 파일에 둔다.
  기본 설정 화면에서 바꿀 수 있지만 재시작해야 적용된다.
* **실행 중 설정** (DB 의 설정 테이블): 화면에서 바꾸면 바로 적용된다.
  * 로그인 실패 차단 횟수 (기본 5회), 차단 판정 시간 범위 및 차단 시간 (기본 5분)
  * 세션 만료 시간 (기본 30분)
  * DB 로그 보관 기간 (기본 90일, 보관 기간이 지난 로그는 하루 1회 삭제)
* **초기설정 완료 판정**: DB 에 마스터 계정이 있으면 완료로 본다. 테이블은 초기설정을 수행할 때 생성한다.
* **세션**: 서버 메모리에 보관한다. (재시작하면 로그아웃됨)
  쿠키는 HttpOnly + SameSite=Lax 로 설정하고, 모든 POST 요청에 CSRF 토큰을 검증한다.
* **DB 로그 유형**
  | 유형 코드 | 내용 |
  |---|---|
  | AUTH | 로그인 성공, 로그인 실패, 차단, 로그아웃, git 인증 실패 |
  | GIT | clone/fetch, push (사용자, 저장소, IP, 결과) |
  | ADMIN | 관리 작업 감사 기록 (사용자/저장소/게시판/설정 변경, 토큰 발급/무효화 등) |
  | ERROR | 처리 중 발생한 오류 (스택트레이스 포함) |
* 로그 조회 화면에서는 유형, 기간, 키워드로 필터링하고 페이징한다.
* 비밀번호 오입력 기록은 로그와 별도인 로그인 실패 테이블에 남겨 차단 판정에 쓴다. (ID, IP, 발생일시)

## 2.6 단계 1, 2 를 구현하면서 정한 사항
구현 중에 결정이 필요했던 세부 사항이다. 코드에 이미 반영되어 있다.

### DB
* 사용자 ID, 닉네임, 이메일, 저장소 고유ID 는 **대소문자를 구분하지 않는 컬럼**(`VARCHAR_IGNORECASE`)이다.
  `admin` 과 `ADMIN` 은 같은 값으로 보아 중복 등록을 막는다.
  저장소 고유ID 는 디렉토리 이름이 되는데 Windows 가 디렉토리 이름의 대소문자를 구분하지 않기 때문에 꼭 필요하다.
* 스키마 버전을 `GC_SETTING` 의 `schema.version` 키에 기록한다. (현재 1) 테이블 구조를 바꿀 때 변환 처리의 기준으로 쓴다.
* H2 접속 계정은 고정값(`sa`, 빈 비밀번호)이다. DB 파일은 이 프로그램만 직접 연다.
* 실행 중 설정의 키 이름 (`SettingKey` enum)
  | 키 | 기본값 | 허용 범위 |
  |---|---|---|
  | `login.fail.max.count` | 5 | 1 ~ 1000 |
  | `login.fail.window.minutes` | 5 | 1 ~ 1440 |
  | `session.timeout.minutes` | 30 | 1 ~ 10080 |
  | `log.retention.days` | 90 | 1 ~ 3650 |

### HTTP 서버
* 상한과 시간 제한 (`HttpServer`, `HttpRequestParser`, `HttpRequest` 의 상수)
  | 항목 | 값 | 넘었을 때 |
  |---|---|---|
  | 요청 줄 | 8KB | 414 |
  | 헤더 한 줄 / 전체 / 개수 | 8KB / 64KB / 100개 | 431 |
  | URL 인코딩 폼 본문 | 2MB | 413 |
  | 쿼리·폼 파라미터 개수 | 1000개 | 400 |
  | 동시 연결 | 200개 | 새 연결을 바로 닫음 |
  | 첫 요청 대기 / keep-alive 대기 / 본문 읽기 대기 | 30초 / 15초 / 60초 | 연결 종료 |
  | 핸들러가 안 읽은 본문 버리기 | 1MB | 연결 종료 |
* 요청 경로는 파싱 단계에서 정규화하고 검사한다. 핸들러는 정리된 경로만 받는다.
  * 빈 조각(`//`)과 `.` 조각은 버린다. 그래서 `/login/` 과 `/login` 은 같은 주소이다.
  * `..` 조각, 역슬래시, 제어 문자, 인코딩된 슬래시(`%2F`), 잘못된 UTF-8 은 400 으로 거부한다. (경로 조작 방지)
* Host 헤더는 형식을 검사한다. (영문, 숫자, `. - _ : [ ]` 만 허용) clone 주소를 만들 때 그대로 써도 된다.
* 접속자 IP 는 소켓의 상대 주소만 쓴다. `X-Forwarded-For` 같은 프록시 헤더는 신뢰하지 않는다.
  (앞단에 프록시를 두면 모든 접속자가 프록시 IP 로 보여 IP 기준 차단이 한꺼번에 걸린다. 프록시 지원이 필요해지면 별도로 결정한다.)
* Content-Length 와 Transfer-Encoding 이 함께 오거나 Content-Length 가 서로 다른 값으로 여러 번 오면 400 으로 거부한다.
* HEAD 요청은 GET 으로 등록한 핸들러가 처리하고, 서버가 본문만 뺀다.
* 리다이렉트는 303 See Other 를 쓴다. (POST 처리 후 GET 화면으로 보내는 용도)
* 모든 응답에 넣는 기본 헤더: `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`,
  `X-Frame-Options: DENY`, `Referrer-Policy: same-origin`. 정적 리소스만 `Cache-Control: public, max-age=3600` 으로 덮어쓴다.
* 응답을 보내는 도중 오류가 나면 본문 끝 표시를 보내지 않고 연결을 닫는다. (잘린 내용을 정상 응답으로 오해하지 않게 함)

### 화면
* 템플릿 문법: `{{이름}}` 은 HTML 이스케이프해서 넣고, `{{{이름}}}` 은 그대로 넣는다. 사용자 입력은 반드시 `{{이름}}` 을 쓴다.
* 리소스 위치: 템플릿은 `src/main/resources/org/duckdns/hjow/gitcafe/web/templates/`,
  정적 파일은 `src/main/resources/org/duckdns/hjow/gitcafe/web/static/` (주소는 `/static/...`)
* 정적 파일은 `MimeTypes` 에 등록된 확장자만 내려보낸다. 새 종류의 파일을 추가하면 확장자도 등록해야 한다.
* `/git/` 로 시작하는 주소의 오류는 HTML 화면이 아니라 한 줄짜리 텍스트로 응답한다. (git 클라이언트용)
* 오류 화면에는 상태 코드와 안내 문구만 보여주고 예외 내용은 넣지 않는다. 예외는 파일 로그와 DB 로그(ERROR)에만 남긴다.

## 2.7 단계 3 을 구현하면서 정한 사항
코드에 이미 반영되어 있다.

### 비밀번호 / 로그인
* PBKDF2WithHmacSHA256 반복 횟수는 **120,000** 이다. (`PasswordHasher.ITERATIONS`) 이 PC 에서 1회 약 0.3~0.4초(Java 25)가 걸린다.
  반복 횟수는 사용자별로 저장하므로 나중에 올려도 기존 비밀번호를 그대로 검증할 수 있다.
* 비밀번호 길이는 8자 이상 **128자 이하**이다. (해시 계산 시간이 지나치게 늘지 않게 최대 길이를 두었다)
* 존재하지 않는 ID 로 로그인하면 가짜 해시 검증을 한 번 해서 응답 시간으로 ID 존재 여부를 알 수 없게 한다.
  화면 문구도 "ID 또는 비밀번호가 올바르지 않습니다" 로 같다.
* **차단 규칙**: 판정 시간(기본 5분) 안에 정해진 횟수(기본 5회)만큼 틀리면, **마지막으로 틀린 시각부터** 같은 시간(기본 5분) 동안 차단한다.
  ID 기준과 IP 기준을 각각 판정하고 하나라도 걸리면 차단한다.
  * 차단 중에 들어온 시도는 비밀번호를 확인하지 않고, 오입력으로 기록하지도 않는다. (AUTH 로그에는 남긴다)
  * 존재하지 않는 ID 로 틀린 경우는 기록하지 않는다. (AGENTS.md) 그래서 IP 기준 차단에도 들어가지 않는다.
  * 로그인에 성공해도 오입력 기록을 지우지 않는다. 기록은 3일 지나면 지운다. (오입력이 새로 기록될 때 함께 정리)
* 잠긴 사용자라는 사실은 **비밀번호가 맞을 때만** 알린다. 비밀번호가 틀리면 일반 실패 문구를 보여준다.
* 로그인 화면은 `next` 값(로그인 전에 열려던 주소)을 받는다. 이 서버 안의 주소(`/` 로 시작, `//` 아님, 출력 가능한 ASCII)만 따르고 나머지는 `/` 로 보낸다.
* 초기설정이 끝나면 자동으로 로그인하지 않고 `/login?m=setup` 으로 보내 완료 안내를 보여준다.

### 세션 / CSRF
* 세션 쿠키 이름은 `GCSESSION`, 값은 64자 16진수 난수이다. 만료는 **마지막 요청 시각** 기준이며, 만료된 세션은 1분마다 정리한다.
* 세션에는 사용자 일련번호만 둔다. 사용자 정보는 **요청마다 DB 에서 다시 읽고**, 사용자가 삭제되었거나 잠겼으면 그 자리에서 세션을 끊는다.
* CSRF 토큰: 로그인 후에는 세션마다 만든 토큰, 로그인 전(로그인, 초기설정 화면)에는 `GCCSRF` 쿠키의 난수를 쓴다. (서버 메모리를 쓰지 않는 이중 제출 방식)
  폼 필드 이름은 `_csrf` 이다. `/git/` 와 `/static/` 은 검사하지 않는다.
* 로그아웃은 **POST `/logout` 만** 받는다. (다른 사이트의 링크 하나로 로그아웃되지 않게)
* 필터 순서: `SetupFilter` → `GitAuthFilter` → `SessionFilter` → `LoginRequiredFilter` → `AdminFilter` → `CsrfFilter`.
  웹 세션 없이 접속하는 주소는 `/login`, `/setup`, `/static/`, `/git/` 이다. (`/git/` 은 Basic 인증을 한다)
* 초기설정 전에는 모든 화면 요청을 `/setup` 으로 보낸다. `/git/` 은 503 텍스트로 응답하고, 이 503 은 오류 로그로 남기지 않는다.

### 화면 공통
* 모든 응답에 `Content-Security-Policy` 헤더를 넣는다. (스크립트, 스타일은 GitCafe 정적 파일만 허용)
  **화면 HTML 에 인라인 스크립트(`<script>...</script>`, `onclick` 등)와 `style` 속성을 쓰면 안 된다.**
  동작은 `static/js/gitcafe.js` 에서 연결한다. (예: 폼에 `data-confirm="문구"` 를 붙이면 제출 전에 확인 창을 띄운다)
* POST 처리 후 다음 화면에 한 번 보여줄 안내 문구는 `Web.flash(request, 오류여부, 문구)` 로 세션에 넣는다. `Layout.page` 가 본문 위에 보여준다.

## 2.8 단계 4 를 구현하면서 정한 사항
코드에 이미 반영되어 있다.

### 네비게이션 / 화면
* 2레벨 펼침 메뉴는 `<details class="gc-menu">` 로 만든다. 스크립트 없이도 클릭으로 펼쳐지고, `gitcafe.js` 가 메뉴를 하나만 열리게 하고 바깥 클릭이나 Esc 로 닫는다.
* **저장소 메뉴**: 일반 사용자는 소유 + 권한 받은 저장소, **마스터 관리자는 모든 저장소**를 보여준다. (마스터는 모든 저장소에 권한이 있으므로)
  정렬은 소유자 닉네임, 이름, 고유ID 순서이다.
* 관리 메뉴 주소(`/admin`, `/admin/...`)는 `AdminFilter` 가 마스터 관리자가 아니면 403 으로 막는다. 관리 화면을 만들 때 핸들러에서 따로 확인하지 않아도 된다.
* 단계 4 에서 게시판과 관리 화면을 임시 "준비 중" 화면(`ComingSoonHandler`)에 연결했었다. 단계 7, 8 에서 모두 실제 화면으로 바꾸고 이 클래스는 지웠다.
* 로그인 직후 화면의 공지사항: 시스템 게시판의 **작성 일시가 가장 늦은 글**의 제목, 본문(Markdown), 작성자, 작성 일시를 보여준다. 글이 없으면 빈 공간이다.
* Markdown 은 `Markdown` 클래스(commonmark)로 바꾼다. HTML 원문은 이스케이프하고, `javascript:` 같은 위험한 주소는 지운다.
  게시글(`renderPost`)은 줄바꿈 한 번도 줄을 바꾸고(`<br>`), README(`render`)는 표준 규칙대로 공백으로 취급한다.

### 정보수정
* 마스터 관리자의 닉네임은 MASTER 로 고정이며 바꿀 수 없다. 마스터는 이메일을 비워 둘 수 있다. 닉네임과 이메일의 앞뒤 공백은 지운다.
* **닉네임과 이메일에는 `'` `"` `\` `%` 를 쓸 수 없다.** (2.4 절에 추가되는 규칙) git 설정 안내 명령에 값을 그대로 넣어도 모든 셸에서 안전하게 하기 위해서이다.
* 비밀번호를 바꿀 때 현재 비밀번호를 확인한다. 틀리면 **로그인 오입력과 같이 기록**하므로 차단 기준에 들어간다. (훔친 세션으로 비밀번호를 알아내는 것을 막음)
  바꾼 뒤에는 지금 세션을 뺀 그 사용자의 다른 세션을 모두 끊는다.
* 토큰 발급/재발급은 `POST /me/token` 하나로 한다. 재발급 버튼은 확인 창을 띄운다. ADMIN 로그에 "토큰 발급"/"토큰 재발급" 을 남기며 토큰 값은 기록하지 않는다.
* 정보수정, 비밀번호 변경, 토큰 발급은 본인의 일이지만 감사 기록을 위해 ADMIN 유형 로그로 남긴다.

## 2.9 단계 5 를 구현하면서 정한 사항
코드에 이미 반영되어 있다.

### JGit 실행 환경 (`GitEnvironment`)
* JGit 5.13 의 기본 `SystemReader` 는 ① 시스템 설정 위치를 찾으려고 **외부 `git` 명령을 실행**하고 ② 서버 실행자의 `~/.gitconfig` 를 읽고
  ③ `~/.config/jgit/config` 에 기록한다. (javap 로 확인) 그래서 GitCafe 전용 `SystemReader` 를 기동할 때 설치한다.
  시스템/사용자 설정은 빈 설정, JGit 내부 설정은 `~/.gitcafe/jgit.config` 이다. 저장소별 설정(저장소의 config 파일)은 그대로 쓴다.
* `GitCafe.main` 이 DB 를 열기 전에 `GitEnvironment.install(home)` 을 호출한다. 테스트(`WebProbe`)도 같은 순서를 따른다.

### 저장소 생성 / 삭제
* 새 저장소의 기본 브랜치는 **main** 이다. (`RepoStorage.DEFAULT_BRANCH`) 저장소 페이지는 HEAD 가 가리키는 브랜치가 없으면
  main → master → 이름 순 첫 브랜치 순서로 대신 보여준다. (master 만 push 한 경우 대비)
* 생성: DB 행 등록과 디렉토리 생성을 한 트랜잭션 안에서 하고, 커밋 전에 실패하면 롤백하고 디렉토리를 지운다.
  DB 에는 없는데 같은 이름의 디렉토리가 남아 있으면 **덮어쓰지 않고 거부**한다. (관리자가 직접 지워야 함, 파일 로그에 경고)
* 삭제: 디렉토리를 `~/.gitcafe/trash` 로 **이름 바꾸기 한 번으로 옮긴 뒤** DB 행을 지우고(권한 행은 외래 키로 함께 삭제), 휴지통에서 지운다.
  * Windows 에서 다른 요청이 파일을 쓰고 있어 옮기지 못하면 아무것도 지우지 않고 "사용 중" 안내를 보여준다.
  * DB 삭제에 실패하면 디렉토리를 되돌린다. 다 지우지 못한 파일은 휴지통에 남았다가 다음 기동 때 지운다.
* JGit `Repository` 는 요청마다 열고 반드시 닫는다. (Windows 에서 열린 pack 파일이 있으면 삭제가 실패한다. 테스트로 확인함)

### 권한
* 권한 판정은 `RepoAccess.roleOf` 한 곳에서 한다. (잠긴 사용자 → NONE, 소유자 → OWNER, 마스터 → MASTER, 권한 행 → READ/PUSH)
  Git Smart HTTP 도 이 판정을 쓴다.
* 저장소 설정(사용자 관리, 삭제)은 **소유자만** 쓸 수 있다. 마스터도 소유자가 아니면 403 이다. (2.4 절 대로 관리 메뉴에서 관리)
* 사용자 추가는 ID 로 한다. 소유자, 마스터, 이미 목록에 있는 사용자, 없는 ID 는 안내 문구와 함께 거부한다.
  권한 변경/철회 폼은 사용자 일련번호(`userNo`)를 보낸다.
* 저장소 관리 작업(생성, 삭제, 권한 추가/변경/철회)은 ADMIN 로그로 남긴다.

### 저장소 페이지
* 제목(이름) 옆에 설정 버튼(소유자만), 그 아래 "소유자닉네임 / 고유ID · 내 권한", 설명(줄바꿈 유지), 파일 목록(브랜치와 최근 커밋 포함),
  clone 주소(복사 버튼), README 순서이다. 빈 저장소는 파일 목록 자리에 첫 push 방법을 안내한다.
* 주소: `/repo/{id}`, `/repo/{id}/tree/{경로}`, `/repo/{id}/blob/{경로}`, `/repo/{id}/raw/{경로}`.
  폴더 주소로 파일을 열거나 파일 주소로 폴더를 열면 맞는 주소로 보낸다(303).
* 파일 보기: 줄 번호와 함께 보여준다. 1MB 를 넘거나 바이너리(JGit `RawText.isBinary`)이면 안내 문구만 보여준다.
  UTF-8 로 읽을 수 없으면 MS949(한국어 Windows)로 읽는다. 맨 앞의 UTF-8 BOM 은 지운다.
* README: 최상위의 `README.md` (없으면 대소문자만 다른 이름)를 렌더링한다. 상대 경로 링크는 파일 화면 주소로,
  상대 경로 이미지는 `/raw/` 주소로 바꾼다. 저장소 밖을 가리키는 `../` 링크와 절대 주소는 그대로 둔다.
* README 에는 `commonmark-ext-gfm-tables` 로 GFM 표를 렌더링한다. 표 안의 링크와 이미지는 다른 README 링크와 같은 규칙을 따른다.
* `/raw/` 는 이미지(png, jpg, jpeg, gif, webp, bmp, ico, 최대 10MB)만 내려보낸다. 스크립트를 실행할 수 있는 SVG 와 HTML 은 404 이다.

## 2.10 단계 6 을 구현하면서 정한 사항

* `GitAuthFilter` 는 초기설정 확인 뒤 `/git/` 요청의 Basic ID 와 토큰을 검사한다. 요청마다 현재 사용자와 토큰을 DB 에서 읽고,
  실패 시 같은 401 응답과 Basic 인증 챌린지를 보낸다. AUTH 로그에는 인증 정보 없음 또는 실패를 남기며 웹 로그인 실패 집계와는 별도로 처리한다.
* `GitHttpHandler` 는 참조 광고와 각 RPC 에서 DB 의 고유ID 로 저장소를 열고 권한을 검사한다. 지원하지 않는 서비스는 403,
  RPC 의 요청 MIME 형식 오류는 415 이다. 인증, 권한, MIME 검사 후에만 RPC 본문을 읽는다.
* 프로토콜 v0/v1 의 stateless RPC 를 지원한다. v2 를 요청하는 Git 클라이언트에는 v0 광고를 보낸다.
  JGit pack 은 기존 HTTP 스트림으로 읽고 쓰며, gzip 요청 본문과 chunked 전송을 지원한다.
* 새 bare 저장소의 HEAD 는 main 으로 시작한다. 빈 저장소를 clone 한 작업 디렉토리의 초기 브랜치 이름은 클라이언트 설정을 따른다.
  push 후 HEAD 가 아직 커밋을 가리키지 않으면 그 push 에서 반영된 첫 브랜치에 연결한다. 이미 유효한 HEAD 와 태그만 추가된 경우의 HEAD 는 유지한다.
* `RepoStorage.lockFor` 는 대소문자를 정규화한 저장소 고유ID 해시로 고정 크기의 읽기/쓰기 잠금 목록에서 선택한다.
  읽기와 광고는 읽기 잠금, push 와 삭제는 쓰기 잠금을 쓴다. 삭제는 Git 전송 중 잠금을 즉시 얻지 못하면 기존의 사용 중 안내를 반환한다.
* GIT 로그에는 사용자 ID, 접속 IP, 저장소, 서비스, 요청 완료 또는 권한 거부를 기록한다. push 의 참조 반영 개수도 기록하며
  일부 또는 전부가 거부되면 WARN 으로 남긴다. 인증 헤더나 토큰은 기록하지 않는다.

## 2.11 단계 7 을 구현하면서 정한 사항
코드에 이미 반영되어 있다.

* 주소: `/board/{번호}`(목록, `?page=`), `/board/{번호}/new`(글쓰기), `/board/{번호}/{글번호}`(읽기),
  `/board/{번호}/{글번호}/edit`(수정), POST `/board/{번호}/{글번호}/delete`(삭제, 확인 창). (`BoardHandler`)
  다른 게시판 주소로 글을 열거나 번호 형식이 틀리면 404 이다.
* 목록은 **작성 일시가 늦은 글부터 한 쪽에 20개**이다. 번호 칸은 글 일련번호가 아니라 "전체 개수 - 앞선 글 수" 로 매긴 표시 번호이다.
  범위를 벗어난 쪽 번호는 가장 가까운 쪽으로 바로잡는다. 목록 조회는 본문(CLOB)을 읽지 않는다.
* 입력 규칙: 제목 1~255자(앞뒤 공백 제거, 제어 문자 불가), 본문은 공백만이 아닌 1~20,000자(줄바꿈을 LF 로 통일, 줄바꿈과 탭 외 제어 문자 불가).
* 권한
  * 쓰기: 관리자만 등록 허용 게시판이면 마스터만, 아니면 모든 사용자
  * 수정: 마스터, 또는 작성자 본인. **단 관리자만 등록 허용 게시판에서는 마스터만** 고칠 수 있다. (일반 게시판이 나중에 관리자 전용으로 바뀐 경우 대비)
  * 삭제: 마스터, 또는 작성자 본인 (게시판 설정과 상관없음)
* 게시글 등록, 수정, 삭제는 ADMIN 로그로 남긴다. 다른 사람의 글을 고치거나 지우면 로그에 원래 작성자를 덧붙인다.
* 로그인 직후 화면의 공지 제목은 그 글로 가는 링크이다.

## 2.12 단계 8 을 구현하면서 정한 사항
코드에 이미 반영되어 있다.

### 공통
* **단계 12 에서 사용자/저장소/게시판 관리의 생성과 수정을 레이어 팝업으로 옮겼다. (2.17 절)** 아래의 "사용자 화면", "저장소 화면" 은
  지금은 목록 위에 뜨는 관리 팝업이고, 게시판 관리의 목록 안 설정 칸은 없어지고 설정 팝업이 되었다.
* 관리 화면은 왼쪽에 관리 메뉴 5개를 두는 틀(`admin.html`, `AdminPages`)을 쓴다. `/admin` 은 `/admin/users` 로 보낸다.
* 모든 관리 핸들러는 `AdminFilter` 와 별도로 `Web.requireMaster` 로 한 번 더 확인한다.
* 삭제, 잠금, 토큰 무효화, 소유자 변경, 권한 철회는 확인 창(`data-confirm`)을 거친다.

### 사용자 관리 (`AdminUserHandler`)
* 목록: ID, 닉네임, 이메일, 상태(마스터/잠김/정상), 토큰 발급 여부, 소유 저장소 수, 생성 일시. 마스터가 맨 앞이고 나머지는 ID 순서이다.
* 생성: ID, 닉네임, 이메일(일반 사용자는 필수), 비밀번호와 확인. 규칙은 2.4 절, 2.8 절과 같다.
* 사용자 화면(`/admin/users/{일련번호}`): 닉네임/이메일 저장, 비밀번호 변경(현재 비밀번호 확인 없음), 토큰 무효화, 잠금/해제, 소유 저장소 목록, 삭제
  * **사용자 ID 는 바꿀 수 없다.** 마스터의 닉네임(MASTER)도 바꿀 수 없다.
  * **관리자 화면에는 토큰 값을 보여주지 않는다.** (발급 여부와 발급 일시만) 토큰 값은 본인만 정보수정에서 본다.
  * 비밀번호를 바꾸거나 잠그거나 지우면 그 사용자의 웹 세션을 모두 끊는다. 마스터가 자기 비밀번호를 바꾸면 지금 세션은 남긴다.
  * 소유한 저장소가 있으면 삭제 버튼 대신 안내를 보여주고, 요청이 와도 거부한다.

### 저장소 관리 (`AdminRepoHandler`)
* 목록: 고유ID, 이름, 소유자, 권한 받은 사용자 수(소유자, 마스터 제외), 생성 일시
* 저장소 화면(`/admin/repos/{고유ID}`): 정보, 소유자 변경(새 소유자 ID 입력), 사용자 권한 추가/변경/철회, 삭제
  * 권한 규칙은 저장소 설정 화면과 같다. 두 화면이 `RepoPermissions`(규칙)와 `RepoPermissionView`(목록 HTML)를 함께 쓴다.
  * **소유자 변경**: 새 소유자가 따로 받아 둔 권한 행은 지운다. **이전 소유자에게는 권한이 남지 않는다.** (필요하면 다시 추가)
  * 삭제는 `RepoService.delete` 를 써서 Git 전송 중인 저장소는 "사용 중" 안내와 함께 거부한다.

### 게시판 관리 (`AdminBoardHandler`)
* 한 화면에서 게시판마다 이름, 표시 순서, 관리자만 등록 허용을 고쳐 저장하고, 아래쪽에서 신설한다.
* 이름 1~100자(중복 허용, 제어 문자 불가), 표시 순서 0~9999 (신설 칸의 기본값은 가장 큰 표시 순서 + 1)
* **시스템 게시판(공지사항)도 이름, 표시 순서, 관리자만 등록 허용은 바꿀 수 있다.** 삭제만 막는다.
  관리자만 등록 허용을 풀면 일반 사용자의 글도 로그인 직후 화면의 공지가 될 수 있으므로 관리자의 판단에 맡긴다.
* 삭제 확인 창에 함께 지워질 게시글 수를 보여준다. 로그에도 삭제한 게시글 수를 남긴다.

### 기본 설정 (`AdminSettingsHandler`)
* 실행 중 설정(2.6 절의 `SettingKey` 4개)은 한 폼으로 저장한다. **하나라도 범위를 벗어나면 아무것도 저장하지 않는다.**
  저장하면 바로 적용되고, **바뀐 항목만** "기본 설정 변경: 이름(키) 이전 → 이후" 로 ADMIN 로그에 남긴다.
  화면 이름과 단위는 `SettingKey.getLabel()`, `getUnit()` 이다.
* 서버 기동 설정(포트 1~65535, 바인딩 주소)은 `gitcafe.properties` 를 **새로 읽어 고친 뒤 저장**한다.
  실행 환경의 `ServerConfig` 는 지금 실행 중인 값이므로 바꾸지 않는다. 화면에는 실행 중인 값과 저장된 값(재시작 후 값)을 함께 보여준다.

### 로그 조회 (`AdminLogHandler`, `LogDao`, `LogSearch`)
* DB 로그만 조회한다. 한 쪽에 50건, 늦게 기록된 것부터. 목록은 상세 내용(CLOB)을 읽지 않고 있는지만 "상세" 꼬리표로 표시한다.
* 검색 조건(GET 쿼리): `type`(AUTH/GIT/ADMIN/ERROR), `level`(INFO/WARN/ERROR), `from`, `to`(yyyy-MM-dd, 양쪽 날짜 포함), `q`(키워드), `page`
  * 키워드는 메시지, 사용자 ID, IP 에서 **대소문자 구분 없이** 찾는다. `%` `_` 는 글자 그대로 찾는다. (LIKE 이스케이프) 최대 100자.
  * 알 수 없는 유형/심각도는 전체로 본다. 형식이 틀린 날짜는 무시하고 안내한다. 시작일이 종료일보다 늦으면 둘을 바꾼다.
* 상세 화면(`/admin/logs/{번호}`)은 모든 항목과 상세 내용(스택 트레이스)을 보여준다. 주소에 목록의 검색 조건과 쪽 번호를 붙여 "로그 목록으로" 링크가 조건을 유지한다.
* 로그 조회 자체는 로그를 남기지 않는다.

### ADMIN 로그
* 관리 화면의 모든 변경과 게시글 등록/수정/삭제를 ADMIN 유형으로 남긴다. 사용자 ID 칸은 **작업한 사람**(관리자)이고, 대상은 메시지에 적는다.
  웹 화면 검사가 20가지 메시지 접두어(`사용자 생성:` ... `게시글 삭제:`)가 모두 기록되는지 확인한다.

## 2.13 다국어(i18n) 설계 (1.6 절)
* 서버가 화면을 한 언어로 그려 보낸다. 언어는 다음 순서로 정한다. (`LanguageFilter`)
  1. `GCLANG` 쿠키 (`ko` 또는 `en`). 화면의 스크립트가 localStorage 의 값을 이 쿠키에 옮겨 둔다.
  2. 요청의 `Accept-Language` 헤더 (브라우저의 언어 설정). q 값 순서로 보고 처음 나오는 ko/en 을 쓴다. 둘 다 없으면 영어.
  3. 헤더도 없으면 한국어. (브라우저가 아닌 클라이언트, 테스트 스크립트)
* 상단 바의 언어 선택 상자(`#gc-lang-select`)를 바꾸면 `gitcafe.lang` 이름으로 localStorage 에 저장하고, 같은 값을 쿠키에 넣은 뒤 다시 읽는다.
  쿠키가 지워졌는데 localStorage 에 값이 있으면 쿠키를 다시 넣고 다시 읽는다.
  POST 결과 화면에서 바꾸면 같은 주소를 GET 으로 열 수 없으므로 직전 화면(같은 서버의 Referer) 또는 처음 화면으로 간다.
* 문구는 `src/main/resources/org/duckdns/hjow/gitcafe/i18n/` 의 `{영역}_{ko|en}.properties` (UTF-8)에 둔다. 키는 `영역.이름` 형식이다.
  템플릿에서는 `{{#키}}` 로 쓴다. (HTML 이스케이프됨) 자리 값은 `{0}`, `{1}` 을 글자 그대로 바꾼다. (MessageFormat 의 따옴표 규칙을 쓰지 않음)
* 번역 대상은 브라우저와 git 클라이언트에 보이는 모든 문구이다. **파일 로그, DB 로그, 콘솔 출력은 한국어 그대로 둔다.** (기록은 언어와 무관하게 한 가지로 남김)
  HTTP 요청 자체를 해석하지 못한 저수준 오류(잘못된 요청 줄, 헤더 크기 초과 등)의 한 줄 응답도 그대로 둔다.

## 2.14 백업/복원 설계 (1.6 절)
* "저장소 전체" 는 **GitCafe 데이터 전체**로 해석한다. 저장소 파일만으로는 소유자와 권한을 되살릴 수 없기 때문이다.
  * 담는 것: DB 전체(H2 `SCRIPT` 의 SQL), 모든 bare 저장소(`repos/`), `gitcafe.properties`
  * 담지 않는 것: 파일 로그(`logs/`), 휴지통(`trash/`), `jgit.config` (PC 마다 다른 측정값), 설정에 지정된 HTTPS 인증서와 키 파일
* 실행: 실행 jar 안의 `org.duckdns.hjow.gitcafe.tools.BackupTool` 을 스크립트가 부른다. 경로를 인자로 주지 않으면 도구가 물어본다.
  스크립트는 `mvn package` 때 `target/` 에 jar 와 함께 복사된다. (`gitcafe-backup.sh/.bat`, `gitcafe-restore.sh/.bat`)
* **GitCafe 를 종료한 상태에서만** 실행한다. (H2 파일 DB 는 한 프로세스만 열 수 있다. 실행 중이면 안내하고 끝낸다)
* 복원은 확인을 받은 뒤, 지금 데이터(DB, 저장소, 설정 파일)를 `~/.gitcafe/before-restore-{일시}/` 로 옮겨 두고 백업 내용으로 바꾼다.
* 구현 (`tools` 패키지): `BackupTool`(명령줄, 질문과 확인, 종료 코드), `BackupWriter`(백업), `BackupRestorer`(검사와 복원),
  `BackupFormat`(zip 구성과 항목 이름 규칙), `ToolException`(안내 문구). 문구는 `i18n/tool_{ko|en}.properties` 이며 OS 언어를 따른다.
  (`-Dgitcafe.lang=ko|en` 으로 바꿀 수 있음)
  * 종료 코드: 0 성공, 1 실패, 2 사용법 오류, 3 사용자가 취소함. `--yes` 는 덮어쓰기와 복원 확인을 건너뛴다.
  * 백업 경로를 물을 때 빈 값이면 지금 폴더에 `gitcafe-backup-{일시}.zip`, 폴더를 주면 그 안에 만든다. 감싼 따옴표는 지운다.
  * 백업은 같은 폴더의 `.part` 임시 파일에 쓴 뒤 이름을 바꾼다. 백업 정보(`gitcafe-backup.properties`)에 형식 버전 1, GitCafe/스키마 버전,
    만든 일시, 저장소 수, 사용자 수를 적는다. 백업과 복원 사실은 DB 의 ADMIN 로그로 남긴다.
  * 복원은 먼저 zip 의 **모든 항목 이름을 검사**한다. (허용: 백업 정보, `db/gitcafe.sql`, `gitcafe.properties`, `repos/{고유ID 형식}.git/...`.
    `..`, 절대 경로, 역슬래시, 드라이브 문자는 거부) 그다음 `~/.gitcafe/restore-tmp-{일시}` 에 풀고, 새 H2 DB 에 `RUNSCRIPT` 를 실행해
    마스터 관리자가 있는지, DB 의 저장소마다 디렉토리가 있는지 확인한 뒤에 바꾼다. 바꾸는 도중 실패하면 옮긴 것을 되돌린다.
* 콘솔 입력은 `System.console()` 을 쓴다. (콘솔의 문자셋으로 읽으므로 Java 18 이상에서도 한글 경로가 깨지지 않음)
  입력이 파이프이면 표준 입력을 `stdin.encoding` 문자셋으로 읽는다. Java 22 이상은 `Console.isTerminal()` 로 구분한다.
* **.bat 파일은 ASCII 와 CRLF 로만 쓴다.** cmd 는 배치 파일을 콘솔 코드 페이지(CP949)로 읽으므로 UTF-8 한글 주석이 줄 해석을 깨뜨릴 수 있다.
  `.gitattributes` 로 `*.bat` 은 CRLF, `*.sh` 는 LF 로 고정했다.

## 2.15 기동 매개변수와 HTTPS (1.7 절, 단계 10)

### 기동 매개변수
* 형식: `java -jar gitcafe.jar [-p 포트 | --port 포트 | --port=포트] [-h | --help]`
* "초기설정이 아예 안 되어 있을 때" 는 **초기설정(마스터 관리자 생성)을 하기 전**으로 해석한다. (`.gitcafe` 가 없는 처음 실행 포함)
  * 초기설정 전이면 매개변수의 포트로 서버를 띄우고, 그 값을 `gitcafe.properties` 의 `server.port` 에 저장한다.
    포트를 열 수 있을 때만 저장하고 첫 연결을 처리하기 전에 완료한다. 다음 실행부터는 매개변수 없이도 그 포트를 쓴다.
  * **초기설정 뒤에는 매개변수의 포트로 띄우되 설정 파일에는 저장하지 않는다.** (그 실행에만 유효. 1.7 절 결정 1)
    콘솔과 파일 로그에 "이번 실행에만 포트 N 을 씁니다. 저장된 포트는 M 입니다" 를 남긴다.
    실행 환경의 `ServerConfig`(지금 실행 중인 값)에는 매개변수 포트를 넣고 파일은 그대로 두므로,
    관리 > 기본 설정 화면은 "지금 실행 중" 에 매개변수 포트를, "저장된 값" 에 파일의 포트를 보여준다. (지금 화면 구조 그대로)
* 잘못된 값(숫자가 아님, 1~65535 밖)이나 알 수 없는 매개변수는 사용법을 출력하고 종료 코드 2 로 끝낸다. `-h` 는 사용법만 출력하고 종료 코드 0.
  사용법과 안내 문구는 백업 도구처럼 OS 언어(한국어/영어)를 따른다.
* 초기설정 여부는 DB 를 열어야 알 수 있으므로, 서버 소켓을 열기 전에 DB 를 열고 `InitialSetup.isComplete()` 를 확인한다.
  (지금 `GitCafe.main` 도 서버보다 DB 를 먼저 연다)
* 바인딩 주소 매개변수는 요청에 없으므로 만들지 않는다. 필요하면 같은 방식(`-b`)으로 추가한다.
* 정리하면 포트를 정하는 순서는 `-p` 매개변수 → `gitcafe.properties` 의 `server.port` → 기본값 9905 (`ServerConfig.DEFAULT_PORT`) 이고,
  `-p` 값을 파일에 저장하는 것은 초기설정 전일 때뿐이다.

### SSL (HTTPS)
* `gitcafe.properties` 에 아래 두 방식 중 하나로 인증서를 넣으면 HTTPS 로 동작한다. 아무것도 넣지 않으면 지금처럼 HTTP 이다.
  ```
  # 방식 1: 키 저장소 파일 (PKCS12 .p12/.pfx 또는 JKS)
  server.ssl.keystore=ssl/gitcafe.p12
  server.ssl.keystore.password=...
  # 생략하면 확장자로 판단한다. .jks 이면 JKS, 그 밖에는 PKCS12.
  # server.ssl.keystore.type=PKCS12
  # 생략하면 개인키가 든 첫 항목을 선택한다.
  # server.ssl.key.alias=...
  # 생략하면 키 저장소 비밀번호를 쓴다.
  # server.ssl.key.password=...

  # 방식 2: PEM 파일 (Let's Encrypt, openssl 로 만든 인증서 등)
  server.ssl.certificate=ssl/cert.pem
  server.ssl.certificate.key=ssl/privkey.pem
  # 중간 인증서 묶음은 선택 항목이다. 서버 인증서 뒤에 이어 붙일 수도 있다.
  # server.ssl.certificate.chain=ssl/chain.pem
  ```
  * 경로는 절대 경로이거나 `~/.gitcafe` 기준 상대 경로이다. 인증서는 `~/.gitcafe/ssl/` 에 두기를 권장한다.
  * 두 방식을 함께 적으면 기동하지 않고 안내한다.
* 순수 Java 로 처리한다. (`KeyStore`, `KeyManagerFactory`, `SSLContext`, `SSLServerSocket`. 라이브러리를 추가하지 않는다)
  * PEM 개인키: Java 표준 API 는 PKCS#8(`BEGIN PRIVATE KEY`)만 읽으므로, PKCS#1(`BEGIN RSA PRIVATE KEY`)과 EC(`BEGIN EC PRIVATE KEY`)는
    PKCS#8 구조로 감싸서 읽는다. 암호화된 PEM 개인키는 지원하지 않고, `openssl pkcs8 -topk8 -nocrypt` 로 바꾸는 방법을 안내한다.
  * TLS 1.2 이상만 허용한다. (Java 8u202 는 TLS 1.2, 최신 Java 는 TLS 1.3 도 지원)
  * 직접 구현한 HTTP 서버는 소켓 위에서 동작하므로, `ServerSocket` 대신 `SSLServerSocket` 을 쓰고 나머지(파싱, keep-alive, chunked)는 그대로 쓴다.
    TLS 핸드셰이크는 연결을 받은 작업 스레드에서 하며, 첫 요청 대기 시간(30초) 안에 끝나지 않으면 연결을 끊는다.
* **인증서를 설정했는데 쓸 수 없으면(파일 없음, 비밀번호 틀림, 개인키와 인증서 불일치, 형식 오류) 기동하지 않고, 무엇이 문제인지 콘솔에 출력한다.**
  (1.7 절 결정 2) 출력에는 문제가 된 설정 항목 이름과 파일 경로, 원인(예: "개인키와 인증서가 짝이 맞지 않습니다")을 넣고,
  비밀번호 값은 넣지 않는다. 같은 내용을 파일 로그에도 남기고 종료 코드 1 로 끝낸다. (지금의 "포트 사용 중" 기동 실패와 같은 방식)
  조용히 HTTP 로 띄우면 토큰과 비밀번호가 암호화되지 않은 채 오가기 때문이다.
  만료되었거나 아직 유효 기간 전인 인증서는 경고만 남기고 띄운다. (관리자가 갱신할 시간을 줌)
* 한 포트에서 HTTPS 만 받는다. HTTP 포트를 함께 열어 HTTPS 로 보내는 기능은 **만들지 않는다.** (1.7 절 결정 3) 인증서를 바꾸면 재시작해야 적용된다.
* HTTPS 일 때 바뀌는 곳
  * clone 주소와 정보수정의 git 설정 명령이 `https://호스트:포트` 가 된다. (`Web.baseUrl` 이 연결이 TLS 인지 보고 만든다)
  * 쿠키(GCSESSION, GCCSRF)에 `Secure` 속성을 붙인다. 언어 쿠키(GCLANG)는 스크립트가 만들므로 https 이면 스크립트에서 `Secure` 를 붙인다.
  * `Strict-Transport-Security` 헤더는 보내지 않는다. (자체 서명 인증서를 쓰거나 포트를 바꿔 볼 때 브라우저에 오래 남기 때문. 필요하면 나중에 추가)
  * 관리 > 기본 설정 화면에 SSL 사용 여부, 인증서 주체(CN), 만료일을 **읽기 전용**으로 보여준다. 인증서 경로는 화면에서 바꾸지 않는다. (파일에서만)
  * 정보수정의 git 안내: 자체 서명 인증서이면 git 이 그 인증서를 믿도록 `git config --global http.{서버}/.sslCAInfo {인증서 경로}` 를 안내한다.
    (`http.sslVerify=false` 는 안내하지 않는다)
* `ServerConfig.save()` 는 파일의 포트와 바인딩 주소만 바꾸고 주석, SSL 항목과 다른 설정을 보존한다.
* 백업/복원: **인증서 파일은 백업에 넣지 않는다.** (1.7 절 결정 4. `~/.gitcafe/ssl/` 에 있어도 넣지 않으며 백업 형식은 바꾸지 않는다)
  `gitcafe.properties` 는 지금처럼 백업에 들어가므로 SSL 설정 항목(경로, 키 저장소 비밀번호)은 함께 복원된다.
  다른 PC 에 복원하면 인증서 파일을 같은 경로에 따로 옮겨 두어야 하며, 없으면 위 규칙대로 기동하지 않고 콘솔에 알린다.
  이 점을 README 의 백업과 복원 절에 적는다.
* 키 저장소 비밀번호는 `gitcafe.properties` 에 평문으로 저장된다. 이 파일은 백업에도 들어가므로, README 의 보안 참고 사항에 함께 적는다.

## 2.16 실행 스크립트와 라이선스 표시 (1.8 절, 단계 11)
* Maven 의 기존 스크립트 복사 설정으로 `target/run.sh`, `target/run.bat` 을 배포한다.
  현재 작업 디렉토리와 관계없이 스크립트 옆의 jar 를 선택하며, 백업·복원과 같은 환경 변수로 바꿀 수 있다.
* 공통 레이아웃의 바닥글은 짧은 화면에서도 뷰포트 하단에 닿고, 긴 화면에서는 본문 뒤에 나타난다.
  `License` 버튼은 `dialog` 를 열고 선택한 라이선스 원문을 JAR 리소스에서 불러온다.
  JGit 고지의 HTML 은 텍스트로 표시한다. 목록 밖의 리소스 요청은 404 로 응답한다.

## 2.17 관리 화면의 레이어 팝업 (1.9 절, 단계 12)
코드에 이미 반영되어 있다.

### 방식
* 팝업은 HTML `dialog` 요소이고 `showModal()` 로 연다. (뒤 화면은 누를 수 없고 Esc 로 닫힌다) 서버가 목록 화면에 팝업 HTML 까지 그려 보내고,
  `gitcafe.js` 가 열고 닫는다. 인라인 스크립트를 쓰지 않으므로 CSP(2.7 절)는 그대로이다. **스크립트가 꺼져 있으면 팝업이 열리지 않는다.**
* 팝업 HTML 은 `AdminPages.dialog` 로 만든다. 제목 줄(제목, 닫기 버튼)은 내용을 내려도 위에 남는다. 팝업 안의 구역(`gc-card`)은 카드 대신 구분선으로 그린다.
  * 생성 팝업 id: `gc-dialog-create`. 목록 화면에 닫힌 채 들어 있고 생성 버튼(`data-dialog-open`)이 연다.
  * 항목 팝업 id: `gc-dialog-item`. 사용자, 저장소, 게시판 하나를 관리하는 팝업이다.
* **항목 주소** `/admin/users/{일련번호}`, `/admin/repos/{고유ID}`, `/admin/boards/{게시판번호}`(GET, 단계 12 에서 추가)는
  "목록 + 자동으로 열리는(`data-dialog-auto`) 항목 팝업" 을 그린다. 주소를 직접 열거나 새로 고쳐도 같은 팝업이 열린다.
* 목록의 각 줄(`data-row-link`)과 첫 칸의 링크(`data-dialog-link`)를 누르면, 스크립트가 그 항목 주소를 `fetch` 로 받아
  자동으로 열리는 팝업만 꺼내 지금 화면의 `gc-dialog-item` 과 바꾸고 연다. 화면 전체를 다시 읽지 않는다.
  받지 못하거나(오류, 로그인 만료로 다른 화면으로 넘어감) 팝업이 없으면 그 주소로 이동한다. Ctrl/가운데 클릭은 새 탭으로 그 주소를 연다.
* 팝업을 열면 주소 표시줄을 항목 주소로, 닫으면 `data-dialog-return` 의 목록 주소로 바꾼다. (`history.replaceState`, 방문 기록은 늘리지 않음)
  언어를 바꿀 때 다시 열 주소(`data-reload-url`)도 함께 바꾼다.

### 작업 결과의 흐름 (PRG 그대로)
| 작업 | 성공 | 입력 오류 / 거부 |
|---|---|---|
| 생성 (사용자, 게시판) | 목록으로 이동. 안내는 목록 위 | 같은 응답에서 생성 팝업이 열린 목록을 다시 그리고 팝업 안에 오류, 입력 값 유지 (비밀번호 제외) |
| 항목 팝업 안의 저장, 비밀번호, 토큰, 잠금, 권한, 소유자 변경 | 항목 주소로 이동해 팝업이 다시 열리고 **안내는 팝업 안** | 같은 응답에서 항목 팝업 안에 오류, 입력 값 유지 |
| 삭제 (사용자, 저장소, 게시판) | 목록으로 이동. 안내는 목록 위 | 항목 주소로 이동해 팝업 안에 안내 (소유 저장소가 있는 사용자, 사용 중인 저장소, 시스템 게시판) |
* 팝업 안에 안내를 넣으려고 `Layout.takeFlash(request)` 를 추가했다. 화면 틀(`Layout.page`)보다 먼저 꺼내면 틀에서는 다시 나오지 않는다.
* 이전에 쓰던 `#password`, `#lock` 같은 주소 조각은 쓰지 않는다. (팝업이 닫힌 채로 읽히는 동안 조각 이동이 엉뚱하게 동작하므로)
  관리자 본인 비밀번호 변경 요청을 정보수정으로 보내는 `/me#password` 는 그대로이다.

### 화면별
* **사용자 관리**: 목록(ID 링크, 닉네임, 이메일, 상태, 토큰, 소유 저장소 수, 생성 일시) + "사용자 생성" 버튼.
  생성 팝업 본문은 `admin-user-new.html`, 관리 팝업 본문은 `admin-user.html` (정보 수정, 비밀번호, 토큰, 잠금, 소유 저장소, 삭제. 제목은 ID 와 상태 꼬리표)
* **저장소 관리**: 목록(고유ID 링크, 이름, 소유자, 권한 사용자 수, 생성 일시)의 "관리" 칸은 없앴다. 생성 버튼은 `/repo/new` 링크이다. (1.9 절 사용자 결정)
  관리 팝업(제목은 저장소 이름): 정보와 저장소 페이지 링크, 소유자 변경, 사용자 권한(`RepoPermissionView` 그대로), 삭제.
* **게시판 관리**: 목록(이름 링크와 시스템 꼬리표, 표시 순서, 글 등록 권한 꼬리표, 게시글 수)에는 입력칸이 없다. "게시판 신설" 버튼.
  설정 팝업(제목은 게시판 이름): 게시글 수와 게시판 보기 링크, 이름, 표시 순서, 관리자만 등록, 저장, 삭제(시스템 게시판은 삭제 대신 안내).
  설정 입력 오류는 이전처럼 목록 위에 "'이름' 게시판을 저장하지 못했습니다" 로 보이지 않고 팝업 안에 입력 값과 함께 보인다.
* 목록 아래 안내 문구 "목록에서 항목을 누르면 관리 창이 열립니다." (`admin.listHint`)를 세 화면에 둔다.
* 좁은 화면: 관리 화면의 표가 화면보다 넓으면 **카드 안에서 옆으로 스크롤**한다. (`.gc-admin .gc-settings-body > .gc-card { overflow-x: auto }`)
  화면 전체가 넓어지면 휴대폰 브라우저가 화면 틀(layout viewport)을 넓혀서 가운데 놓인 팝업이 보이는 영역 밖으로 밀렸다. (390px 폭에서 확인)
* 문구 키: 추가 `common.dialog.close`, `admin.listHint`, `admin.users.profile.title`, `admin.repos.create`, `admin.boards.col.*`,
  `admin.boards.write.*`, `admin.boards.delete.title/help/submit`. 삭제 `admin.users.backToList`, `admin.repos.backToList`, `admin.repos.manage`,
  `admin.boards.field.boardName`, `admin.boards.field.adminOnlyShort`, `admin.boards.delete`, `admin.boards.error.saveFailed`.

-------------------------------------------------------------

# 3. 사용자 확인 사항

* **README 의 표 렌더링**: 사용자가 2026-11-30 에 확장 라이브러리 추가를 승인했다. 배포 JAR 의 클래스는 major 51 이며,
  확장의 라이선스 원문은 기존 `licenses/commonmark-java-LICENSE.txt` 와 일치한다. LICENSE, NOTICE 와 두 README 에 반영했다.
* **게시글의 외부 이미지**: 사용자가 2026-11-30 에 현재처럼 허용하도록 결정했다.
* 단계 10 의 네 가지 (2026-11-30) → 초기설정 뒤 `-p` 는 그 실행에만 우선 적용(저장 안 함), 쓸 수 없는 인증서는 기동 중단과 콘솔 출력,
  HTTP→HTTPS 전환 기능 없음, 인증서는 백업하지 않음 (1.7 절)
* 토큰 저장 방식 → 평문 저장, 언제든 조회 가능 (1.2 절)
* HTTP 서버 구현 방식 → 직접 구현 (1.1 절)
* AGENTS.md 문구 정리 → 사용자가 직접 수정함 (저장소 생성 항목 수, credential.helper 문구, 서드파티 라이선스 범위, 라이선스 제한 추가)

-------------------------------------------------------------

# 4. 설계 개요

## 4.1 패키지 구조
기본 패키지: `org.duckdns.hjow.gitcafe` (pom.xml 의 groupId 기준). 소스는 `src/main/java` 아래에 있다.
| 패키지 | 역할 | 상태 |
|---|---|---|
| `(기본)` | 메인 클래스 `GitCafe` (기동/종료), 실행 환경 `GitCafeContext` (설정, DB, 로그, 세션, 로그인 등 공유 객체) | 구현됨 |
| `.config` | `GitCafeHome`(경로), `ServerConfig`(properties), `StartupOptions`(기동 인자), `ServerTls`와 `PemKey`(인증서·키), `SettingKey` + `DbSettings`(DB 설정), `InitialSetup`(초기설정) | 구현됨 |
| `.db` | `Database`(H2 연결 풀, `execute`/`inTransaction`), `Schema`(DDL), DAO(`UserDao`, `LoginFailDao`, `BoardDao`, `PostDao`, `RepoDao`, `RepoPermDao`, `TokenDao`, `LogDao`)와 행 객체(`User`, `Board`, `Post`, `RepoInfo`, `RepoPermission`, `LogEntry`), `PermType`, `LogSearch`(로그 검색 조건) | 구현됨 |
| `.repo` | `RepoRole`(역할), `RepoAccess`(권한 판정), `RepoService`(저장소 생성/삭제: DB + 디렉토리), `RepoPermissions`(권한 부여, 소유자 변경 규칙), `RepoException` | 구현됨 |
| `.log` | `LogSetup`, `LogFormatter`, `ConsoleLogHandler`(파일/콘솔 로그), `DbLogger`, `LogType`, `LogLevel`(DB 로그) | 구현됨 |
| `.http` | HTTP/1.1 서버. 아래 "HTTP 패키지 사용법" 참고 | 구현됨 |
| `.auth` | `PasswordHasher`, `SecureTokens`(난수, 상수 시간 비교), `SessionManager`/`Session`, `LoginGuard`(차단), `LoginService`(로그인 판정) | 구현됨 |
| `.web` | `WebApplication`(조립), `WebDispatcher`(공통 헤더, 필터, 오류 처리), `ErrorPages`, `Layout`(화면 틀, 네비게이션 바), `Web`(요청 도우미), `Paging`(쪽 나누기), 화면 필터(`SetupFilter`, `SessionFilter`, `LoginRequiredFilter`, `AdminFilter`, `CsrfFilter`), `HomeHandler` | 구현됨 |
| `.web.auth` | `SetupHandler`, `LoginHandler`, `LogoutHandler` | 구현됨 |
| `.web.account` | `ProfileHandler`(정보수정, 비밀번호, 토큰), `GitSetupGuide`(셸별 git 설정 명령) | 구현됨 |
| `.web.repo` | `RepoCreateHandler`(생성), `RepoViewHandler`(저장소 페이지, 폴더, 파일, 이미지 원본), `RepoSettingsHandler`(사용자 관리, 삭제), `RepoPermissionView`(권한 목록 HTML), `RepoPages`(공통) | 구현됨 |
| `.web.board` | `BoardHandler`(게시판 목록, 게시글 읽기/쓰기/수정/삭제) | 구현됨 |
| `.web.admin` | `AdminPages`(관리 화면 틀, 공통, 레이어 팝업), `AdminUserHandler`(사용자 관리), `AdminRepoHandler`(저장소 관리), `AdminBoardHandler`(게시판 관리), `AdminSettingsHandler`(기본 설정), `AdminLogHandler`(로그 조회) | 구현됨 |
| `.web.git` | `GitAuthFilter`(Basic 인증), `GitHttpHandler`(권한, 참조 광고, upload-pack, receive-pack) | 구현됨 |
| `.web.view` | `Template`, `Values`(값 맵), `PageRenderer`(레이아웃), `Html`(이스케이프), `Markdown` | 구현됨 |
| `.util` | `IoUtil`, `Validators`(입력 규칙), `Dates`(날짜 표시), `Sizes`(크기 표시) | 구현됨 |
| `.git` | `GitEnvironment`(JGit 실행 환경), `RepoStorage`(bare 저장소 디렉토리), `RepoBrowser`(HEAD 의 폴더/파일 읽기) | 구현됨 |

DB 작업은 DAO 의 static 메소드에 연결을 넘겨 호출한다: `User u = database.execute(conn -> UserDao.findByUserId(conn, id));`
여러 작업을 한 트랜잭션으로 묶으려면 `database.inTransaction(conn -> { ...; return null; })` 를 쓴다. (예외가 나면 롤백)

화면 HTML 은 외부 템플릿 엔진 없이, 클래스패스의 HTML 조각 파일에 값을 치환하는 단순 방식으로 만든다.
CSS/JS 는 클래스패스 정적 리소스로 넣는다. (외부 CDN 사용 안 함)

### HTTP 패키지 사용법 (새 화면을 추가할 때)
1. `HttpHandler` 를 구현한 핸들러 클래스를 `.web` 아래에 만든다. 요청별 상태는 필드에 두지 않는다.
2. `WebApplication.registerRoutes` 에 주소를 등록한다.
   * `router.get("/repo/{id}", handler)` : `{id}` 는 조각 하나를 받는 변수 → `request.getPathVariable("id")`
   * `router.get("/repo/{id}/tree/{path*}", handler)` : `{path*}` 는 뒤의 경로 전체를 받는다. (비어 있을 수 있음)
   * 여러 패턴이 맞으면 고정 조각이 많은 쪽이 우선한다. (`/repo/new` 가 `/repo/{id}` 보다 우선)
3. 값 읽기: `getQueryParam`, `getFormParam`(POST 폼), `getCookie`, `getHeader`, `getRemoteAddress`, `getHost`
4. 응답: `response.sendHtml(pageRenderer.render("제목", 내용HTML))`, `response.redirect("/주소")`,
   길이를 모르는 큰 응답은 `response.getOutputStream()` (자동으로 chunked 전송)
5. 오류로 끝내기: `throw new HttpException(HttpStatus.FORBIDDEN, "안내 문구")` → 공통 오류 화면이 나간다.
6. 모든 요청에 적용할 처리는 `HttpFilter` 로 만들어 `WebApplication.registerFilters` 에 순서대로 등록한다.
   필터가 로그인 사용자를 확인하면 `request.setAttribute(WebDispatcher.ATTR_USER_ID, 사용자ID)` 를 넣어 둔다. (오류 로그에 사용자 ID 가 남는다)
7. Location 헤더 등 헤더 값에는 ASCII 만 쓸 수 있다. 한글 경로는 `UrlCodec.encodePath` 로 인코딩한다.

## 4.2 DB 스키마 (구현됨: `Schema.java`)
정확한 정의는 `Schema.java` 의 DDL 을 기준으로 한다. 테이블은 초기설정 때 `Database.createSchema()` 로 만든다.
| 테이블 | 주요 컬럼 |
|---|---|
| `GC_USER` | USER_NO(PK, 자동 증가), USER_ID(UQ), NICKNAME(UQ), EMAIL(UQ, NULL 허용), PW_HASH, PW_SALT, PW_ITERATIONS, IS_MASTER, IS_LOCKED, CREATED_AT, UPDATED_AT |
| `GC_TOKEN` | USER_NO(PK/FK, 사용자 삭제 시 함께 삭제), TOKEN(평문, UQ), ISSUED_AT |
| `GC_LOGIN_FAIL` | FAIL_NO(PK), USER_ID, CLIENT_IP, FAILED_AT |
| `GC_REPO` | REPO_NO(PK), REPO_ID(UQ), NAME, DESCRIPTION, OWNER_NO(FK, 소유 저장소가 있으면 사용자 삭제 불가), CREATED_AT |
| `GC_REPO_PERM` | REPO_NO(FK), USER_NO(FK), PERM_TYPE(READ/PUSH), CREATED_AT, PK(REPO_NO, USER_NO). 저장소나 사용자 삭제 시 함께 삭제 |
| `GC_BOARD` | BOARD_NO(PK), NAME, SORT_ORDER, ADMIN_ONLY_WRITE, IS_SYSTEM, CREATED_AT |
| `GC_POST` | POST_NO(PK), BOARD_NO(FK, 게시판 삭제 시 함께 삭제), TITLE, CONTENT(CLOB), AUTHOR_NO(사용자 삭제 시 NULL), CREATED_AT, UPDATED_AT |
| `GC_SETTING` | SETTING_KEY(PK), SETTING_VALUE |
| `GC_LOG` | LOG_NO(PK), LOG_TYPE, LOG_LEVEL(INFO/WARN/ERROR), USER_ID, CLIENT_IP, MESSAGE(최대 1000자), DETAIL(CLOB), CREATED_AT |

* 이메일의 "NULL 은 마스터만 허용" 규칙은 DB 제약이 아니라 입력 검증(단계 3, 8)에서 지킨다.
* 초기설정 완료 여부는 `GC_USER` 에 `IS_MASTER = TRUE` 인 행이 있는지로 판정한다. (단계 3 에서 구현)

## 4.3 웹 URL (초안)
| URL | 화면 |
|---|---|
| `/setup` | 초기설정 (초기설정 전에는 모든 요청을 이곳으로 보냄) |
| `/login`, `/logout` | 로그인 / 로그아웃 |
| `/` | 로그인 직후 화면 (공지사항 최상위 게시글) |
| `/repo/new` | 저장소 생성 |
| `/repo/{고유ID}` , `/repo/{고유ID}/tree/{경로}`, `/repo/{고유ID}/blob/{경로}` | 저장소 페이지, 폴더, 파일 |
| `/repo/{고유ID}/raw/{경로}` | 이미지 원본 (README 의 상대 경로 이미지용, 이미지 확장자만) |
| `/repo/{고유ID}/settings` (→ users), `/settings/users` (POST `/users/add`, `/users/update`, `/users/remove`), `/settings/delete` (GET 확인, POST 삭제) | 저장소 설정 |
| `/me` (POST `/me/profile`, `/me/password`, `/me/token`) | 정보수정 |
| `/logout` (POST 만) | 로그아웃 |
| `/board/{게시판번호}` (`?page=`), `/board/{게시판번호}/new`, `/board/{게시판번호}/{글번호}`, `/{글번호}/edit`, POST `/{글번호}/delete` | 게시판 목록, 글쓰기, 글 보기, 수정, 삭제 |
| `/me` | 정보수정 |
| `/admin` (→ users), `/admin/users` (POST `/new`), `/admin/users/{일련번호}` (목록 + 관리 팝업. POST `/profile`, `/password`, `/token/revoke`, `/lock`, `/unlock`, `/delete`) | 관리 > 사용자 관리 |
| `/admin/repos`, `/admin/repos/{고유ID}` (목록 + 관리 팝업. POST `/owner`, `/users/add`, `/users/update`, `/users/remove`, `/delete`) | 관리 > 저장소 관리 |
| `/admin/boards` (POST `/new`), `/admin/boards/{게시판번호}` (목록 + 설정 팝업. POST `/edit`, `/delete`) | 관리 > 게시판 관리 |
| `/admin/settings` (POST 실행 중 설정, POST `/server` 기동 설정) | 관리 > 기본 설정 |
| `/admin/logs` (`?type=&level=&from=&to=&q=&page=`), `/admin/logs/{로그번호}` | 관리 > 로그 조회 |
| `/git/{고유ID}.git/...` | Git Smart HTTP |
| `/static/...` | CSS/JS |

-------------------------------------------------------------

# 5. 진행 상황

## 단계 0. 준비
- [x] 요구사항 검토 및 구현 가능성 확인
- [x] 결정사항 정리, PROGRESS.md 작성
- [x] 미결정 사항 사용자 확인
- [x] 라이브러리별 Java 8 지원 버전 및 라이선스 확인 (2.1 절)
- [x] pom.xml 정비 (`release 8`, 의존성 추가, shade 플러그인으로 실행 jar 생성)
- [x] LICENSE 작성 (Apache License 2.0 본문 + 서드파티 라이선스 고지), NOTICE 작성, `licenses/` 에 라이선스 전문 배치
- [x] .gitignore 정비

## 단계 1. 기반 (설정 / DB / 로그)
- [x] `~/.gitcafe` 경로 관리, 하위 디렉토리 생성
- [x] `gitcafe.properties` 읽기/쓰기 (포트, 바인딩 주소)
- [x] H2 연결 관리 (파일 DB, 종료 시 정상 close)
- [x] 스키마 생성 DDL (실행은 단계 3 의 초기설정에서 `Database.createSchema()` 호출)
- [x] 파일 로그 설정 (`java.util.logging`, `~/.gitcafe/logs`)
- [x] DB 로그 기록기 (유형별, 기록 실패 시 재시도 없음), 보관 기간 지난 로그 정리
- [x] DB 설정 읽기/쓰기 (`DbSettings`, 메모리 캐시)
- [x] 메인 클래스, 종료 훅

## 단계 2. HTTP 서버
- [x] 요청 파싱 (요청 라인, 헤더, Content-Length, chunked, gzip 본문, Expect: 100-continue)
- [x] 응답 작성 (상태 코드, 헤더, 고정 길이 / chunked 스트리밍)
- [x] keep-alive, 스레드 풀, 타임아웃, 크기 상한
- [x] 라우터 (경로 패턴, 메소드), 필터
- [x] 쿼리/폼 파싱 (UTF-8), 쿠키 읽기/쓰기, 리다이렉트
- [x] 정적 리소스 제공
- [x] HTML 레이아웃/템플릿 조립, HTML 이스케이프 유틸
- [x] 공통 오류 화면 (403, 404, 500) 및 ERROR 로그 연동

## 단계 3. 인증 / 세션 / 초기설정
- [x] 비밀번호 해시 (PBKDF2WithHmacSHA256 + salt)
- [x] 세션 관리 (메모리, 만료 시간 설정 반영)
- [x] CSRF 토큰 발급/검증
- [x] 초기설정 화면 및 처리 (테이블 생성, 마스터 계정 생성, 기본 게시판 생성, 기본 설정값 저장)
- [x] 로그인 / 로그아웃
- [x] 로그인 실패 기록 및 ID 기준, IP 기준 차단 (설정값 반영)
- [x] 잠긴 사용자 로그인 차단
- [x] AUTH 로그 기록

## 단계 4. 대시보드 공통 / 정보수정
- [x] 공통 레이아웃 (상단 네비게이션 바: 닉네임, 로그아웃, 1레벨 메뉴, 2레벨 펼침)
- [x] 저장소 2레벨 메뉴 (`소유자닉네임/저장소이름`)
- [x] 커뮤니티 2레벨 메뉴 (게시판 목록)
- [x] 관리 메뉴 (마스터에게만 표시, 서버에서도 접근 차단)
- [x] 로그인 직후 화면 (공지사항 최상위 게시글, 없으면 빈 공간)
- [x] 정보수정 (닉네임, 이메일, 비밀번호 변경 및 검증)
- [x] 토큰 발급/재발급/조회 (평문 저장, 1.2 절)
- [x] git 설정 안내 표시 (1.5 절의 명령, 사용자 값 채움, bash/PowerShell 용과 cmd 용)

## 단계 5. 저장소 (웹)
- [x] 입력 검증 (고유ID, 이름, 설명 규칙)
- [x] 저장소 생성 (DB 등록 + JGit bare 저장소 생성, 실패 시 정리)
- [x] 권한 판정 공통 로직 (소유자 / READ / PUSH / 마스터)
- [x] 저장소 페이지 (제목, 설정 버튼, 루트 파일 목록, clone 주소, README.md 렌더링)
- [x] 폴더 진입, 파일 내용 보기 (바이너리/대용량 처리, 경로 검증)
- [x] 빈 저장소 처리
- [x] 저장소 설정 > 사용자 관리 (목록, 권한 변경, 권한 철회, 추가)
- [x] 저장소 설정 > 저장소 삭제 (확인 후 DB 및 디렉토리 삭제, 로그인 직후 화면으로 이동)

## 단계 6. Git Smart HTTP
- [x] Basic 인증 (ID + 토큰), 잠금/토큰 무효 확인, 1.5 절의 응답 규칙
- [x] `info/refs` 광고 (upload-pack, receive-pack)
- [x] `git-upload-pack` (clone / fetch / pull)
- [x] `git-receive-pack` (push, 권한 확인)
- [x] GIT 로그, git 인증 실패 AUTH 로그 기록
- [x] 실제 git 클라이언트 테스트: clone, push, pull, 빈 저장소 첫 push, 권한 없는 push 거부, 대용량 push (chunked)
- [x] credential.helper 안내 명령을 bash, PowerShell 5.1·7.6, cmd 에서 실제 clone / push 로 확인

## 단계 7. 커뮤니티 (게시판)
- [x] 게시판 목록 (페이징)
- [x] 게시글 읽기 / 쓰기 / 수정 / 삭제 (권한 확인)
- [x] 관리자만 등록 허용 설정 반영
- [x] Markdown 렌더링 (HTML 원문 차단)

## 단계 8. 관리
- [x] 사용자 관리: 목록, 생성, 수정(비밀번호 포함), 토큰 무효화, 잠금/해제, 삭제(소유 저장소 확인)
- [x] 저장소 관리: 전체 목록, 삭제, 소유자 변경, 사용자 추가(권한 허용)
- [x] 게시판 관리: 목록, 신설, 삭제(시스템 게시판 제외), 설정 변경
- [x] 기본 설정: 로그인 차단 기준, 세션 만료, 로그 보관 기간, 포트/바인딩 주소(재시작 안내)
- [x] 로그 조회: 유형/기간/키워드 필터, 페이징, 상세 보기
- [x] ADMIN 로그 기록

## 단계 8-A. 추가 요구사항 (1.6 절, 2026-11-30)
- [x] 다국어 기반: 언어 판정 필터, 문구 묶음, 템플릿 `{{#키}}`, 상단 바 언어 선택(localStorage 저장)
  * `i18n` 패키지(`Lang`, `Msg`, `Messages`), `LanguageFilter`(필터 맨 앞), `Web.lang/t/label/reloadUrl`, `HttpException.localized`,
    `Validators`/`RepoPermissions`/`RepoException` 은 `Msg` 를 돌려준다. 공통(상단 바, 오류 화면, 쪽 이동, 입력 검증), 처음 화면, 게시판은 번역을 마쳤다.
  * 검사: 단위(언어 판정 4, 자리 값, 없는 키, 두 언어 키 목록 일치, 영어 묶음에 한글 없음), 웹 `stage_i18n()`
- [x] 화면 문구 영어/한국어 전환 (모든 화면, 오류 화면, git 응답 문구)
  * 영역별 문구 묶음: common, board, repo, git, account, auth, admin (두 언어의 키 목록이 같음을 단위 검사로 확인)
  * 영역 3개(관리, 저장소+git, 정보수정+로그인)는 하위 에이전트 3개가 나눠 옮겼고, 한국어 화면은 이전과 글자 하나까지 같다. (기존 웹 검사 전부 통과)
  * 영어 복수형을 피하려고 일부 문구는 "Posts: {0}" 같은 형태로 썼다. 1개/여러 개가 다른 문구는 키를 나눴다. (한국어 값은 같음)
  * 문구 안에 HTML(링크, `<code>`, `<strong>`)이 들어가는 곳은 문구를 먼저 이스케이프한 뒤 자리에 HTML 을 넣는 도우미
    (`RepoPages.tHtml`, `AdminPages.html`, `ProfileHandler.withHtml`)를 쓴다. 저장소 이름 같은 값은 그 전에 이스케이프한다.
  * 정보수정의 git 설정 명령: 영어 화면은 자리 표시를 `{token}`, `{email}`, `{nickname}`, `{repositoryId}` 로 쓴다.
    (`GitSetupGuide.commands(Lang, ...)`. 기존 메소드와 상수는 한국어 결과 그대로)
  * git 응답: `Accept-Language` 를 따른다. 실제 git 클라이언트에서 `LANGUAGE=en` 이면 `remote: The repository could not be found.`,
    `LANGUAGE=ko` 이면 `remote: 저장소를 찾을 수 없습니다.` 가 나오는 것을 확인했다. (git 은 401 의 본문은 보여주지 않는다)
  * 검사: 웹 `stage_i18n_sweep()` 이 영어로 모든 화면(GET 22, 오류 4, 일반 사용자 4), 입력 오류 POST 11, 안내 문구 4, 로그인 실패,
    git 응답 3종 x 3언어, 실제 git 2를 열어 사용자 데이터 외에 한글이 없는지 확인한다. 실행 jar 검사는 초기설정 화면을 영어로 확인한다.
- [x] 백업/복원 도구와 sh, bat 스크립트
  * `src/main/scripts/` 의 스크립트 4개를 `mvn package` 때 `target/` 에 복사한다. (maven-resources-plugin 의 copy-resources)
  * 검사 `run-backup-test.sh`: 실행 중 거부(백업, 복원), 경로 인자/표준 입력, 덮어쓰기 거절과 `--yes`, zip 구성, `.gitcafe` 삭제 후 복원하고
    다시 띄워 로그인/저장소/README/공지/git clone 확인, 확인 거절, `.bat` 으로 백업과 복원(이전 데이터 보관), 잘못된 파일 4종, 영어 안내, 사용법 오류

## 단계 9. 마무리 / 검증
- [x] 모든 클래스, 필드, 상수, 생성자, 메소드의 한국어 javadoc 점검
  * `javadoc -private -Xdoclint:all` 경고 0건 (테스트 코드 포함). 주석 1,445개 중 한글이 없던 1개(`GitSetupGuide.Shell.BASH`)를 고쳤다.
- [x] `com.sun` 패키지 미사용 점검
  * 소스에 `com.sun` 이 없고, 실행 jar 의 GitCafe 클래스 170개의 상수 풀(`javap -v`)에도 `com/sun` 참조가 없다.
- [x] Java 8 런타임 구동 테스트 (`C:\Program Files\Java\jdk1.8.0_202` 등)
  * JDK 8 로 `mvn package` 빌드 성공. Java 8 에서 단위 63개, 웹 521개, 기반/HTTP 통합 검사(60초 본문 대기 포함) 모두 통과.
  * 실행 jar 검사(`run-jar-test.sh`, 새로 추가)로 `java -jar` 기동, 초기설정, git clone/push, 재기동 후 데이터 유지까지 통과.
  * 다국어, 백업/복원, 보안 수정 뒤에 다시 확인: JDK 8 빌드, 단위 71개, 웹 611개, 실행 jar, 백업/복원, 기반/HTTP 통합(60초 대기 포함) 모두 통과.
- [x] 최신 Java 런타임 구동 테스트 (1.6 절: 작업 PC 의 최신 Java. 이 PC 는 Java 25. 원래 항목은 "Java 21 런타임 구동 테스트")
  * Zulu 25 로 빌드(`--release 8`)하고 단위 71개, 웹 611개, 실행 jar, 백업/복원, 기반/HTTP 통합 검사가 모두 통과했다. (2026-11-30)
  * 이 PC 에는 Java 21 이 없다. 공식 JRE 를 임시로 내려받는 방법은 권한 검사에서 막혀, 사용자 결정에 따라 최신 Java 로 대신했다.
- [x] `~/.gitcafe` 삭제 후 재기동 시 초기설정 화면이 나오는지 확인
  * `run-jar-test.sh` 4번 단계: 데이터가 있는 `.gitcafe` 를 통째로 지우고 다시 띄우면 모든 화면이 `/setup` 으로 가고 git 주소는 503, 저장소 디렉토리는 비어 있다.
    (시험 포트를 쓰려고 `gitcafe.properties` 하나만 다시 만든다)
- [x] 보안 점검 (XSS, CSRF, 경로 조작, 권한 우회, 차단 우회)
  * 단계 7, 8 코드를 하위 에이전트가 따로 검토했다. 높음 등급은 없었고, 아래를 고쳤다. (웹 검사 `stage_security()`)
    * (중간) 관리 > 사용자 관리에서 **마스터가 자기 비밀번호를 현재 비밀번호 확인 없이 바꿀 수 있었다.** 훔친 세션으로 계정을 빼앗을 수 있으므로
      본인 화면에는 폼 대신 정보수정(현재 비밀번호 확인, 오입력 차단 적용)으로 가는 안내를 보여주고, 요청이 와도 정보수정으로 보낸다.
    * (낮음) `MASTER` 뒤에 폭 없는 공백, 줄바꿈 없는 공백, 전각 글자 등으로 마스터처럼 보이는 닉네임 → 일반 공백이 아닌 공백과 서식 문자를 거부하고,
      NFKC 로 정규화한 값도 MASTER 와 비교한다.
    * (낮음) 관리자가 비밀번호를 바꿔도 git 토큰은 그대로였다 → 비밀번호 폼에 "Git 토큰도 무효화" 선택 칸(처음에 선택됨)을 두었다.
    * (낮음) 로그인 ID 칸에 잘못 붙여 넣은 비밀번호가 로그(로그 조회 화면)에 남았다 → 없는 ID 는 ID 형식에 맞을 때만 그대로, 아니면 길이만 남긴다.
    * (참고) 사용자를 지우고 같은 ID 로 다시 만들면 예전 오입력 기록이 남았다 → 삭제할 때 그 ID 의 오입력 기록도 지운다.
    * (참고) 잠긴 사용자를 저장소 소유자로 지정할 수 있었다 → 거부한다.
  * 게시글 Markdown 의 외부 이미지는 사용자 결정에 따라 허용한다. (3 절)
  * 확인한 것: 모든 상태 변경은 POST + CSRF, 화면 값은 모두 이스케이프(템플릿 `{{}}`/`{{#}}`, `Html.escape`), SQL 은 모두 PreparedStatement,
    경로 변수와 저장소 고유ID 형식 검사, 권한 규칙(2.11, 2.12 절), 잠금/삭제/비밀번호 변경 시 세션 종료, 토큰과 비밀번호는 로그에 없음.
- [x] 사용 안내 문서 (README.md: 빌드, 실행, git 설정 방법)
  * 두 언어판(README.md, README.ko.md)을 같은 내용으로 갱신했다: 현재 상태(모든 기능 구현), 게시판/관리 기능 설명,
    "처음 사용하기" 순서, 관리 화면에서 포트를 바꾸는 방법, 검사 스크립트 실행 방법, 테스트한 런타임.
  * (다국어 구현 뒤 다시 고침) 영어판의 메뉴 이름은 영어 화면 이름으로 바꾸고, 기본 게시판 이름(공지사항, 자유 게시판)은 데이터라 한국어로 남는다는 것,
    로그 문구는 한국어로 기록된다는 것, 관리자 비밀번호 변경의 토큰 무효화 선택과 마스터 본인 비밀번호 규칙, 보안 참고 사항(토큰 평문 저장 등),
    데이터 폴더의 jgit.config / trash / before-restore, 백업 도구의 안내 언어와 종료 코드를 두 언어판에 넣었다.
  * 테스트한 런타임은 지금 확인된 Java 8, Java 25 로 적었다. Java 21 검사를 하면 두 언어판에 Java 21 을 추가한다.

## 단계 10. 기동 매개변수와 HTTPS (1.7 절, 2.15 절)
- [x] 명령줄 매개변수 해석 (`-p`/`--port`, `-h`/`--help`), 잘못된 값은 사용법 출력 후 종료 코드 2
- [x] 초기설정 전이면 매개변수 포트로 기동하고 `gitcafe.properties` 에 저장, 초기설정 뒤에는 그 실행에만 매개변수 포트 사용(저장 안 함)
- [x] `ServerConfig`: SSL 항목 읽기, 저장할 때 다른 항목(SSL, 주석) 보존
- [x] 인증서 불러오기: 키 저장소(PKCS12, JKS), PEM(인증서, 개인키 PKCS#8/PKCS#1/EC, 중간 인증서), 쓸 수 없으면 문제를 콘솔에 출력하고 기동 중단
- [x] HTTPS 서버 (`SSLServerSocket`, TLS 1.2 이상), 만료 인증서 경고
- [x] https 반영: clone 주소, 정보수정 git 설정 명령과 자체 서명 인증서 안내, 쿠키 `Secure`, 기본 설정 화면의 SSL 상태(읽기 전용), 화면 문구 두 언어
- [x] 검사: keytool/openssl 로 시험 인증서(PKCS12, PEM) 만들기, 매개변수 포트(초기설정 전 저장, 초기설정 뒤 그 실행에만),
      HTTPS 로 웹 화면과 git clone/push, 잘못된 인증서의 기동 중단과 콘솔 출력, 백업에 인증서가 들어가지 않음, Java 8 / 최신 Java
- [x] 문서: README 두 언어판(실행 매개변수, HTTPS 설정, 보안 참고 사항, 인증서는 백업되지 않는다는 점), PROGRESS 인수인계
- [x] 사용자 승인 사항: 저장소 README 의 GFM 표 렌더링과 라이선스 고지 갱신, 게시글 외부 이미지 허용 유지

## 단계 11. 실행 스크립트와 라이선스 바닥글 (1.8 절, 2.16 절)
- [x] 배포용 `run.sh` 및 `run.bat` 추가, 기동 매개변수와 종료 코드 전달
- [x] 공통 바닥글과 라이선스 레이어 팝업, GitCafe 및 의존 라이브러리 라이선스 원문
- [x] 배포 형태의 실행 스크립트와 브라우저 동작 확인, README 두 언어판과 인수인계 갱신

## 단계 12. 기본 포트와 관리 화면 레이어 팝업 (1.9 절, 2.17 절)
- [x] 기본 포트를 8080 에서 9905 로 변경 (`ServerConfig.DEFAULT_PORT`, 기반 검사, javadoc 예시, README 두 언어판)
- [x] 레이어 팝업 공통 틀: 생성 버튼으로 열기, 항목 주소로 들어오면 자동으로 열기, 항목을 누르면 불러와 열기, 닫으면 목록 주소로 되돌리기
- [x] 사용자 관리: 생성 팝업, 목록에서 사용자를 누르면 관리 팝업 (정보, 비밀번호, 토큰, 잠금, 소유 저장소, 삭제)
- [x] 저장소 관리: 저장소 생성 화면 링크 버튼, 목록에서 저장소를 누르면 관리 팝업 (정보, 소유자 변경, 사용자 권한, 삭제)
- [x] 게시판 관리: 생성 팝업, 목록의 설정 칸을 없애고 게시판을 누르면 설정 팝업 (이름, 표시 순서, 관리자만 등록, 삭제)
- [x] 좁은 화면: 관리 화면의 넓은 표는 카드 안에서 옆으로 스크롤 (팝업이 휴대폰 화면 밖으로 밀리지 않게)
- [x] 검사: 웹 검사(Java 8, 최신 Java), 실제 브라우저 검사(`browser_test.mjs`, 새로 추가). 문서: README 두 언어판, PROGRESS 인수인계

-------------------------------------------------------------

# 6. 임시 인수인계 사항

다음 작업자가 바로 이어서 작업할 수 있도록 현재 상태와 주의사항을 적는다. 작업할 때마다 최신 상태로 고친다.

## 6.1 현재 상태 (2026-12-01, 단계 0 ~ 12 완료)
* **단계 12 를 완료했다. (1.9 절, 설계는 2.17 절)**
  * 기본 포트는 9905 이다. (`ServerConfig.DEFAULT_PORT`. 관리 > 기본 설정의 포트 안내 문구도 이 값을 쓴다)
  * 관리 > 사용자/저장소/게시판 관리는 목록만 보여 주고, 생성 폼은 생성 버튼으로 여는 팝업, 수정은 목록에서 항목을 눌러 여는 팝업에서 한다.
    저장소 관리의 생성 버튼은 `/repo/new` 링크이다.
  * 검사 결과: Java 8(1.8.0_202)과 Java 26(Zulu 26.0.0)에서 각각 단위 71개, 웹 632개 통과. 기반/HTTP 통합 검사 통과(Java 21, 기본 포트 9905 확인).
    새 브라우저 검사(`browser_test.mjs`, headless Edge) 32개 통과 (GitCafe 를 Java 8, Java 21 로 띄워 각각 확인). javadoc 경고 0건.
  * 브라우저 검사가 확인하는 것: 생성 버튼과 Esc/닫기 버튼, 입력 오류 때 자동으로 열림, 줄의 빈 곳이나 ID 링크를 누르면 화면을 다시 읽지 않고 팝업이 열림,
    주소 표시줄과 다시 열 주소의 바뀜, 팝업 안 작업 뒤 같은 팝업에 결과 안내, 팝업을 내려도 제목 줄 유지, 390px 폭에서 팝업이 보이는 영역 안에 있음,
    스크립트 오류와 CSP 위반 없음. 화면 사진은 `target/browser-work/shots` 에 남는다.
* AGENTS.md 의 기능과 1.6 절의 추가 요구사항(영어/한국어 화면, 백업/복원 스크립트)을 구현하고 검증했다.
  * 화면 언어: 브라우저 언어 설정 → 상단 바 언어 선택(localStorage 저장). 설계는 2.13 절, 문구는 `i18n/*.properties`.
  * 백업/복원: `target/gitcafe-backup.sh|.bat`, `gitcafe-restore.sh|.bat` (GitCafe 를 종료한 뒤 실행). 설계는 2.14 절.
  * 보안 점검 결과와 수정 내용은 단계 9 체크리스트에 있다.
* **단계 10을 완료했다.** 초기설정 전에는 성공적으로 연 포트를 첫 요청 전에 저장한다. 초기설정 뒤에는 그 실행의 포트만 바뀐다.
  `ServerTls` 가 설정을 검증하며, `HttpServer` 는 HTTPS 요청을 기존 HTTP 파서에 전달한다.
  백업은 설정 파일을 보존하고 인증서, 키 저장소와 개인키는 저장소 디렉토리 안에 있더라도 제외한다.
  * `startup_test.py` 를 Java 8(1.8.0_202)과 Java 25 에서 실행해 포트 옵션, JKS/PKCS12/RSA PKCS#8·PKCS#1/EC SEC1, 중간 인증서,
    TLS 1.1 거부, HTTPS clone/push, 양쪽 언어 화면, 쿠키, 잘못된 인증서 설정의 기동 중단, 만료 경고, 백업 제외를 확인했다.
  * README 의 GFM 표는 승인된 확장으로 처리하며 표 안의 상대 링크도 웹 검사에서 확인한다. 게시글의 외부 이미지 허용은 유지한다.
* **단계 11을 완료했다.** Maven 이 배포 JAR 옆에 두 실행 스크립트를 복사한다. `LicenseHandler` 는
  배포물의 `META-INF/LICENSE` 와 `META-INF/licenses/` 에서 허용된 라이선스 문서만 제공한다.
  * 다른 작업 디렉토리에서 실행 스크립트의 HTTPS 기동, `-p` 전달, 도움말과 잘못된 옵션의 종료 코드를 확인했다.
  * Chrome 에서 로그인한 대시보드의 바닥글, 라이선스 6개 문서 선택, 닫기 버튼과 Esc, 모바일 폭, 브라우저 언어 저장과 HTTPS 언어 쿠키를 확인했다.
  * Java 8과 Java 25에서 각각 단위 검사 71개와 웹 검사 616개가 통과했다. 배포 JAR, 백업/복원, 기반/HTTP 통합 검사도 통과했다.
    한국어 Javadoc 검사 경고는 0건이다.
  * **커밋 규칙 (사용자 지정, 2026-11-30)**: 작업 단위(체크리스트 항목 또는 그 묶음)가 끝날 때마다 "5. 진행 상황" 에 완료 표시를 하고 바로 커밋한다.
    커밋 메시지는 "단계 N: 작업 내용" 형식이고, 단계의 마지막 작업이면 "단계 N 완료: ..." 로 쓴다.
  * 게시판(`/board/...`)에서 글 목록(쪽 나누기), 읽기, 쓰기, 수정, 삭제를 할 수 있다. 정해진 사항은 2.11 절에 있다.
  * 관리 > 사용자 관리, 저장소 관리, 게시판 관리, 기본 설정, 로그 조회가 동작한다. 정해진 사항은 2.12 절에 있다.
  * "준비 중" 화면(`ComingSoonHandler`)은 모두 실제 화면으로 바꾸고 클래스를 지웠다.
  * 처음 실행하면 모든 화면이 `/setup` 으로 가고, 마스터 관리자(ID, 비밀번호)를 만들면 `/login` 으로 간다.
  * 로그인하면 상단 바(메뉴 5개, 닉네임, 로그아웃)와 공지사항(시스템 게시판의 최근 글, 없으면 빈 공간)이 나온다.
  * 정보수정(`/me`)에서 닉네임, 이메일, 비밀번호를 바꾸고 git 토큰을 발급/재발급하며, 셸별 git 설정 명령을 복사할 수 있다.
  * 저장소를 만들고(`/repo/new`), 저장소 페이지에서 파일과 폴더, README 를 보고, 설정에서 사용자 권한을 주거나 저장소를 지울 수 있다.
  * 저장소 페이지에 표시되는 `/git/{고유ID}.git` 주소로 clone, fetch, pull, push 할 수 있다. 정보수정에서 발급받은 토큰과 저장소 권한을 쓴다.
  * 정해진 사항은 2.7 절(단계 3), 2.8 절(단계 4), 2.9 절(단계 5), 2.10 절(단계 6), 패키지 구성은 4.1 절, 주소는 4.3 절에 있다.
  * PowerShell 용 Git 설정 명령은 셸의 인자 전달 방식에 맞춰 빈 helper 를 등록한다. (1.5 절)
    닉네임과 이메일에 `'` `"` `\` `%` 를 쓸 수 없다. (2.8 절)
* 소스 구조는 Maven 표준(1.1 절)이다. 리소스의 클래스패스 경로: `/org/duckdns/hjow/gitcafe/web/templates/`, `/org/duckdns/hjow/gitcafe/web/static/`
  (`Template.BASE_PATH`, `WebApplication.STATIC_BASE_PATH`). Eclipse 에서는 Maven > Update Project 를 한 번 실행해 주는 것이 안전하다.
* **통합 테스트가 두 벌 있다.** 기반/HTTP 서버용(`run-integration-tests.sh`)과 웹 화면용(`run-web-tests.sh`). (6.2 절)
* **소개 문서 `README.md`(영어)와 `README.ko.md`(한국어)를 갱신했다.** (2026-11-30)
  * 두 문서의 맨 위에 서로 이동하는 언어 링크가 있다. 내용은 같게 유지한다.
  * 상태 안내에 Git 원격 사용을 반영하고, 정보수정에서 토큰을 발급받아 셸별 명령으로 접속하는 방법을 설명했다.
* `pom.xml`
  * 의존성과 버전은 2.1 절 그대로이며 `<properties>` 에 모여 있다.
  * JDK 9 이상으로 빌드하면 profile `jdk9plus-release8` 이 켜져 `--release 8` 로 컴파일한다. JDK 8 로도 빌드된다.
  * `src/main/resources` 의 파일이 클래스패스 리소스로 들어간다. `src/test/java` 는 `target/test-classes` 로 컴파일되고 실행 jar 에는 들어가지 않는다.
  * `mvn package` 를 실행하면 실행 jar `target/gitcafe.jar` 가 나온다. Main-Class 는 `org.duckdns.hjow.gitcafe.GitCafe` 이다.
* 라이선스 파일(`LICENSE`, `NOTICE`, `licenses/`)은 단계 0 에서 작성했다. 라이브러리를 추가하거나 버전을 바꾸면 세 곳과
  README.md, README.ko.md 의 라이브러리 표를 함께 고친다.

### 단계 7, 8 검증 결과
* 웹 화면 검사에 `stage7()`, `stage8_users()`, `stage8_repos()`, `stage8_boards()`, `stage8_settings()`, `stage8_logs()` 를 추가했다. Java 25 에서 단위 63개, 웹 521개 항목이 모두 통과했다. javadoc 경고 0건.
  * 게시판: 권한(관리자 전용 게시판, 남의 글, 마스터), 입력 거부 7가지, 이스케이프(제목, 본문의 `</textarea>`), Markdown 의 HTML 원문과 `javascript:` 무력화,
    LF 저장, 수정 화면의 첫 줄 보존, 쪽 나누기(24개, 범위 밖 쪽), 공지사항 연동, CSRF, 404, ADMIN 로그
  * 사용자 관리: 생성 거부 11가지, 정보 수정, 마스터 보호, 비밀번호 변경 후 세션 종료, 토큰 무효화 후 git 401, 잠금/해제, 일반 사용자 403,
    소유 저장소가 있으면 삭제 거부, 삭제 시 토큰/권한 삭제와 글의 "(삭제된 사용자)" 표시
  * 저장소 관리: 목록, 권한 추가 거부 5가지와 추가/변경/철회, 소유자 변경(권한 행 정리, 이전 소유자 접근 불가), 삭제(디렉토리 정리), CSRF, 403
  * 게시판 관리: 신설 거부 6가지, 기본 표시 순서, 메뉴 순서 반영, 관리자만 등록 설정/해제, 시스템 게시판 삭제 거부, 게시글 함께 삭제, CSRF, 404, 403
  * 기본 설정: 거부 5가지(아무것도 저장 안 함), 바뀐 항목만 로그, 차단 기준 3회가 바로 적용, 서버 설정 거부 5가지와 파일 저장, 재시작 안내, CSRF, 403
  * 로그 조회: 건수와 정렬, 유형/심각도/기간(뒤바뀐 기간 포함)/키워드(`%` `_` 글자 그대로, 대소문자 무시) 조건, 틀린 날짜 안내,
    이스케이프, 상세 화면과 검색 조건 유지, 404, 403, ADMIN 로그 20가지와 관리자 ID/IP 기록
  * 수정 화면의 textarea 첫 줄 검사는 줄바꿈 형식(LF/CRLF)과 상관없이 통과하게 했다. (Windows 에서 템플릿이 CRLF 로 체크아웃되는 경우)

### 단계 6 검증 결과
* Git for Windows 2.47.1 로 실제 clone, fetch, pull, push 를 실행했다. Git Bash, Windows PowerShell 5.1, cmd,
  PowerShell 7.6 에서 정보수정의 명령으로 임시 Git 설정을 등록하고 같은 설정으로 각각 clone 과 push 를 수행했다.
* 빈 저장소 clone, topic 브랜치 첫 push 와 이후 체크아웃, v1 clone, gzip upload-pack, 읽기 전용 push 거부,
  푸시 권한 부여 후 push, 3 MiB chunked push 와 pull 결과의 바이트 일치, 인증 실패와 잠금/토큰 무효화,
  AUTH/GIT 로그와 토큰 미기록, Git 전송 중 삭제 거부 및 종료 후 삭제를 확인했다.
* Java 8(1.8.0_202)과 Java 25 에서 각각 단위 검사 63개와 웹·Git 시나리오 278개가 통과했다.
  기반/HTTP 통합 테스트도 두 런타임에서 통과했다.
  Java 8 의 기반/HTTP 통합 테스트에는 60초 본문 대기 검사도 포함했다. Javadoc 경고 0건, `com.sun` 사용 없음.

### 단계 5 검증 결과
웹 화면 테스트를 **Java 8(1.8.0_202)과 Java 25 양쪽에서** 실행해 모두 통과했다. (단위 63개, 웹 226개 항목, 단계 3, 4 포함)
기존 통합 테스트 통과, javadoc 경고 0건, `com.sun` 사용 없음.
* 단위 검사 추가 (18개): JGit 전용 SystemReader 설치와 빈 시스템/사용자 설정, 역할 판정표, 크기 표시,
  저장소 디렉토리(형식이 틀린 고유ID 거부, main 기본 브랜치, 중복 거부, 휴지통 옮기기/되돌리기/비우기),
  저장소 서비스(생성, 대소문자만 다른 고유ID 거부, 남은 디렉토리 거부, 삭제 후 정리)
* 웹 화면 검사 추가 (98개): 생성 거부 사례 11가지와 이스케이프, 생성 결과(디렉토리, HEAD, DB, 로그, 메뉴), 빈 저장소 안내,
  **테스트 쪽 시스템 git 으로 bare 디렉토리에 직접 push 한 뒤 `git repack` 으로 pack 파일을 만들어** 저장소 페이지(브랜치, 커밋, 목록 순서,
  README 렌더링과 상대 링크/이미지 변환), 폴더(경로 표시, 상위 폴더, 한글 이름), 파일(줄 번호, CRLF, MS949, 바이너리, 1MB 초과, 빈 파일,
  특수문자 이름), 주소 바로잡기(303), 경로 조작 거부(`..`, `%2e%2e`, `%2F`, 역슬래시), 이미지 원본(SVG 거부), 권한(없음 403, 마스터 읽기만,
  읽기 전용/푸시 허용), 사용자 관리(거부 5가지, 대소문자 무시, 변경, 철회, 소유자/마스터 목록 제외, CSRF), 삭제(확인 화면, CSRF,
  **pack 파일을 연 뒤에도 삭제 성공**, 디렉토리/DB/권한/휴지통 정리, 같은 고유ID 재생성), 홈 디렉토리에 `.gitcafe` 외 파일 없음
* 헤드리스 Chrome 으로 주요 화면(로그인, 메뉴, 정보수정, 저장소, 파일, 설정, 빈 저장소, 입력 오류)을 캡처해 눈으로 확인했다.
  README 코드 블록의 첫 줄 밀림과 어두운 화면의 삭제 버튼 대비를 이때 찾아 고쳤다.

### 단계 4 검증 결과
웹 화면 테스트를 **Java 8(1.8.0_202)과 Java 25 양쪽에서** 실행해 모두 통과했다. (단위 45개, 웹 128개 항목, 단계 3 포함)
기존 통합 테스트 통과, javadoc 경고 0건, `com.sun` 사용 없음.
* 단위 검사 추가 (6개): 셸별 안내 명령의 정확한 내용, 자리 표시, 위험한 값 대체, 닉네임/이메일 기호 제한, Markdown 안전 처리, 날짜 형식
* 웹 화면 검사 추가 (61개): 메뉴 구성(마스터/일반), 관리 주소 403(GET, POST, 없는 하위 주소), 저장소 메뉴(마스터는 전체, 일반은 소유+권한, 이스케이프),
  공지사항(최근 글, Markdown, 위험한 내용 무력화, 다른 게시판 제외, 삭제된 작성자), 정보수정(마스터 닉네임 고정, 이메일 비우기,
  거부 사례 10가지, 이스케이프, CSRF, 성공 후 상단 바 반영), 비밀번호 변경(현재 비밀번호 오입력 기록, 다른 세션 종료, 새/옛 비밀번호 로그인),
  토큰(발급, 재발급, 확인 창, 로그에 토큰 값 없음), 안내 명령 내용
* **안내 명령을 Git Bash, Windows PowerShell 5.1, cmd 에서 실제로 두 번씩 실행**(임시 `GIT_CONFIG_GLOBAL`)해
  user.name(한글), user.email, helper 2개(다시 실행해도 쌓이지 않음), `git credential fill` 결과(ID, 토큰)를 확인했다.

### 단계 3 검증 결과
웹 화면 테스트(`run-web-tests.sh`)를 **Java 8(1.8.0_202)과 Java 25 양쪽에서** 실행했다. 두 런타임 모두 전부 통과했다.
기존 통합 테스트(`run-integration-tests.sh`)도 다시 실행해 통과를 확인했다. javadoc 경고 0건, `com.sun` 사용 없음.
* 단위 검사 (39개 항목, `WebProbe`): 해시 형식과 검증, salt 가 매번 다른지, 토큰 형식, 입력 규칙(ID, 비밀번호, 닉네임, 이메일, 저장소 이름/설명),
  차단 시각 계산, 가짜 시계로 세션 만료(마지막 요청 기준, 1분마다 정리, 사용자 세션 일괄 종료),
  초기설정(한 번만, 마스터/게시판/설정값), 가짜 시계로 DB 기반 차단(ID 기준, IP 기준, 풀리는 시각, 설정 변경 즉시 반영, 3일 지난 기록 정리)
* 웹 화면 검사 (67개 항목, `web_test.py`): 초기설정 전 이동 규칙, CSRF 쿠키와 토큰(없음/틀림/다른 브라우저 것 거부), CSP 헤더,
  입력 오류 안내와 이스케이프, 실패한 초기설정은 테이블을 만들지 않음, 초기설정 결과(테이블 9개, 마스터, 게시판, 설정, ADMIN 로그),
  로그인 전 이동(next 포함), 비밀번호 5회 오류 차단과 차단 중 시도, **127.0.0.1 / 127.0.0.2 / 127.0.0.3 세 IP 로 ID 기준과 IP 기준 차단을 따로 확인**,
  없는 ID 는 차단 안 함, 설정 변경 즉시 반영, 로그인 성공(next, 외부 주소 무시, 쿠키 속성), 위조 세션 쿠키,
  로그아웃(CSRF, GET 405, 재사용 불가), 로그인 중 잠금, 잠긴 사용자 안내, AUTH 로그, ERROR 로그 없음
* 홈 디렉토리에 `.gitcafe` 외의 파일이 생기지 않았고, 파일 로그에 SEVERE 가 없다.
* 해시 1회 시간: Java 25 약 0.3~0.4초. Java 8 은 첫 호출(클래스 초기화의 가짜 해시 포함)이 약 1.1초였다.

### 단계 1, 2 검증 결과
통합 테스트(6.2 절)를 **Java 8(1.8.0_202)과 Java 21 양쪽에서** 실행했다. 두 런타임 모두 전부 통과했다. 디렉토리 구조를 바꾼 뒤에도 다시 실행해 통과를 확인했다.
* 단계 1 (28개 항목): properties 생성/저장/재읽기, 잘못된 값 거부, 스키마 생성(두 번 실행해도 안전), 테이블 9개,
  대소문자만 다른 ID 중복 거부, 외래 키 동작(소유자 삭제 불가, 토큰 함께 삭제), DB 설정 저장/캐시/범위 검사,
  유형별 DB 로그 기록, 긴 값 자르기, 스택 트레이스 저장, 보관 기간 지난 로그만 삭제, DB 를 닫았다 다시 열어도 데이터 유지
* 단계 2 curl 검사 (20개 항목): Content-Length 본문 3MB, chunked 본문 3MB, gzip 본문, gzip + chunked (모두 MD5 일치),
  Expect: 100-continue, 폼 2MB 초과 413, 쿠키, chunked 스트리밍 응답 5MB, HTTP/1.0 스트리밍, HEAD, 리다이렉트,
  필터 순서와 차단, 라우터 우선순위, 500 화면에 내부 정보가 없는지, 오류 메시지 이스케이프, 응답 헤더 삽입 차단
* 단계 2 원시 소켓 검사 (43개 항목): 한글 경로/폼/쿼리, 잘못된 요청 줄, Host 검사, `..` 과 `%2e%2e` 경로,
  Content-Length + Transfer-Encoding 동시 전송, 잘못된 chunk, 헤더 상한(414/431), 파이프라인 요청,
  안 읽은 본문 버리기, 500 뒤 연결 종료, 동시 요청 150개, 유휴 keep-alive 연결이 15초 뒤 닫히는지
* 실제 jar 실행: Java 8 과 21 에서 `/` 와 CSS 가 200 으로 응답했다. 같은 데이터 경로로 두 번 실행하면 안내 문구와 함께 종료 코드 1 로 끝난다.
  포트가 이미 사용 중이면 안내 문구를 내고 종료 훅이 DB 를 닫는다. (같은 경로로 다시 실행되는 것으로 확인)
* 모든 클래스, 필드, 상수, 생성자, 메소드에 javadoc 이 있는지 `javadoc -private -Xdoclint:all` 로 검사했다. 테스트 코드까지 포함해 경고 0건이다.
  (주석이 없는 임시 파일로 이 검사가 private 멤버의 누락까지 잡아내는 것을 먼저 확인했다.)
* `com.sun` 사용은 없다. (`grep -rn "com\.sun" src` 결과 없음)

### 추가로 확인한 항목
* Windows 대화형 콘솔에서 한글과 공백이 들어간 경로를 입력해 백업과 복원을 완료했다. 한글 안내와 기동 로그가 정상으로 표시됐다.
* 격리된 Windows 콘솔에 Ctrl+C 이벤트를 보냈을 때 종료 훅이 실행되고 Java 가 종료 코드 130을 반환했다.
* Java 25 기반/HTTP 통합 검사의 `slow` 옵션으로 본문 읽기 60초 타임아웃을 확인했다.

## 6.2 개발 환경
작업 PC 가 바뀔 수 있다.
* **단계 12 (2026-12-01) 를 한 PC**: PATH 의 java 는 Temurin 21.0.12, Java 8 은 `C:\Program Files\Java\jdk1.8.0_202`,
  최신 Java 는 Zulu 26 (`C:\Program Files\Java\zulu26.28.59-ca-jdk26.0.0-win_x64`), Maven `C:\Apps\Maven`, Python 3.12 (`python`),
  Node 26, 브라우저는 Edge (`C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe`, Chrome 없음).

단계 3 ~ 11 에서 쓴 PC 의 환경은 다음과 같다. (단계 0 ~ 2 는 Temurin 21, Maven 3.8.8(`C:\Apps\Maven`), Python 3.12 인 PC 에서 했다)
* 기본 JDK: Azul Zulu 25 (`C:\Program Files\Java\zuu25`).
  **Java 8 검증에는 `C:\Program Files\Java\jdk1.8.0_202` 를 쓴다.** (사용자 지정)
* Maven 3.8.9 (`C:\Tools\Maven`). 의존성과 플러그인(maven-shade-plugin 3.6.0 포함)이 Maven 로컬 저장소에 받아져 있어 `mvn -o package` 로 오프라인 빌드가 된다.
* 빌드: `mvn package` 로 `target/gitcafe.jar` 를 만든다. JDK 8 로 빌드하려면 `JAVA_HOME` 을 JDK 8 경로로 지정한다.
  실행은 `java -jar target/gitcafe.jar` 이다.
* git (Git for Windows, `/mingw64/bin/git`). 실제 git 클라이언트 테스트에 사용한다. 서버 구현은 시스템 git 을 쓰지 않는다.
* 셸: Windows PowerShell 5.1, PowerShell 7.6, Git Bash, cmd.
* Python 3.13 (`C:\Program Files\Python\313`). **명령은 `python` 을 쓴다.** (`python3` 이 Microsoft Store 안내용 빈 실행 파일인 PC 가 있다)

### 통합 테스트
* 구성
  | 파일 | 역할 |
  |---|---|
  | `src/test/java/org/duckdns/hjow/gitcafe/IntegrationProbe.java` | (기반/HTTP 서버) 기동하면서 설정, DB, 로그 기능을 검사하고(28개 항목), 운영 코드의 HTTP 서버에 테스트용 주소를 등록해 띄운다 |
  | `src/test/scripts/run-integration-tests.sh` | 위 프로그램을 임시 홈으로 실행하고, curl 검사(20개 항목)와 원시 소켓 검사를 돌린 뒤 결과를 요약한다 |
  | `src/test/scripts/raw_http_test.py` | 비정상 요청, 한글 입력, 연결 유지 등을 원시 소켓으로 검사한다 (43개 항목, `slow` 를 주면 44개) |
  | `src/test/java/org/duckdns/hjow/gitcafe/WebProbe.java` | (웹 화면) 직접 호출 단위 검사(가짜 시계 포함)를 한 뒤, 운영 코드와 똑같이 조립한 웹 화면을 띄운다. 테스트용 `/__probe/` 주소(DB 조회/변경, 설정 변경, 사용자 추가, 세션 수)를 웹 화면 바깥에 덧붙인다 |
  | `src/test/scripts/run-web-tests.sh` | `WebProbe` 를 임시 홈으로 실행하고 `web_test.py` 를 돌린 뒤, 정상 종료, 홈 디렉토리 오염, 파일 로그 SEVERE 를 확인한다 |
  | `src/test/scripts/web_test.py` | 브라우저처럼 쿠키와 CSRF 토큰을 관리하며 화면 기능을 단계별 함수(`stage3()` ...)로 검사한다 |
| `src/test/scripts/run-jar-test.sh` | **배포 형태 그대로** `java -jar target/gitcafe.jar` 를 임시 홈으로 띄워 처음 실행, 재기동, `.gitcafe` 삭제 후 초기화를 검사한다 (포트 18083) |
| `src/test/scripts/jar_test.py` | 위 스크립트가 단계별(fresh, setup, persisted)로 부르는 HTTP/git 검사 |
| `src/test/scripts/run-backup-test.sh` | `target/gitcafe-backup.sh`, `gitcafe-restore.sh`, `.bat` 을 실제로 실행해 백업/복원을 검사한다 (포트 18084, `jar_test.py` 를 같이 씀) |
| `src/test/scripts/startup_test.py` | 임시 키 저장소와 PEM 인증서를 만들어 포트 옵션, HTTPS, Git 전송, 설정 보존, 백업 제외를 검사한다. 실행할 JDK 의 keytool 과 OpenSSL 이 필요하다 |
| `src/test/scripts/browser_test.mjs` | (단계 12) 실행 jar 를 임시 홈으로 띄우고 headless 브라우저(Edge/Chrome)를 DevTools 프로토콜로 움직여 관리 화면 레이어 팝업의 실제 동작을 검사한다. Node 22 이상 필요, 외부 패키지 없음 (포트 18095, 9333) |
* 실행 방법 (Git Bash, 프로젝트 루트에서)
  ```
  mvn package
  bash src/test/scripts/run-integration-tests.sh                                                      # PATH 의 java
  bash src/test/scripts/run-integration-tests.sh "/c/Program Files/Java/jdk1.8.0_202/bin/java" 18081 slow   # Java 8, 느린 검사 포함
  bash src/test/scripts/run-web-tests.sh                                                              # PATH 의 java, 포트 18082
  bash src/test/scripts/run-web-tests.sh "/c/Program Files/Java/jdk1.8.0_202/bin/java"                # Java 8
  bash src/test/scripts/run-jar-test.sh "/c/Program Files/Java/jdk1.8.0_202/bin/java"                 # 실행 jar, Java 8
  bash src/test/scripts/run-backup-test.sh "/c/Program Files/Java/jdk1.8.0_202/bin/java"              # 백업/복원, Java 8
  python -B src/test/scripts/startup_test.py "C:/Program Files/Java/jdk1.8.0_202/bin/java.exe" "C:/Program Files/Git/usr/bin/openssl.exe"
  node src/test/scripts/browser_test.mjs                                                              # 브라우저 자동 탐색, PATH 의 java
  node src/test/scripts/browser_test.mjs "" "/c/Program Files/Java/jdk1.8.0_202/bin/java"             # GitCafe 를 Java 8 로 띄움
  ```
  모두 통과하면 마지막 줄이 `== 결과: 실패 0 건` 이고 종료 코드가 0 이다.
* 필요한 도구: bash, curl, python, git. (브라우저 검사는 node 와 Edge 또는 Chrome)
  임시 파일은 `target/it-work`, `target/web-work`, `target/jar-work`, `target/backup-work`, `target/browser-work` 아래에만 만든다.
* 화면 스크립트(`gitcafe.js`)나 관리 화면 배치를 고치면 `browser_test.mjs` 도 돌린다. `web_test.py` 는 HTTP 응답만 보므로 팝업이 실제로 열리는지는 알 수 없다.
* **`mvn test` 로는 실행되지 않는다.** JUnit 같은 테스트 라이브러리를 쓰지 않았기 때문이다. (라이브러리 추가는 사용자 승인이 필요하다)
  그래서 `mvn package` 는 테스트 코드를 컴파일만 하고, 실행은 위 스크립트로 따로 한다.
* 새 화면 기능을 만들면 `web_test.py` 에 단계 함수(`stage4()` 등)를 추가하고 아래쪽 실행 목록에 넣는다.
  시간이 걸리는 동작은 `WebProbe.unitChecks` 에서 가짜 시계로 검사한다. 기능을 고친 뒤에는 Java 8 과 최신 Java 양쪽으로 실행해 본다.
* `web_test.py` 는 접속자 IP 기준 차단을 보려고 127.0.0.2, 127.0.0.3 을 출발 주소로 쓴다. (Windows 에서 동작 확인함)
  비밀번호 오류 검사 뒤에는 `GC_LOGIN_FAIL` 을 비워 다음 검사가 차단되지 않게 한다.
* `web_test.py` 는 테스트 쪽에서 시스템 git 을 쓴다. (안내 명령 실행, 단계 5 의 내용 준비, 단계 6 의 실제 Smart HTTP 전송)
  사용자의 git 설정을 건드리지 않도록 항상 `GIT_CONFIG_GLOBAL` 을 `target/web-work/shell` 아래 임시 파일로 바꿔서 실행한다.
  Windows 에는 `C:\Windows\System32\bash.exe`(WSL)가 있으므로 bash 는 `shutil.which('bash')` 의 절대 경로로 실행한다.
* 화면을 눈으로 확인하려면: `WebProbe` 를 띄우고 데이터를 만든 뒤, 헤드리스 Chrome 으로
  `chrome --headless=new --user-data-dir=<임시> --window-size=1280,1000 --screenshot=out.png "http://127.0.0.1:포트/__probe/login?id=사용자ID&next=/repo/..."`
  를 실행한다. `/__probe/login` 은 지정한 사용자의 세션을 만들어 주는 시험용 주소이다. (펼친 메뉴는 받은 HTML 의 `<details>` 에 `open` 을 넣어 파일로 저장한 뒤 캡처)

### 테스트할 때 지킬 것
* **실제 홈 폴더의 `~/.gitcafe` 를 건드리지 않는다.** JVM 옵션 `-Duser.home=<임시 디렉토리>` 를 주면 그 아래에 `.gitcafe` 가 만들어진다.
  포트는 그 디렉토리의 `.gitcafe/gitcafe.properties` 에 `server.port`, `server.bind=127.0.0.1` 을 미리 써 두어 바꾼다.
* 실행 중인 `gitcafe.jar` 는 Windows 에서 파일이 잠긴다. 다시 빌드하기 전에 실행 중인 프로세스를 먼저 종료한다.
* Git Bash 에서 `java -cp "a.jar;b"` 처럼 세미콜론이 든 인자를 넘길 때는 `MSYS_NO_PATHCONV=1` 을 붙이고 Windows 형식 절대 경로를 쓴다.
* Windows 용 curl 은 명령행의 한글을 UTF-8 이 아닌 CP949 로 보낸다. 한글 입력 테스트는 Python 등 다른 클라이언트로 한다.
  (서버는 잘못된 UTF-8 을 400 으로 거부하는 것이 정상이다)
* 출력을 파이프로 받을 때 한글을 제대로 보려면 Java 8 은 `-Dsun.stdout.encoding=UTF-8`, Java 19 이상은 `-Dstdout.encoding=UTF-8` 을 준다.

## 6.3 다음 작업
* 구현 대기 중인 요구사항은 없다. 기능을 고치면 웹 검사(`run-web-tests.sh`)를 Java 8 과 최신 Java 양쪽으로 돌린다.
  화면 문구를 바꾸면 두 언어 파일을 함께 고친다.
* 관리 화면에 목록형 화면을 새로 만들면 2.17 절의 방식(`AdminPages.dialog`, `createButton`, `listHead`, `rowStart`, `itemLink`)을 따른다.

## 6.4 주의사항
* 라이브러리를 추가하거나 버전을 올릴 때는 Java 8 지원 여부(class major 52 이하)와 라이선스(상용/GPL/AGPL 금지)를 확인한다.
  H2 2.3.x 이상, JGit 6.x 이상, commonmark 0.22.0 이상, slf4j 2.x 는 쓰지 않는다.
* JGit jar 에는 Eclipse 서명이 들어 있다. pom.xml 의 shade 필터가 서명 파일을 제외한다. 이 필터를 지우면 실행할 때 SecurityException 이 난다.
* H2 2.2.224 는 Multi-Release jar 라서 shade 한 jar 의 manifest 에도 `Multi-Release: true` 를 넣었다.
* 우리 코드에서 `com.sun.*` 을 쓰지 않는다.
* **README 는 두 언어로 관리한다.** `README.md`(영어)를 고치면 `README.ko.md`(한국어)도 같은 내용으로 고친다.
  기능이 완성되거나 기본값(포트, 차단 기준, 데이터 경로 등)이 바뀌면 두 문서에 반영한다.
* DB, 설정, 로그, 저장소 등 프로그램이 만드는 모든 파일은 `~/.gitcafe` 아래에만 둔다. (임시 파일 포함) 경로는 반드시 `GitCafeHome` 에서 얻는다.
* 토큰은 평문 저장이므로 로그, 오류 화면, 예외 메시지에 토큰 값이 찍히지 않게 주의한다.
  `HttpRequest.toString()` 은 쿼리 문자열을 빼고 "메소드 경로" 만 내놓으므로 로그에 써도 된다.
* **javadoc**: 새로 만드는 클래스, 필드, 상수, 생성자, 메소드(private 포함)에 한국어 javadoc 을 단다.
  익명 클래스 대신 람다를 쓰면 주석을 달 메소드가 생기지 않는다. 작업 후 아래 명령으로 누락을 확인한다. (경고 0건이어야 함)
  ```
  javadoc -quiet -private -Xdoclint:all -encoding UTF-8 --release 8 -cp target/gitcafe.jar -d target/it-work/javadoc $(find src/main/java src/test/java -name "*.java")
  ```
* **빌드 출력 충돌**: VS Code(Eclipse) Java 확장이 `target/classes`, `target/test-classes` 에 따로 컴파일한다. 소스를 고친 뒤 Maven 이
  "이미 최신" 으로 보고 컴파일을 건너뛰면 IDE 가 만든(오류가 든) 클래스가 jar 에 들어갈 수 있다. 빌드 전에 두 폴더를 지우거나 `mvn clean package` 를 쓴다.
* **화면 문구 (2.13 절)**: 화면에 보이는 글자는 코드에 쓰지 않고 `i18n/{영역}_{ko|en}.properties` 에 키로 넣는다. 두 언어 파일의 키가 같아야 한다.
  (단위 검사가 확인한다) 로그 문구는 한국어로 코드에 둔다.
* **콘솔 로그**: JDK 기본 `ConsoleHandler` 를 쓰지 않는다. Java 18 이상에서 Windows 콘솔의 한글이 깨진다. `LogSetup` 이 등록하는 `ConsoleLogHandler` 를 쓴다.
* **템플릿은 한 번 읽으면 메모리에 보관한다.** HTML 이나 CSS 를 고치면 다시 빌드하고 재시작해야 반영된다.
* **DB 연결은 반드시 try-with-resources 로 닫는다.** 연결 풀은 최대 30개이고, 반납하지 않으면 10초 대기 후 예외가 난다.
* **핸들러에서 예외를 직접 잡아 화면에 내보내지 않는다.** 그대로 던지면 `WebDispatcher` 가 파일 로그와 DB 로그에 남기고 500 화면을 보낸다.
* HTTP 서버의 종료는 진행 중인 요청을 최대 5초 기다린 뒤 남은 연결을 끊는다.
* **저장소 디렉토리 경로는 반드시 DB 의 고유ID(`RepoInfo.getRepoId()`)로 만든다.** 주소에서 받은 값은 대소문자가 다를 수 있다.
  `RepoStorage.directoryOf` 는 형식이 틀린 고유ID 를 거부한다.
* **JGit `Repository` 는 try-with-resources 로 꼭 닫는다.** 닫지 않으면 Windows 에서 pack 파일이 잠겨 저장소 삭제가 "사용 중" 으로 실패한다.
* 저장소 화면의 사용자 값(이름, 설명, 파일 이름, 커밋 메시지, 파일 내용)은 모두 `Html.escape` 를 거친다. README 는 `Markdown.render` 로만 HTML 로 바꾼다.
