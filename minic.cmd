@echo off
rem Runs minic: minic run examples\sum.mini   (build it first: mvnw package)
java -jar "%~dp0target\minic.jar" %*
