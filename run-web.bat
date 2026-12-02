@echo off
setlocal
cd /d "%~dp0"

where mvn >nul 2>nul || (
  echo ERROR: Maven is required to run the Spring Boot backend.
  exit /b 1
)
where npm >nul 2>nul || (
  echo ERROR: Node.js and npm are required to run the React frontend.
  exit /b 1
)
if not exist certs\server-keystore.p12 (
  echo ERROR: certs\server-keystore.p12 is missing.
  exit /b 1
)
if not exist frontend\node_modules\vite\bin\vite.js (
  echo Installing React dependencies...
  call npm --prefix frontend install || exit /b 1
)

start "ReliefLink Spring Boot API" cmd /k "cd /d ""%~dp0backend"" && mvn spring-boot:run"
start "ReliefLink React UI" cmd /k "cd /d ""%~dp0frontend"" && npm run dev"
echo.
echo ReliefLink is starting. Open http://localhost:5173 after both windows are ready.
