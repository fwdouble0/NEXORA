# NEXORA

Android bootstrap project for a Minecraft Bedrock hosted-runtime research project.

## Current milestone
- Android app shell
- Detects the installed `com.mojang.minecraftpe` package
- Displays Minecraft version and device ABI list
- Loads a minimal ARM64 native library
- GitHub Actions debug APK build

## Important
This milestone does **not** launch or host Minecraft yet. It only verifies package visibility and establishes the Kotlin/C++ build foundation. Hosted runtime, split-APK asset staging, native dependency loading, and in-game integration are separate engineering milestones.

## Build
GitHub Actions runs `gradle assembleDebug` on pushes to `main` and manual workflow dispatches.
