@echo off
setlocal
cd /d "%~dp0"

rem Если JAVA_HOME не задан, ищем JDK в стандартных папках Windows
if not defined JAVA_HOME (
    for /d %%D in ("C:\Program Files\Java\jdk-*" "C:\Program Files\Eclipse Adoptium\jdk-*") do (
        if exist "%%~fD\bin\java.exe" set "JAVA_HOME=%%~fD"
    )
)

if not defined JAVA_HOME (
    echo Не найден JDK. Установите JDK 17+ или задайте JAVA_HOME вручную.
    pause
    exit /b 1
)

set "PATH=%JAVA_HOME%\bin;%PATH%"
call mvnw.cmd clean javafx:run