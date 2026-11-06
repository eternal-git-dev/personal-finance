@echo off
setlocal
cd /d "%~dp0"
if not defined JAVA_HOME if exist "%ProgramFiles%\Java\jdk-17\bin\java.exe" set "JAVA_HOME=%ProgramFiles%\Java\jdk-17"
if not exist "target\personal-finance-1.0.0.jar" (
  call mvnw.cmd --batch-mode verify
  if errorlevel 1 (
    pause
    exit /b 1
  )
)
if defined JAVA_HOME (
  "%JAVA_HOME%\bin\java.exe" -jar "target\personal-finance-1.0.0.jar"
) else (
  java -jar "target\personal-finance-1.0.0.jar"
)
if errorlevel 1 pause
