@if "%DEBUG%"=="" @echo off
@rem Gradle wrapper script for Windows
setlocal
set "DIR=%~dp0"
if "%DIR%"=="" set "DIR=."
set "APP_HOME=%DIR%"
set "CLASSPATH=%APP_HOME%\gradle\wrapper\gradle-wrapper.jar"
set "JAVA_EXE=java"
if defined JAVA_HOME set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -classpath "%CLASSPATH%" org.gradle.wrapper.GradleWrapperMain %*