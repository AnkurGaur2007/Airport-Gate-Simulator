@echo off
setlocal
cd /d "%~dp0"
if not exist "target\gate-expectations.jar" (
  echo Building Gate Expectations for the first time...
  call mvnw.cmd -q -B package
  if errorlevel 1 (
    echo Build failed. Check that Java 21 or newer is installed.
    pause
    exit /b 1
  )
)
echo Starting Gate Expectations at http://127.0.0.1:8098/
echo Press Ctrl+C in this window to stop the server.
start "" /b powershell -NoProfile -Command "Start-Sleep -Seconds 2; Start-Process 'http://127.0.0.1:8098/'"
java -jar target\gate-expectations.jar serve --port 8098
if errorlevel 1 pause
endlocal
