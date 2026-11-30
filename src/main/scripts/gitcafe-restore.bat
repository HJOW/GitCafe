@echo off
rem GitCafe restore: replaces all GitCafe data (database, repositories, server settings) with a backup zip file.
rem Stop GitCafe before running this. The current data is kept in a before-restore-<time> folder.
rem
rem Usage: gitcafe-restore.bat [backup file path] [--yes]
rem   Without a path, the tool asks for one. --yes restores without asking.
rem Environment: JAVA_HOME (default: java on PATH), GITCAFE_JAR (default: gitcafe.jar next to this file),
rem              JAVA_OPTS (java options, e.g. -Duser.home=D:\data to use another data folder)
rem This file is kept ASCII-only with CRLF line endings because cmd reads it in the console code page.
setlocal
if "%GITCAFE_JAR%"=="" set "GITCAFE_JAR=%~dp0gitcafe.jar"
if "%JAVA_HOME%"=="" (set "JAVA_EXE=java") else (set "JAVA_EXE=%JAVA_HOME%\bin\java")
"%JAVA_EXE%" %JAVA_OPTS% -cp "%GITCAFE_JAR%" org.duckdns.hjow.gitcafe.tools.BackupTool restore %*
exit /b %ERRORLEVEL%
