@echo off
rem hz: HyperZebra's command line (stacks without a window: hz run, hz test; hz help lists the options).
rem Finds HyperZebra.jar (%HZ_JAR%, beside this file, app\ of the Windows folder, or build\ of a source tree) and a Java
rem (%HZ_JAVA%, the folder's own runtime\, %JAVA_HOME%, then java on the PATH; 17 or later).
setlocal
set "HERE=%~dp0"
set "JAR=%HZ_JAR%"
if not defined JAR if exist "%HERE%HyperZebra.jar" set "JAR=%HERE%HyperZebra.jar"
if not defined JAR if exist "%HERE%app\HyperZebra.jar" set "JAR=%HERE%app\HyperZebra.jar"
if not defined JAR if exist "%HERE%build\HyperZebra.jar" set "JAR=%HERE%build\HyperZebra.jar"
if not defined JAR if exist "%HERE%..\..\build\HyperZebra.jar" set "JAR=%HERE%..\..\build\HyperZebra.jar"
if not defined JAR (
	echo hz: HyperZebra.jar not found next to %~f0 ^(set HZ_JAR^) 1>&2
	exit /b 2
)
set "JAVA=%HZ_JAVA%"
if not defined JAVA if exist "%HERE%runtime\bin\java.exe" set "JAVA=%HERE%runtime\bin\java.exe"
if not defined JAVA if defined JAVA_HOME set "JAVA=%JAVA_HOME%\bin\java.exe"
if not defined JAVA set "JAVA=java"
"%JAVA%" -Djava.awt.headless=true --enable-native-access=ALL-UNNAMED %HZ_JAVA_OPTIONS% -cp "%JAR%" HzCli %*
exit /b %ERRORLEVEL%
