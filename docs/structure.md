# 구조 색인 (확정 2026-12-01 · 근거 docs/design/baseline.md)

의존은 아래 방향 한쪽만: `app` → `platform` → `core`, `app` → `core`. `core` 는 안드로이드·I/O 를 모르고, `app` 은 `platform` 의 공개 진입점 `PlatformPorts` 만 쓴다(나머지는 `internal`).

| 모듈 | 역할 (무엇이 바뀔 때 수정되나) | 의존 |
|---|---|---|
| `core` (Gradle `:core`, Kotlin/JVM) | 규칙(`rules/`: yt-dlp 인자·파일명·저장 폴더·진행 줄·실패 매핑·URL 줄·공유 텍스트·큐 상태 머신·설정/기록 검증·버전 비교·알림 규칙)과 흐름(`engine/`: 큐 액터·항목 실행·도구 준비/교체·설정/기록 저장·앱 업데이트 확인), 도메인 타입(`model/`), 포트 8종(`port/`) | kotlin stdlib, kotlinx-coroutines-core, kotlinx-serialization-json |
| `platform` (Gradle `:platform`, Android library) | 포트의 실제 구현: youtubedl-android 실행·도구 준비·yt-dlp 교체, 자식 프로세스 정리, MediaStore 저장, HTTP, JSON 원자 쓰기, 작업 폴더, 시계, Logcat (V2 공급원) | core, youtubedl-android library·ffmpeg 0.18.1, AndroidX core |
| `app` (Gradle `:app`, Android app) | 조립 루트(`App`·`AppContainer`), Compose 화면(메인·기록·설정)·ViewModel, 공유 시트 `ShareActivity`, 포그라운드 서비스·알림, 문구 res(ko/en)·테마, Intent(열기·공유·브라우저) | core, platform(`PlatformPorts` 만), Compose BOM, AndroidX lifecycle·activity |
| `prototype` | 버리는 목업(제품 코드가 import 안 함). 화면 요소 id 는 Compose `testTag` 로 이어받음 | 없음 |
| `.github/` | 릴리스 워크플로 1개(F13, 최종 1~2회만 실행) | — |
| `gradle/` | wrapper·버전 카탈로그 `libs.versions.toml`(모든 의존 버전) | — |

모든 폴더에 안내 `CLAUDE.md` 가 있다(require-md, baseline D12).

설계 문서: `design/baseline.md`(경계·포트·패턴·규칙·F 배치, 0001) · `design/spike-runtime.md`(가정 A1~A6 검증·FGS 유형, 0002). `design/download-pipeline.md`(항목 1개 실행 흐름·이미 있음 판정·마커·효과 순서·도구 준비/업데이트, 0003 초안).
