# GitCafe

[English](README.md) | **한국어**

GitCafe 는 순수 Java 로 만든, 웹 대시보드를 갖춘 설치형 Git 서버입니다.
내 PC 나 사내 네트워크에서 실행해 `git clone`, `pull`, `push` 를 위한 원격 저장소로 쓸 수 있습니다.
작은 개인용 GitHub 라고 생각하시면 됩니다.

실행 jar 파일 하나로 동작하며, Java 런타임만 있으면 됩니다.
시스템에 `git` 을 설치하거나, 서블릿 컨테이너나 별도의 DB 서버를 준비할 필요가 없습니다.

> **현재 상태: Git 저장소를 원격으로 사용할 수 있습니다.**
> 초기설정, 로그인, 정보수정, 저장소 탐색과 권한 관리, HTTP 를 통한 Git 사용을 지원합니다.
> 커뮤니티 게시판과 관리 화면은 개발 예정입니다.
> 계획과 진행 상황은 [PROGRESS.md](PROGRESS.md) 에 기록하고 있습니다.

## 기능

### Git 저장소
* HTTP 로 clone, fetch, pull, push 를 할 수 있습니다. (Git Smart HTTP 프로토콜, JGit 라이브러리 사용)
* Git 인증에는 사용자 ID 와 개인 토큰을 쓰며, `credential.helper` 로 Git 에 전달합니다.
  토큰은 웹 로그인 비밀번호와 별개입니다.
* 저장소마다 접근 권한을 관리합니다. 소유자, **읽기 전용** 또는 **푸시 허용** 권한을 받은 사용자, 마스터 관리자가 접근할 수 있습니다.

### 웹 대시보드
* **자동 초기설정.** 처음 실행한 뒤 브라우저로 접속하면 초기설정 화면이 나오고, 여기서 마스터 관리자 계정을 만듭니다.
* **로그인 보호.** 5분 안에 비밀번호를 5번 틀리면 5분 동안 로그인이 차단됩니다. 사용자 ID 기준과 접속자 IP 기준이 모두 적용됩니다.
  두 값은 관리자가 바꿀 수 있습니다.
* **저장소 페이지.** 기본 브랜치의 파일과 폴더 목록, 파일 내용, 최상위 `README.md`, clone 주소를 보여줍니다.
* **저장소 설정.** 소유자는 사용자를 추가하고, 권한(읽기 전용 / 푸시 허용)을 바꾸거나 철회하고, 저장소를 삭제할 수 있습니다.
* **커뮤니티 게시판.** 공지사항과 자유 게시판이 기본으로 만들어집니다. 게시글은 Markdown 으로 작성합니다.
  가장 최근 공지사항은 로그인 직후 첫 화면에 나타납니다.
* **정보수정.** 닉네임, 이메일, 비밀번호를 바꿉니다. Git 토큰을 발급하거나 재발급하고,
  내 계정 정보가 채워진 `git config` 명령을 복사할 수 있습니다.

### 관리 (마스터 관리자 전용)
* **사용자 관리:** 생성, 수정, 비밀번호 변경, 토큰 무효화, 잠금/해제, 삭제. 회원가입 기능은 없습니다.
* **저장소 관리:** 서버의 모든 저장소 조회, 삭제, 소유자 변경, 사용자 권한 부여.
* **게시판 관리:** 게시판 신설과 삭제, 관리자만 글을 등록하도록 하는 설정.
* **기본 설정:** 로그인 차단 기준, 세션 만료 시간, 로그 보관 기간, 서버 포트와 바인딩 주소.
* **로그 조회:** DB 에 기록된 인증, Git 접근, 관리 작업, 오류 로그 조회.

## 설계 원칙

* **순수 Java.** Git 처리는 [JGit](https://www.eclipse.org/jgit/) 으로 합니다. 서버는 시스템의 `git` 을 호출하지 않습니다.
* **Java 8 이상.** 소스는 Java 8 문법으로 작성하며, Java 8 과 Java 21 에서 테스트합니다.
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

그다음 브라우저로 `http://localhost:8080/` 에 접속합니다.

기본값으로 모든 네트워크 인터페이스(`0.0.0.0`)의 `8080` 포트를 사용합니다.
바꾸려면 GitCafe 를 종료하고 `~/.gitcafe/gitcafe.properties` 의 `server.port`, `server.bind` 값을 고친 뒤 다시 실행합니다.
이 파일은 처음 실행할 때 기본값으로 만들어집니다.

GitCafe 는 HTTP 로만 통신하며 아직 HTTPS 를 지원하지 않습니다. 신뢰할 수 있는 네트워크에서 사용하세요.

## 데이터 디렉토리

| 경로 | 내용 |
|---|---|
| `~/.gitcafe/gitcafe.properties` | 서버 기동 설정 (포트, 바인딩 주소) |
| `~/.gitcafe/db/` | H2 DB 파일 |
| `~/.gitcafe/repos/{고유ID}.git` | bare Git 저장소 |
| `~/.gitcafe/logs/` | 로그 파일 (5MB 마다 교체, 최대 5개 보관) |

`~` 는 사용자 홈 폴더입니다. Windows 에서는 `%USERPROFILE%` 이며, 예를 들어 `C:\Users\사용자명\.gitcafe` 입니다.

## GitCafe 에서 Git 사용하기

정보수정 화면에서 Git 토큰을 발급받고 사용하는 셸에 맞는 명령을 복사합니다. clone 주소는 저장소 화면에서 확인할 수 있습니다.
`{서버}` 는 `http://192.168.0.10:8080` 처럼 GitCafe 에 접속하는 주소입니다.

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

## 사용한 라이브러리

| 라이브러리 | 버전 | 라이선스 |
|---|---|---|
| [H2 Database Engine](https://h2database.com/) | 2.2.224 | MPL 2.0 / EPL 1.0 |
| [Eclipse JGit](https://www.eclipse.org/jgit/) | 5.13.5 | EDL 1.0 (BSD-3-Clause) |
| [JavaEWAH](https://github.com/lemire/javaewah) (JGit 이 사용) | 1.1.13 | Apache 2.0 |
| [commonmark-java](https://github.com/commonmark/commonmark-java) | 0.21.0 | BSD 2-Clause |
| [SLF4J](https://www.slf4j.org/) | 1.7.36 | MIT |

모든 라이브러리는 Java 8 에서 동작하는 버전으로 고정했습니다.

## 프로젝트 문서

* [AGENTS.md](AGENTS.md): 요구사항
* [PROGRESS.md](PROGRESS.md): 설계 결정사항, 진행 상황, 인수인계 사항

## 라이선스

GitCafe 는 [Apache License 2.0](LICENSE) 을 따릅니다.

GitCafe 에 포함된 서드파티 라이브러리에는 각 라이브러리의 라이선스가 적용됩니다.
[LICENSE](LICENSE) 의 "THIRD-PARTY COMPONENTS" 항목, [NOTICE](NOTICE), [licenses](licenses) 디렉토리를 참고하세요.
