@echo off
setlocal
cd /d "%~dp0"
javac -encoding UTF-8 KeyboardTyperApp.java
if errorlevel 1 (
    pause
    exit /b 1
)
java KeyboardTyperApp
