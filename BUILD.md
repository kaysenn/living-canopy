# Building the jar
Option A (local): install JDK 21 + Gradle 8.8+, then in this folder:
    gradle wrapper --gradle-version 8.10.2
    ./gradlew build
Jar: build/libs/living-canopy-1.0.0.jar (drop into mods/ with Fabric Loader 0.16+ and Fabric API for 1.21.1).

Option B (no install): push this folder to a GitHub repo; the included workflow builds it.
Download the jar from Actions > latest run > Artifacts.

If compile errors appear, they will most likely be Yarn name differences; paste them and I'll fix them.
