@echo off
if not exist out call build.bat
java -cp "lib\jade.jar;out" brs.Main %*
