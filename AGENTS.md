# Setup and running the application locally on Emulator
Before running tests on this Android application, run `.\set-env-variables.ps1` on Windows or `source ./set-env-variables.sh` on Macos to set the appropriate Android SDK environment variables.

# Project
Android mobile budgeting app (Kotlin). Application code lives in `app/src/main`, unit tests in
`app/src/test`, instrumentation/UI tests in `app/src/androidTest`. Build and tests run through the
Gradle wrapper (`gradlew` / `gradlew.bat`).

# Testing and troubleshooting
When developing, assume the Android emulator is running, if does not run you can start it: `android emulator start medium_phone`.
