# GitCafe

**English** | [한국어](README.ko.md)

GitCafe is a self-hosted Git server with a web dashboard, written in pure Java.
Run it on your own PC or local network and use it as a remote for `git clone`, `pull` and `push`,
like a small, private GitHub.
It is useful in a network-isolated environment where internet access is not possible.
    
It is a single executable jar. It needs only a Java runtime: no system `git`, no servlet container,
no external database server.

> **Status: all planned features are implemented.**
> First-run setup, login, account profiles, repository browsing and permissions, Git over HTTP or HTTPS, community boards,
> administration pages, English and Korean pages, and run, backup and restore scripts are available.
> [PROGRESS.md](PROGRESS.md) (in Korean) tracks the plan and what is done.

## Features

### Git hosting
* Clone, fetch, pull and push over HTTP or HTTPS (Git Smart HTTP protocol), using the JGit library.
* Git authentication uses your user ID and a personal access token, passed to Git through `credential.helper`.
  The token is separate from your web login password.
* Access per repository: the owner, users granted **read-only** or **push** access, and the master administrator.

### Web dashboard
* **English and Korean.** The page language follows your browser's language setting. You can switch it with the language
  menu in the top bar; your choice is saved in the browser. Error messages sent to Git clients follow Git's language
  setting (`LANGUAGE`, `LANG` and so on).
* **Light and dark screens.** By default the dashboard follows the operating system's light or dark setting.
  The button to the right of the language menu switches between them, and the browser remembers the choice.
  Switching back to the operating system's mode makes the dashboard follow the operating system again.
  The light screens have a warm cafe look (kraft paper, cream cards, espresso buttons); the dark screens have a technical
  look (graphite panels with hairline borders, amber for the main button and the current selection).
* **First-run setup.** On first launch, the browser shows a setup page where you create the master administrator account.
* **Login protection.** After 5 wrong passwords within 5 minutes, login is blocked for 5 minutes, both for that user ID and for that IP address.
  An administrator can change both values.
* **Repository browser.** Lists files and folders on the default branch, shows file contents,
  renders the root `README.md` including GitHub-flavored Markdown tables, and shows the clone URL.
* **License viewer.** The **License** button in the footer opens the GitCafe and bundled dependency licenses.
* **Repository settings.** The owner can add users, change their access (read-only or push), revoke it, or delete the repository.
* **Community boards.** A notice board and a free board come with GitCafe. They are created with the Korean names
  공지사항 (notices) and 자유 게시판 (free board); board names are data, so they look the same in both languages.
  Rename them under Administration > Boards. Posts are written in Markdown; HTML tags are not run.
  The author and the master administrator can edit or delete a post. The latest notice appears on the home page after login.
* **Profile page.** Change your nickname, email and password. Issue or reissue your Git token,
  and copy ready-made `git config` commands for your account. Tabs let you save the Git settings
  for all repositories (global) or for one repository only.

### Administration (master administrator only)
The Users, Repositories and Boards pages show only a list. The create button above the list opens the creation form in a pop-up window,
and selecting an item in the list opens a pop-up window for managing it. (On the Repositories page, the create button opens the New repository page.)

* **Users:** create, edit, reset passwords (optionally revoking the Git token too), revoke tokens, lock and unlock, delete.
  GitCafe has no self sign-up. The master administrator changes their own password on the Profile page, which asks for the current one.
* **Repositories:** see every repository on the server, delete them, change owners, grant access.
* **Boards:** create and delete boards, rename them, change their menu order, and choose whether only administrators can post.
  The notice board cannot be deleted.
* **Settings:** login blocking limits, session timeout and log retention period (applied immediately);
  server port and bind address (applied after a restart), plus the current HTTPS and certificate status.
* **Logs:** search the authentication, Git access, admin and error logs stored in the database by type, date range and keyword.
  Log messages are recorded in Korean, whatever the page language.

## Design principles

