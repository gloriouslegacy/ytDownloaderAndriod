# gradle/
역할: Gradle wrapper 와 버전 카탈로그(`libs.versions.toml`) — 의존 버전을 올리거나 추가할 때 수정된다
공개 진입점: `libs.versions.toml`(모든 모듈의 의존 버전은 여기서만), `wrapper/gradle-wrapper.properties`
의존: 들어오는 것 루트 `settings.gradle.kts`·각 모듈 `build.gradle.kts` · 나가는 것 없음
| 파일 | 역할 |
|---|---|
| libs.versions.toml | Kotlin·AGP·Compose BOM·coroutines·serialization·youtubedl-android(0.18.1)·detekt·ktlint 버전 |
| wrapper/ | gradle-wrapper.jar·properties (손으로 고치지 않고 `./gradlew wrapper` 로) |
규칙: 모듈 build 파일에 버전 숫자를 직접 쓰지 않는다. youtubedl-android 버전을 바꾸면 spike(docs/design/spike-runtime.md) S1~S5 를 다시 돌린다
ADR: docs/design/baseline.md (D14)
