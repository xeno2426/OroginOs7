# Lessons Learned — Lumen Home

> Read this file at the start of every session.
> Append every bug, build failure, performance regression, MIUI quirk, or user correction using the exact structure below.

## Entry Template

```markdown
### YYYY-MM-DD — Short Title
- **Problem**: What went wrong (exact error or symptom).
- **Cause**: Verified root cause (do not speculate; mark `Unverified` until proven).
- **Fix**: What resolved it.
- **Rule**: Preventive rule to follow going forward.
```

---

## Logged Lessons

### 2026-12-24 — Codespace Default JDK 25 & Gradle Native Init Failure
- **Problem**: Default `java` is OpenJDK 25, and running `gradle -v` failed with `Failed to load native library 'libnative-platform.so' for Linux amd64`.
- **Cause**: Unwritable default `~/.gradle` inside restricted execution environment prevented Gradle from extracting `libnative-platform.so`, and SDKMAN's default symlink points to JDK 25 instead of JDK 17.
- **Fix**: Pin `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64`, generate a Gradle 8.10.2 wrapper (`./gradlew`) compatible with AGP 8.7.3 and Kotlin 2.0.21, and use a writable `GRADLE_USER_HOME` when needed.
- **Rule**: Always invoke `./gradlew` with `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64` (never bare `java` / system Gradle 9.x).

### 2026-12-24 — AGP 8.7 Lint `ExpiredTargetSdkVersion` & `kotlinOptions` Deprecation
- **Problem**: Targeting API 29 (`targetSdk = 29`) triggers lint error `ExpiredTargetSdkVersion` under AGP 8.7+, and `kotlinOptions { jvmTarget = "17" }` emits a Kotlin 2.0 deprecation warning.
- **Cause**: Play-focused lint rules expect newer `targetSdk`; Kotlin 2.0 migrated DSL configuration to `kotlin { compilerOptions { ... } }`.
- **Fix**: Disabled `ExpiredTargetSdkVersion` in `app/build.gradle.kts` with an inline comment explaining the sideloaded Android 10 target, and migrated to `kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }`.
- **Rule**: Keep `minSdk = 29` and `targetSdk = 29` with `ExpiredTargetSdkVersion` disabled, and use `compilerOptions` DSL in Gradle Kotlin scripts.
