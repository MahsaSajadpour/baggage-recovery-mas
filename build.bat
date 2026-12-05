@echo off
rem Windows build. Put jade.jar in lib\ first (from JADE-bin-4.6.0.zip).
if not exist lib\jade.jar (echo Copy jade.jar to lib\jade.jar first & exit /b 1)
if exist out rmdir /s /q out
mkdir out
dir /s /b src\main\java\*.java > sources.txt
javac --release 17 -encoding UTF-8 -cp lib\jade.jar -d out @sources.txt
del sources.txt
echo Build OK. Run: run.bat S1
