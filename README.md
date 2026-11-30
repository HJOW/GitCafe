# GitCafe

**English** | [한국어](README.ko.md)

GitCafe is a self-hosted Git server with a web dashboard, written in pure Java.
Run it on your own PC or local network and use it as a remote for `git clone`, `pull` and `push`,
like a small, private GitHub.

It is a single executable jar. It needs only a Java runtime: no system `git`, no servlet container,
no external database server.

> **Status: Git hosting is available.**
> First-run setup, login, account profiles, repository browsing and permissions, and Git over HTTP are available.
> Community boards and administration pages are planned.
> [PROGRESS.md](PROGRESS.md) (in Korean) tracks the plan and what is done.

## Features

### Git hosting
* Clone, fetch, pull and push over HTTP (Git Smart HTTP protocol), using the JGit library.
* Git authentication uses your user ID and a personal access token, passed to Git through `credential.helper`.
  The token is separate from your web login password.
* Access per repository: the owner, users granted **read-only** or **push** access, and the master administrator.

### Web dashboard
* **First-run setup.** On first launch, the browser shows a setup page where you create the master administrator account.
* **Login protection.** After 5 wrong passwords within 5 minutes, login is blocked for 5 minutes, both for that user ID and for that IP address.
  An administrator can change both values.
* **Repository browser.** Lists files and folders on the default branch, shows file contents,
  renders the root `README.md`, and shows the clone URL.
* **Repository settings.** The owner can add users, change their access (read-only or push), revoke it, or delete the repository.
* **Community boards.** A notice board and a free board come with GitCafe. Posts are written in Markdown.
  The latest notice appears on the home page after login.
* **Profile page.** Change your nickname, email and password. Issue or reissue your Git token,
  and copy ready-made `git config` commands for your account.

### Administration (master administrator only)
* **Users:** create, edit, reset passwords, revoke tokens, lock and unlock, delete. GitCafe has no self sign-up.
* **Repositories:** see every repository on the server, delete them, change owners, grant access.
* **Boards:** create and delete boards; choose whether only administrators can post.
* **Settings:** login blocking limits, session timeout, log retention period, server port and bind address.
* **Logs:** search the authentication, Git access, admin and error logs stored in the database.

## Design principles

* **Pure Java.** Git operations go through [JGit](https://www.eclipse.org/jgit/). The server never calls a system `git`.
* **Java 8 and later.** The source uses Java 8 syntax. The code is tested on Java 8 and Java 21.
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

Then open `http://localhost:8080/` in a browser.

By default GitCafe listens on port `8080` on all network interfaces (`0.0.0.0`).
To change this, stop GitCafe, edit `server.port` and `server.bind` in `~/.gitcafe/gitcafe.properties`, and start it again.
The file is created with default values on the first run.

GitCafe uses plain HTTP; HTTPS is not supported yet. Use it on a trusted network.

## Data directory

| Path | Contents |
|---|---|
| `~/.gitcafe/gitcafe.properties` | Server startup settings (port, bind address) |
| `~/.gitcafe/db/` | H2 database files |
| `~/.gitcafe/repos/{id}.git` | Bare Git repositories |
| `~/.gitcafe/logs/` | Log files (rotated at 5 MB, up to 5 files kept) |

`~` is your home folder. On Windows this is `%USERPROFILE%`, for example `C:\Users\you\.gitcafe`.

## Using Git with GitCafe

Issue a Git token on your profile page and copy the commands for your shell. Use the clone URL shown on the repository page.
`{server}` is the GitCafe address, such as `http://192.168.0.10:8080`.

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

## Built with

| Library | Version | License |
|---|---|---|
| [H2 Database Engine](https://h2database.com/) | 2.2.224 | MPL 2.0 / EPL 1.0 |
| [Eclipse JGit](https://www.eclipse.org/jgit/) | 5.13.5 | EDL 1.0 (BSD-3-Clause) |
| [JavaEWAH](https://github.com/lemire/javaewah) (used by JGit) | 1.1.13 | Apache 2.0 |
| [commonmark-java](https://github.com/commonmark/commonmark-java) | 0.21.0 | BSD 2-Clause |
| [SLF4J](https://www.slf4j.org/) | 1.7.36 | MIT |

Every version is pinned to a release that runs on Java 8.

## Project documents

The project documents are written in Korean.

* [AGENTS.md](AGENTS.md): requirements
* [PROGRESS.md](PROGRESS.md): design decisions, progress and handover notes

## License

GitCafe is licensed under the [Apache License, Version 2.0](LICENSE).

The third-party libraries it includes keep their own licenses.
See [LICENSE](LICENSE) (section "THIRD-PARTY COMPONENTS"), [NOTICE](NOTICE) and the [licenses](licenses) directory.