* **Pure Java.** Git operations go through [JGit](https://www.eclipse.org/jgit/). The server never calls a system `git`.
* **Java 8 and later.** The source uses Java 8 syntax. The code is tested on Java 8 and Java 25.
* **Few dependencies.** No Spring and no servlet container. The HTTP server is built directly on `java.net.ServerSocket`.
  The only libraries are H2, JGit, commonmark-java and SLF4J, all under permissive licenses.
* **One data folder.** The database, settings, repositories and log files are all kept in `.gitcafe`
  in your home folder. To reset GitCafe completely, stop it and delete that folder.

## Requirements

* To run: Java 8 or later.
* To build: JDK 8 or later, and Apache Maven 3.
* To use: any Git client.

## Build and run

```
mvn package
java -jar target/gitcafe.jar
```

Then open `http://localhost:9905/` in a browser.

`mvn package` puts `run.sh` and `run.bat` next to the jar. Both forward startup options and use the same
`JAVA_HOME`, `JAVA_OPTS` and `GITCAFE_JAR` environment variables as the backup and restore scripts.

```text
sh target/run.sh -p 9901
target\run.bat -p 9901
java -jar target/gitcafe.jar --port=9901
```

By default GitCafe listens on port `9905` on all network interfaces (`0.0.0.0`).
To change this, save new values on the Administration > Settings page, or stop GitCafe and edit `server.port` and `server.bind`
in `~/.gitcafe/gitcafe.properties`. Either way, restart GitCafe to apply them. The file is created with default values on the first run.

Use `-p PORT`, `--port PORT` or `--port=PORT` to select a port from 1 to 65535. Before the master account is created,
GitCafe saves that port after binding successfully. After setup, the override applies only to that run.
`-h` and `--help` display usage. Invalid arguments exit with code 2.

### HTTPS

For HTTPS, choose one of these configurations in `~/.gitcafe/gitcafe.properties`. Paths may be absolute or relative
to `~/.gitcafe`. Use forward slashes in Windows paths.

**PKCS12 or JKS keystore**

```properties
server.ssl.keystore=ssl/gitcafe.p12
server.ssl.keystore.password=change-this-password
# Optional type. Default: JKS for .jks, PKCS12 otherwise.
# server.ssl.keystore.type=PKCS12
# Optional alias. Default: first private key entry.
# server.ssl.key.alias=gitcafe
# Optional key password. Default: keystore password.
# server.ssl.key.password=change-this-password
```

**PEM certificate and private key**

```properties
server.ssl.certificate=ssl/cert.pem
server.ssl.certificate.key=ssl/privkey.pem
# Optional. The leaf file may already include intermediates in issuer order.
# server.ssl.certificate.chain=ssl/chain.pem
```

PEM private keys can be unencrypted PKCS#8, RSA PKCS#1 or EC SEC1. Restart GitCafe after changing the configuration or certificate.
The server accepts TLS 1.2 or newer on the configured port. Invalid certificate settings cause startup to exit with code 1.
An expired certificate or one that is still awaiting its validity date produces a warning.
For a self-signed certificate, obtain the public PEM certificate from your administrator. The Profile page provides a
server-specific `sslCAInfo` command for Git. A browser must also trust the certificate to connect without a certificate warning.

## Getting started

The pages are shown in English or Korean, following your browser's language setting.
To switch, choose a language in the menu at the top right.

1. Start GitCafe and open it in a browser. The setup page appears; choose the master administrator's ID and password.
   (Passwords for every account must be 6 to 128 characters long, with no composition rules.)
2. Log in as the master administrator and create user accounts under **Administration > Users**. There is no self sign-up.
3. Users create repositories from **New repository**, and grant other users read-only or push access in the repository settings.
4. Each user issues a Git token on the **Profile** page and runs the commands shown there. (See "Using Git with GitCafe" below.)
5. Post announcements in the notice board under **Community** (공지사항 by default). The latest notice appears on the home page after login.

## Security notes

* With no TLS settings, GitCafe uses plain HTTP, which transmits web and Git credentials without transport encryption.
  Configure HTTPS when connecting across an untrusted network.
* Web login passwords are stored as PBKDF2 hashes. **Git tokens are stored in plain text in the database** so that users can
  see them again on the Profile page, so keep the data folder (`~/.gitcafe`) and backup files readable only by you.
  On client computers, Git stores the token in plain text too, in `~/.gitconfig` or in a repository's `.git/config`,
  depending on the tab you chose on the Profile page.
* Keystore passwords are stored in plain text in `gitcafe.properties` and included in backups. Restrict access to those files and the private key.
* Every request that changes data is checked with a CSRF token, and pages are sent with a Content-Security-Policy that allows
  only GitCafe's own scripts and styles. The one exception is web fonts (Nanum Gothic, Nanum Gothic Coding and the Noto Sans family),
  which are loaded from Google Fonts (`fonts.googleapis.com`, `fonts.gstatic.com`), so browsers contact Google's servers when they open a page.
  Without internet access, pages fall back to fonts installed on the computer and everything else works as usual.

## Data directory

| Path | Contents |
|---|---|
| `~/.gitcafe/gitcafe.properties` | Server startup settings (port, bind address, optional HTTPS) |
| `~/.gitcafe/ssl/` | Suggested location for HTTPS certificates and keys |
| `~/.gitcafe/db/` | H2 database files |
| `~/.gitcafe/repos/{id}.git` | Bare Git repositories |
| `~/.gitcafe/logs/` | Log files (rotated at 5 MB, up to 5 files kept) |
| `~/.gitcafe/jgit.config` | JGit internal settings (file system measurements and so on) |
| `~/.gitcafe/trash/` | Repositories being deleted are moved here first (emptied on startup) |
| `~/.gitcafe/before-restore-{time}/` | The data that was there before a restore (only after a restore; delete it once checked) |

`~` is your home folder. On Windows this is `%USERPROFILE%`, for example `C:\Users\you\.gitcafe`.

## Backup and restore

`mvn package` also puts backup and restore scripts in `target/`, next to `gitcafe.jar`. **Stop GitCafe before running them.**

| Script | What it does |
|---|---|
| `gitcafe-backup.sh`, `gitcafe-backup.bat` | Saves the database, all repositories and `gitcafe.properties` into one zip file. |
| `gitcafe-restore.sh`, `gitcafe-restore.bat` | Restores the data from a backup file. The current data is moved to `~/.gitcafe/before-restore-{time}/`. |

```
sh target/gitcafe-backup.sh                     # asks where to save the file
sh target/gitcafe-backup.sh /backup/gitcafe.zip
target\gitcafe-restore.bat D:\backup\gitcafe.zip
```

* Without a path, the script asks for one. Add `--yes` to skip the overwrite and restore confirmations.
* The scripts use the `gitcafe.jar` in the same folder. Set `GITCAFE_JAR` for another jar, `JAVA_HOME` for another Java,
  and `JAVA_OPTS=-Duser.home=...` for another data folder.
* File logs (`logs/`) are not backed up. Logs stored in the database are included.
* HTTPS certificate, private key and keystore files are excluded. The restored `gitcafe.properties` retains their settings,
  including passwords. Copy those files separately to the configured paths before starting a restored HTTPS server.
* Messages are shown in Korean when the OS language is Korean, and in English otherwise.
  (Override with `JAVA_OPTS=-Dgitcafe.lang=ko` or `en`.)
* Exit codes: 0 success, 1 failure, 2 usage error, 3 cancelled.

## Using Git with GitCafe

Issue a Git token on your profile page and copy the commands for your shell. Use the clone URL shown on the repository page.
`{server}` is the GitCafe address, such as `https://gitcafe.example.org:9901`.
The Git setup section on the profile page has two tabs. Choose where Git saves your user ID and token:

* **All repositories**: your global Git configuration (`~/.gitconfig`). Run it once, and it applies to every GitCafe repository on that computer.
* **One repository only**: the repository's own `.git/config`. Your global configuration stays unchanged.
  This suits a shared computer or a different account for each repository.

### All repositories

```bash
git config --global user.name '{nickname}'
git config --global user.email '{email}'
git config --global --unset-all 'credential.{server}.helper'
git config --global --add 'credential.{server}.helper' ""
git config --global --add 'credential.{server}.helper' '!f() { echo username={userId}; echo password={token}; }; f'
git clone '{server}/git/{repositoryId}.git'
```

* The `--unset-all` line removes a helper you set up before, for example after reissuing a token.
  The first time you run it, there is nothing to remove and it returns an error code. You can ignore that.
* The empty helper stops other credential helpers, such as Git Credential Manager on Windows, from handling the GitCafe address.
* The last helper line gives Git your user ID and token for the GitCafe address only.
* The example uses Bash. The profile page also provides PowerShell and `cmd` versions.
  The PowerShell version selects how to pass the empty helper argument based on the shell's argument-passing mode.

Another option: run `git config --global credential.helper store`,
then enter your user ID and token when Git asks for them on the first clone.

### One repository only

To clone a repository, put the settings on the `git clone` command line with `-c`. Git writes them to the new repository's
`.git/config` before it downloads anything, so the clone itself already uses them:

```bash
git clone \
  -c 'user.name={nickname}' \
  -c 'user.email={email}' \
  -c 'credential.{server}.helper=' \
  -c 'credential.{server}.helper=!f() { echo username={userId}; echo password={token}; }; f' \
  '{server}/git/{repositoryId}.git'
```

For a repository you have already cloned, run these inside the repository folder:

```bash
git config user.name '{nickname}'
git config user.email '{email}'
git config --unset-all 'credential.{server}.helper'
git config --add 'credential.{server}.helper' ""
git config --add 'credential.{server}.helper' '!f() { echo username={userId}; echo password={token}; }; f'
```

* The empty helper (`helper=`) works the same way as in the global setup: it keeps other credential helpers away from the GitCafe address.
  In the `git clone` command it is a single argument, so PowerShell can pass it without the workaround the other commands need.
* The token is stored in plain text in each repository's `.git/config`. If you zip or copy the repository folder for someone else,
  the token goes with it.
* After you reissue a token, run the second set of commands again inside each repository you set up this way.
* The profile page shows PowerShell (line continuation `` ` ``) and `cmd` (line continuation `^`) versions as well.

## For developers: running the tests

There is no test library such as JUnit. Scripts start a real server and check it. Run them from the project root in Git Bash;
they need bash, curl, Python 3 and git.

```
mvn package
bash src/test/scripts/run-integration-tests.sh   # settings, database, logs, HTTP server
bash src/test/scripts/run-web-tests.sh           # web pages and Git transport (with unit checks)
bash src/test/scripts/run-jar-test.sh            # java -jar, restart, reset by deleting .gitcafe
bash src/test/scripts/run-backup-test.sh         # backup and restore scripts
python -B src/test/scripts/startup_test.py      # CLI options, HTTPS, and Git over TLS (also needs keytool and OpenSSL)
```

Pass a java executable as the first argument to test with that runtime. See section 6.2 of [PROGRESS.md](PROGRESS.md) for details.

## Built with

| Library | Version | License |
|---|---|---|
| [H2 Database Engine](https://h2database.com/) | 2.2.224 | MPL 2.0 / EPL 1.0 |
| [Eclipse JGit](https://www.eclipse.org/jgit/) | 5.13.5 | EDL 1.0 (BSD-3-Clause) |
| [JavaEWAH](https://github.com/lemire/javaewah) (used by JGit) | 1.1.13 | Apache 2.0 |
| [commonmark-java](https://github.com/commonmark/commonmark-java) | 0.21.0 | BSD 2-Clause |
| [commonmark GFM tables](https://central.sonatype.com/artifact/org.commonmark/commonmark-ext-gfm-tables/0.21.0) | 0.21.0 | BSD 2-Clause |
| [SLF4J](https://www.slf4j.org/) | 1.7.36 | MIT |

Every version is pinned to a release that runs on Java 8.

## Maven

JAR of this project is deployed on the maven central.

```xml
<dependency>
    <groupId>org.duckdns.hjow</groupId>
    <artifactId>gitcafe</artifactId>
    <version>0.1.0</version>
</dependency>
```

## Project documents

The project documents are written in Korean.

* [AGENTS.md](AGENTS.md): requirements
* [PROGRESS.md](PROGRESS.md): design decisions, progress and handover notes

## License

GitCafe is licensed under the [Apache License, Version 2.0](LICENSE).

The third-party libraries it includes keep their own licenses.
See [LICENSE](LICENSE) (section "THIRD-PARTY COMPONENTS"), [NOTICE](NOTICE) and the [licenses](licenses) directory.
