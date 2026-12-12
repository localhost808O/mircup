@echo off
setlocal
cd /d "%~dp0"
if exist "%USERPROFILE%\.jdks\ms-21.0.10\bin\java.exe" set "JAVA_HOME=%USERPROFILE%\.jdks\ms-21.0.10"
if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"
if not exist "target\micrup-0.1.0.jar" (
  call mvn -B package
  if errorlevel 1 goto failed
)
echo Micrup: http://127.0.0.1:8181/
java -jar "target\micrup-0.1.0.jar"
if not errorlevel 1 exit /b 0
:failed
pause
exit /b 1
