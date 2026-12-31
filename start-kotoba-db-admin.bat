@echo off
chcp 65001 >nul
setlocal
title Kotoba Master DB Admin

where node >nul 2>nul
if errorlevel 1 (
    echo [오류] Node.js가 설치되어 있지 않거나 PATH에 등록되어 있지 않습니다.
    echo Node.js 22 이상을 설치한 뒤 다시 실행해 주세요.
    pause
    exit /b 1
)

cd /d "%~dp0db-admin"
if errorlevel 1 (
    echo [오류] db-admin 폴더를 찾을 수 없습니다.
    pause
    exit /b 1
)

set "PORT=4173"
set "URL=http://127.0.0.1:%PORT%"

echo ==================================================
echo   Kotoba Master DB Admin 로컬 서버를 시작합니다.
echo   접속 주소: %URL%
echo   종료하려면 이 창을 닫거나 Ctrl+C를 누르세요.
echo ==================================================
echo.

REM 1초 후 기본 브라우저로 자동 열기
start "" /b cmd /c "timeout /t 1 /nobreak >nul & start %URL%"

node server/index.mjs
if errorlevel 1 (
    echo.
    echo [오류] 서버가 비정상 종료되었습니다.
    echo 이미 포트 %PORT%가 사용 중이거나 Node.js 22 미만일 수 있습니다.
    pause
)

endlocal
