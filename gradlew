#!/bin/sh
# Gradle wrapper bootstrap (standard). Android Studio regenerates the .jar on import.
DIRNAME=$(dirname "$0")
APP_HOME=$(cd "$DIRNAME" && pwd)
exec gradle "$@"
