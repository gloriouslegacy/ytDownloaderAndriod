# ytDownloader Android — 프로젝트 규칙

Kotlin + Jetpack Compose + youtubedl-android(0.18.1) 안드로이드 앱. Mac 버전(github.com/gloriouslegacy/ytDownloaderMac)의 동작·포맷 규칙을 따르되 코드는 재사용하지 않는다.

## 문서
- 요구사항 `docs/requirements/android-app.md` · 명세 `docs/spec/android-app.md`(F1~F15)
- 구조 `docs/structure.md` · 기준선 ADR `docs/design/baseline.md` · spike 계획 `docs/design/spike-runtime.md` · 로드맵 `docs/roadmap.md`
- 화면 목업 `prototype/*.html`(버리는 목업, 요소 id 는 Compose `testTag` 로 이어받음)

## 빌드·테스트 (로컬 Linux, JDK 17 + Android SDK)
- `./gradlew :core:test` — 순수 규칙·엔진(기기 없음, 가장 자주)
- `./gradlew :platform:testDebugUnitTest :app:testDebugUnitTest`
- `./gradlew ktlintCheck detekt lint` — 승인된 자동 검사(D11)
- `./gradlew assembleDebug` — ABI split 디버그 APK 2개
- `./gradlew :platform:connectedDebugAndroidTest` — spike·스모크(에뮬레이터/실기기)
- GitHub Actions 릴리스(`.github/workflows/release.yml`)는 구현 완료 뒤 최종 1~2회만 돌린다(C5). 개발 중 CI 워크플로를 추가하지 않는다.

## 공통 규칙
- 의존 방향: `app` → `platform` → `core`, `app` → `core`. 역행 금지. `app` 은 `platform` 의 `PlatformPorts` 만 쓴다.
- `core` 는 android·파일·네트워크·프로세스·시계를 직접 쓰지 않는다(포트 뒤로). 규칙(rules/)은 순수 함수.
- 사용자에게 보이는 문구는 `app/src/main/res/values{,-ko}/strings.xml` 에만. core·platform 은 사유·상태를 코드로 낸다. ko/en 키 집합은 항상 같다.
- 문구 말투 "~어요/~해 주세요". 명세에 있는 문구는 그대로 쓴다.
- yt-dlp 인자는 리스트(셸 문자열 조립 금지), URL 앞에 `--`, `--ignore-config` 항상.
- 저장 JSON 에 `schema` 필드, 없는 키는 기본값. 키 이름 변경은 schema 올림 + 이관.
- 줄 수: 파일 350줄 목표(상한 500), 함수 50줄(표 형태 `when`·레이아웃 전용 Composable 80줄). 넘으면 `분할 필요` 로 반환.
- 로그: `Logger` 포트, 태그 `ytd`, 한 줄 `event key=value`, 상관 ID `item=<id> attempt=<n>` · `op=<이름>-<n>`.
- 버전 숫자는 `gradle/libs.versions.toml` 에만.

## 금지
- youtubedl-android 를 `platform` 밖에서 import, 라이브러리 내장 업데이터(updateYoutubeDL) 사용.
- Deno·Node 등 다른 JS 런타임 추가(C3), 저장소 권한(READ/WRITE_EXTERNAL_STORAGE·MANAGE_EXTERNAL_STORAGE) 요청(C7).
- 앱 안 APK 설치(REQUEST_INSTALL_PACKAGES), Google Play 전용 API.
- applicationId `io.github.gloriouslegacy.ytdownloader`·공용 폴더 이름 `ytDownloader`·파일명 규칙 변경(되돌리기 어려움 — 사용자 승인 필요).
- 릴리스 keystore·비밀번호를 레포에 커밋.
