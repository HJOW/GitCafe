@echo off
rem Usage: run.bat [-p PORT | --port=PORT] [--help]
rem Environment: JAVA_HOME, GITCAFE_JAR, JAVA_OPTS
setlocal
if not defined GITCAFE_JAR set "GITCAFE_JAR=%~dp0gitcafe.jar"
set "JAVA_EXE=java"
if defined JAVA_HOME set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" %JAVA_OPTS% -jar "%GITCAFE_JAR%" %*
exit /b %ERRORLEVEL%
