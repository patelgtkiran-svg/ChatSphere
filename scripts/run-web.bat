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
echo   Starting ChatSphere Browser Web Bridge
echo ==================================================
echo Usage: run-web.bat [webPort] [tcpHost] [tcpPort]
echo Default URL: http://localhost:8080
echo.
java -cp "%JAR_PATH%" com.chatsphere.web.WebBridgeServer %*
endlocal
