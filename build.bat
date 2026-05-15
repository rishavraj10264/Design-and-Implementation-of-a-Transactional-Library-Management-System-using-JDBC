@echo off
REM ============================================================
REM  Library Loan Management System — Build & Run Helper
REM  Uses the bundled Maven located in maven\
REM ============================================================

SET MVN="%~dp0maven\apache-maven-3.9.6\bin\mvn.cmd"
SET JAR="%~dp0target\library-loan-system.jar"

IF "%1"=="clean" (
    echo Cleaning build artifacts...
    %MVN% clean -f "%~dp0pom.xml"
    goto :eof
)

IF "%1"=="build" (
    echo Building project...
    %MVN% clean package -f "%~dp0pom.xml"
    goto :eof
)

IF "%1"=="run" (
    IF NOT EXIST %JAR% (
        echo JAR not found. Building first...
        %MVN% clean package -f "%~dp0pom.xml"
    )
    echo Starting Library Loan Management System...
    java -jar %JAR%
    goto :eof
)

IF "%1"=="reset-db" (
    echo Deleting database files...
    IF EXIST "%~dp0librarydb" rmdir /s /q "%~dp0librarydb"
    echo Database reset. Run 'build.bat run' to reinitialize.
    goto :eof
)

REM Default: build then run
echo Building and starting application...
%MVN% clean package -f "%~dp0pom.xml" -q
IF %ERRORLEVEL% NEQ 0 (
    echo Build FAILED. Check output above.
    exit /b 1
)
echo.
java -jar %JAR%
