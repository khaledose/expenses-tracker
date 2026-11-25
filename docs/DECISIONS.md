# Decisions

## Phase 0 — AndroidX / network versions vs AGP 8.13.2

The plan's newest library versions are built for `compileSdk 37` / AGP `9.1.0`, while this
phase is explicitly pinned to AGP `8.13.2` / `compileSdk 36`. `checkDebugAarMetadata`
rejected them. The newest versions that still build against AGP 8.13.2 / compileSdk 36
were selected:

| Declared | Used | Reason |
| --- | --- | --- |
| Compose BOM `2026.11.01` | `2026.06.01` | BOM 2026.11.01 resolves Compose UI/Foundation `1.13.0` and Material3 `1.5.0`, whose AAR metadata requires compileSdk 37 and AGP 9.1.0. BOM 2026.06.01 resolves Compose `1.11.4` and Material3 `1.4.0` (minCompileSdk 35, min AGP 8.6.0). |
| Lifecycle `2.11.1` | `2.10.0` | `lifecycle-*-compose:2.11.1` requires compileSdk 37 / AGP 9.1.0; `2.10.0` requires compileSdk 35 / AGP 8.6.0. |
| OkHttp `5.5.1` | `5.4.0` | `okhttp-android:5.5.1` requires compileSdk 37; `5.4.0` requires compileSdk 36. |
| AndroidX Core (unspecified) | `1.18.0` | `core-ktx:1.19.1` requires compileSdk 37 / AGP 9.1.0; `1.18.0` requires compileSdk 36 / AGP 8.9.1. |

Everything else (Room 2.8.5, WorkManager 2.12.0, DataStore 1.3.0, Hilt dependencies 2.58,
AndroidX Hilt 1.4.0, SQLCipher 4.20.0, LiteRT-LM 0.20.0, kotlinx-serialization 1.13.0,
activity-compose 1.13.0) is unchanged.

## Phase 0 — Hilt version

- **Declared by plan:** Hilt `2.60.1`
- **Used:** Hilt `2.58`
- **Reason:** `com.google.dagger:hilt-android-gradle-plugin:2.60.1` fails configuration with
  `The Hilt Android Gradle plugin is only compatible with Android Gradle plugin (AGP) version 9.0.0 or higher (found Android Gradle Plugin version 8.13.2)`.
  The project is pinned to AGP `8.13.2`. Hilt `2.59` drops the explicit version
  check but references `com.android.build.api.artifact.ScopedArtifact$POST_COMPILATION_CLASSES`,
  which is not available in AGP 8.13.2, so configuration still fails; `2.59.1` reintroduces
  the AGP 9 check. Hilt `2.58` is the newest release that configures against AGP 8.13.2 and
  keeps the same Hilt/AndroidX Hilt dependency line (`androidx.hilt:hilt-*:1.4.0`).
- **Impact:** No API change for this phase. Revisit when AGP 9 is adopted.

## Phase 0 — Hilt / Kotlin metadata compatibility

Hilt 2.58's annotation processor bundles a `kotlin-metadata` reader that supports metadata
up to `2.3.0`. Kotlin `2.4.21` emits metadata `2.4.0` and its default stdlib carries
metadata `2.4.0`, so `hiltJavaCompileDebug` failed with:

```text
[Hilt] Provided Metadata instance has version 2.4.0, while maximum supported version is 2.3.0.
```

Workaround applied in `app/build.gradle.kts`:

- compile Kotlin with `-Xmetadata-version=2.3.0`;
- force `org.jetbrains.kotlin:kotlin-stdlib:2.3.21` for all configurations.

The runtime stdlib is therefore `2.3.21` while the Kotlin compiler remains `2.4.21`.
Revisit when the project can move to AGP 9 / Hilt 2.60+.

## Gradle 8.14.3

Kotlin 2.4.21 emits an informational warning that Gradle 8.14.3 will become unsupported
in Kotlin 2.5.0 (minimum 8.14.4). Gradle remains at the planned `8.14.3`; the warning does
not affect the build.
