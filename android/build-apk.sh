#!/bin/bash
# يبني APK الإصدار. يمرر إعدادات البروكسي من البيئة إن وجدت دون كتابتها في ملفات.
set -e
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk17}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/workspace/tools/android-sdk}"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/workspace/tools/gradle-home}"
export GRADLE_OPTS="${GRADLE_OPTS:--Xmx1024m -Dfile.encoding=UTF-8}"
GRADLE="${GRADLE:-$HOME/workspace/tools/gradle-8.9/bin/gradle}"
export IQRA_LOCAL_MAVEN=1
"$GRADLE" "$@"
