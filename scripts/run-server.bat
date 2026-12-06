@echo off
setlocal
cd /d "%~dp0\.."

set JAR_PATH=target\chatsphere-1.0.0.jar
if not exist "%JAR_PATH%" (
    echo [ChatSphere] Packaged JAR not found at %JAR_PATH%.
    echo Please build first with: mvn clean package
    pause
    exit /b 1
)

echo ==================================================
echo   Starting ChatSphere Central TCP Server
echo ==================================================
echo Usage: run-server.bat [port] [--in-memory] [--require-mysql]
echo.
java -cp "%JAR_PATH%" com.chatsphere.server.ChatServer %*
endlocal
