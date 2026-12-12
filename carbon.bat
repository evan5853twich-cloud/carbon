@echo off
rem Convenience wrapper. This machine's default JAVA_HOME is a Java 8 runtime,
rem which cannot run the Java 21 tooling or the game installer, so override it.
setlocal
if not defined CARBON_JDK set "CARBON_JDK=C:\Users\User\carbon\jdk"
set "JAVA_HOME=%CARBON_JDK%"

"%~dp0gradlew.bat" -q --console=plain :carbon-launcher:run --args="%*"
