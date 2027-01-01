@echo off
rem VoltNav: starts Signer-Google-Play.ps1 of this folder (docs/volt/PLAY_INTERNAL_TEST_PREP.md). Signer.cmd -Enregistrer saves the password once.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0Signer-Google-Play.ps1" %*
echo.
pause
