# 0001 구조 기준선 — Gradle 모듈 3개(core · platform · app)
상태: 확정      날짜: 2026-12-01 (사용자 승인 2026-12-01 — 끝의 '승인 결과' 절)

## 조건
S1~S12, Q1(UI 무정지)·Q2(프로세스·임시 파일 미잔존)·Q3(손상 파일 내성)·Q4(앱을 닫아도 큐 완주), C1(API 29+, arm64-v8a·x86_64)·C2(Kotlin + Compose + youtubedl-android)·C3(QuickJS)·C4·C5(GitHub Releases, ABI 별 서명 APK)·C7(MediaStore 공용 폴더)·C8(ko/en·시스템 테마), V1 포맷 프리셋·V2 유튜브 대응(JS 런타임·인자·바이너리 공급원)·V3 유튜브 외 사이트. 고정: 엔진은 yt-dlp, 쿠키·로그인 범위 밖.
한 줄: 규칙과 흐름은 안드로이드를 모르는 JVM 모듈에, 실제 I/O(youtubedl-android·MediaStore·HTTP·파일)는 포트 뒤 안드로이드 라이브러리 모듈에, 화면·문구·포그라운드 서비스는 앱 모듈에 둔다.

## 결정

### D1 모듈 경계·의존 방향 (지금 도입)
Gradle 멀티 모듈 3개. 의존은 위→아래 한 방향이고 Gradle 의존 목록이 역행을 컴파일 오류로 막는다.

```
:app (Android app: Compose 화면·ViewModel·ShareActivity·DownloadService·알림·문구 res·조립 루트)
   │  implementation            │ implementation
   ▼                            ▼
:platform (Android library)  ──▶ :core (Kotlin/JVM: model · rules · port · engine)
 (포트의 실제 구현, youtubedl-android 를 아는 유일한 모듈)
```

| 모듈 | 바뀌는 때 | 허용 의존 | 금지 |
|---|---|---|---|
| `:core` (JVM) | yt-dlp 인자·진행 줄·실패 매핑·큐 규칙·설정 키·기록 규칙·버전 비교(rules), 유스케이스 순서·저장 시점(engine) | kotlin stdlib, kotlinx-coroutines-core, kotlinx-serialization-json | android.*(모듈상 불가), java.io.File·java.nio.file 쓰기, java.net, ProcessBuilder, `System.currentTimeMillis` 직접 호출(Clock 포트) |
| `:platform` (Android lib) | 외부 I/O 방식 — youtubedl-android 버전·호출 방식, 프로세스 종료, MediaStore, HTTP, JSON 파일 쓰기 (V2 공급원) | :core, youtubedl-android `library`·`ffmpeg` 0.18.1, AndroidX core | :app, Compose, 사용자 문구(문자열 res 없음 — 코드만 반환) |
| `:app` (Android app) | 화면·문구·테마, 서비스·알림 수명, 권한 흐름, 조립 | :core, :platform(공개 진입점 `PlatformPorts` 만), Compose BOM, lifecycle·activity-compose | youtubedl-android 직접 import, `:platform` 내부 클래스(모두 `internal`), 규칙 로직(파싱·검증)을 ViewModel 에 두기 |

- 패키지 내부 규칙(`:core`): `rules/` 는 순수 함수만(포트·코루틴·로그 없음). `engine/` 은 `port/` 와 `rules/` 를 쓰고 rules 는 engine 을 모른다. [제안] 소스 폴더는 Kotlin 관례대로 공통 루트 패키지 `io.github.gloriouslegacy.ytdownloader` 를 생략(`core/src/main/kotlin/rules/…`) — 되돌리기 쉬움.
- 근거 한 줄: 가장 위험한 의존(youtubedl-android, 가정 A1~A3 높음)이 깨져 대체되면 `:platform` 하나만 바뀐다. 규칙·흐름은 기기·android.jar 없이 `./gradlew :core:test` 로 돈다.

### D2 I/O 경계 (지금 도입) — 포트는 `:core port/`, 구현은 `:platform`, 가짜는 `:core` 테스트
| 포트 | 실제 구현(`:platform`) | 가짜 | 타임아웃·재시도·인증·실패 모드 | 측정(로그) |
|---|---|---|---|---|
| `YtDlpRunner` — `run(args, runId, onLine): Exit` · `cancel(runId)` | `LibraryYtDlpRunner`(youtubedl-android `execute(request, processId, redirectErrorStream=true, callback)`) + `ProcessReaper` | 줄·종료 코드·지연 스크립트 `FakeRunner` | 다운로드 무제한(사용자 취소), 자동 재시도 없음. 취소 = 라이브러리 `destroyProcessById` → `ProcessReaper` 가 앱 uid 의 남은 자식(python·ffmpeg·qjs)에 SIGTERM → 3초 → SIGKILL. 블로킹 호출은 `Dispatchers.IO` | `item= attempt= exit= dur_ms= forced_kill= leftover=` |
| `Tools` — `prepare(): ToolVersions` · `versions()` · `installYtDlp(staged): Verify` · `reset()` | `LibraryTools`(`YoutubeDL.init`·`FFmpeg.init`, 버전 명령 4개, yt-dlp 백업→교체→`--version` 검증→실패 시 복원) | 상태 표 `FakeTools` | 버전 명령 20초. 부분 파일은 실패 시 삭제(F1). 라이브러리 내장 업데이터는 쓰지 않음(검증 없이 기존 파일을 먼저 지움 [실측 `YoutubeDLUpdater.kt`]) | `op=tools-prepare-<n> step= ms= ok=` |
| `Http` — `getJson(url)` · `download(url, dest)` | `JavaHttp`(HttpURLConnection) | 응답 표 `FakeHttp` | 연결 10초, 메타 요청 읽기 15초, 파일 받기는 30초 무수신이면 실패(전체 상한 없음). 재시도 없음(F2·F12 는 다음 시작·수동 버튼이 재시도). 인증 없음(GitHub 비인증 60회/시간 [추정]), `User-Agent: ytDownloaderAndroid/<ver>` | `op= status= ms= bytes= ratelimit_remaining=` |
| `TextStore` — `read(name)` · `write(name, text)` · `backup(name)` | `FileTextStore`(filesDir, 임시 파일→`Files.move(ATOMIC_MOVE)`) | 메모리 맵(쓰기 실패 주입) | 쓰기 실패는 오류 반환(F8·F9 토스트), 앱은 계속 | `op=store name= ok=` |
| `WorkDir` — `itemDir(id)` · `clearPartials(id)` · `delete(id)` · `deleteAll()` · `outputs(id)` | `FileWorkDir`(`noBackupFilesDir/work/<item-id>/`) | 메모리 트리 | 시작 시 `deleteAll()`(F5·F10 잔여 정리) | `item= op=workdir bytes=` |
| `MediaSaver` — `exists(rel, name)` · `save(file, rel, name, mime): Uri` · `isAlive(uri)` | `MediaStoreSaver`(Video·Audio 컬렉션, `RELATIVE_PATH`, `IS_PENDING` 1→복사→0, 실패 시 행 삭제) | 메모리 `FakeMediaSaver` | 로컬 I/O, 타임아웃 없음. 실패 → "파일을 저장하지 못했어요"(F6). 권한 없이 자기 앱 파일만 조회되는 것을 "이 앱이 만든 파일" 판정에 쓴다 [추정 — spike S7] | `item= op=save ms= bytes= mime=` |
| `Clock` — `now(): Instant` | `SystemClock` | 고정 시각 | F2 24시간·F8 완료 시각·F7 알림 1초 제한 | — |
| `Logger` — `log(level, event, fields)` | `LogcatLogger`(android.util.Log) | 기록용 리스트 | 실패 없음 | — |

- 알림·포그라운드 서비스·Intent(열기·공유·브라우저)·권한은 **포트가 아니다**: 엔진이 `StateFlow`/`SharedFlow` 로 상태·이벤트를 내보내고 `:app` 이 받아 처리한다. 무엇을 언제 보낼지는 `:core rules/NotificationRules`(순수)가 정해 T10.1·T10.2 를 JVM 에서 돈다.
- 경로(앱 전용 폴더·도구 경로)는 `:platform` 이 구해 `Paths`/`ToolPaths` 값으로 `:core` 에 주입한다.

### D3 도메인 타입 (지금 도입, `:core model/`)
`ItemId(Long, 세션 내 증가)`, `Format`(7종 enum — V1), `ItemOptions`(F3 스냅샷: format·subs{on, lang}·thumbnail·structured·maxN·singleOnly — 불변 data class), `QueueItem{id, url, options, title, state, attempt}`, `ItemState`(Waiting/Running{progress, stage, n/m}/Done{alreadyExists, location}/Failed{reason, keepPartial}/Skipped), `FailureReason`(Unavailable{raw}/LoginRequired/NoSpace/Postprocess/ToolMissing/SaveFailed/SystemLimit/Partial{failed,total}/Raw{text} — **문구가 아니라 코드**, `:app` 이 res 로 번역), `Progress{percent, speedBps, etaSec}`, `Stage`(Downloading/Converting/Saving), `Settings`(F9 키 + `ytdlpLastCheck`), `HistoryEntry{id, title, url, format, finishedAt(epoch ms), failure: FailureReason?(null=성공), location}`(구현 반영 2026-12-01), `ToolId`(YtDlp/Ffmpeg/Ffprobe/QuickJs), `ToolVersions`, `ToolsState`(NotReady/Preparing/Ready/Failed{code}/Updating), `NotificationSpec`(Progress/Done/Failed/Drained + 인자).

### D4 데이터 소유권 (지금 도입)
| 데이터 | 유일한 쓰기 주체 | 위치·형식 |
|---|---|---|
| 큐 | `engine/QueueEngine`(코루틴 액터 1개) | 메모리만(F3). 프로세스가 죽으면 사라짐(F10) |
| `settings.json` | `engine/SettingsService` | filesDir, `{"schema":1, ...}` |
| `history.json` | `engine/HistoryService` | filesDir, `{"schema":1, "entries":[...]}` 최신 위, 500 상한, 손상 시 `.bak` |
| 도구 준비 기록(yt-dlp 버전·출처 apk/update·준비한 versionCode) | `:platform LibraryTools` [변경 2026-12-01 · 메인 결정: 포트에 칸이 없어 platform 이 관리] | `noBackupFilesDir/youtubedl-android/ytd-tools.properties`(schema 1, reset 시 함께 삭제 → APK 판으로 재준비) |
| 라이브러리 폴더 `noBackupFilesDir/youtubedl-android/**` + 라이브러리 SharedPreferences | `:platform LibraryTools` 만(라이브러리 내부 구조에 기대는 코드는 이 파일 한 곳) | 라이브러리 형식 |
| `work/<item-id>/` | `engine/DownloadJob` → `WorkDir` | yt-dlp `-P temp:`·`-P home:` 를 여기로. 성공·건너뜀·변환 실패 시 삭제, 다운로드 단계 실패는 `.part` 유지(F5) |
| MediaStore 행 | `engine/DownloadJob` → `MediaSaver` (생성만, 삭제하지 않음 — F8 은 기록만 지움) | `Movies/ytDownloader/…`, `Music/ytDownloader/…` |
| 앱 로그 | 모두 `Logger` 경유 | Logcat |
- **되돌리기 어려움**: applicationId(업데이트 설치·데이터 경로의 정체성), 릴리스 서명 키, JSON 형식, 공용 폴더 이름(`ytDownloader`)과 파일명 규칙(바꾸면 "이미 있음" 판정이 깨져 재다운로드). 그래서 `schema` 필드를 처음부터 넣고 키 추가는 "없으면 기본값"(F9). 키 이름 변경·삭제는 schema 올림 + 읽기 시 이관(새 키 쓰기·옛 키 읽기 1 릴리스 → 옛 키 제거), 롤백은 옛 앱이 모르는 키를 무시하는 규칙으로 보장.

### D5 인터페이스 (변경 축·I/O 경계에만)
- 지금 도입: D2 의 포트 8개(각각 실제 + 가짜 두 구현이 지금 있다).
- V1 포맷: trait/interface 아님. `Format` enum + `rules/YtDlpArgs` 표 + `rules/Placement`(영상/음원 폴더·확장자·mime) → 새 포맷 1개 = core 3파일 + `strings.xml` 2개(ko/en) = 5파일·2모듈. UI 칩은 `Format.entries` 로 그린다(UI 코드 수정 없음).
- V2 유튜브 대응: 인자는 `rules/YtDlpArgs` 1파일. JS 런타임 경로·바이너리 공급원은 `:platform`(`LibraryTools`·`LibraryYtDlpRunner`)과 `app/src/main/res/raw/ytdlp`(D14). yt-dlp 업데이트 소스 URL 은 `rules/ToolSources` 상수. 공급원을 통째로 바꾸면(라이브러리 대체) `:platform` 만 바뀐다 — 이것이 D1 의 3모듈 근거.
- V3 다른 사이트: 지금 수정 0파일(URL 규칙은 http/https 전체, 포맷 선택자·실패 매핑·구조화 폴더 필드가 사이트 무관). **도입 조건**: 사이트별 인자가 처음 필요해지면 `rules/SiteProfile`(URL 호스트 → 추가 인자 표) 1파일을 `YtDlpArgs` 앞에 둔다. interface 로 만들지 않는다(표로 충분할 때까지).
- 그 밖(엔진 facade 인터페이스, Repository 인터페이스 등): 두 번째 구현체가 생기면. ViewModel 테스트는 실제 `Engine` + 가짜 포트로 한다.

### D6 패턴 (지금 도입)
- 큐 = **순수 상태 머신 + 코루틴 액터**. `rules/QueueMachine.apply(state, input) -> (state, effects)`(Start/Cancel/Finished/Drained/ToolGate), `engine/QueueEngine` 이 `Channel` 하나로 UI 명령·실행 결과·서비스 시간 한도를 순서대로 처리한다. 푸는 문제: [건너뛰기]·[중지]와 프로세스 종료가 경쟁하는 것, F2 "큐 진행·대기 중이면 교체 거부"와 "교체 중 추가 비활성"을 같은 소유자가 판정하는 것.
- 상태 관리: 단방향 데이터 흐름. 엔진 `StateFlow<QueueView>`·`StateFlow<ToolsState>`·`StateFlow<Settings>` + 일회성 `SharedFlow<EngineEvent>`(토스트·알림). 화면별 ViewModel 이 `StateFlow<UiState>` 로 조합, Compose 는 `collectAsStateWithLifecycle`. ViewModel 은 엔진 호출과 표시 변환만, 규칙은 `:core`.
- DI: **수동 DI** — `App : Application` 의 `AppContainer` 가 `PlatformPorts.create(context)` → `Engine(ports, paths, appVersion)` 를 1회 만들고 Activity·Service 가 꺼내 쓴다. Hilt **도입 조건**: 조립 루트가 2개 이상(예: 다른 프로세스 서비스)이 되거나 ViewModel 이 8개를 넘어 생성 코드가 반복될 때.
- 스레딩(Q1): 엔진 스코프 = `SupervisorJob + Dispatchers.Default`(Application 수명), yt-dlp 실행·파일·HTTP 는 `Dispatchers.IO`. 진행 값은 `StateFlow` 로 합쳐져(conflate) 화면 갱신 폭주가 없다. 로그 줄은 100ms 묶음으로 `LogBuffer`(5,000줄) 스냅샷에 반영.
- 계층 이름(클린 아키텍처·헥사고날)은 쓰지 않는다. 포트는 가짜 테스트와 V2 공급원 교체 때문에만 둔다.
- 화면 요소: Compose `Modifier.testTag("<prototype id>")` 로 목업 id 를 그대로 쓴다.

### D7 백그라운드 실행·포그라운드 서비스 (지금 도입, A5 결정)
- 다운로드 코루틴은 엔진(Application 스코프)에 있고, `DownloadService`(포그라운드 서비스)는 **프로세스를 살려 두는 역할 + 진행 알림**만 한다. `ServiceController` 가 엔진 상태를 구독해 대기·진행 1개 이상 & 중지 아님이면 `startForegroundService`, 0개·중지면 서비스가 `stopSelf`.
- 유형: **`specialUse`** [사용자 결정 2026-12-01 — 시간 한도 없음 우선] (`FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` 권한, 매니페스트 `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE">` 에 용도 한 줄 "사용자가 요청한 영상 다운로드 큐 실행"). Android 14 미만(API 29~33)은 유형 선언만 무시되고 같은 서비스로 동작 [추정]. 시스템이 서비스를 멈추게 하는 경우(`onTimeout` 이 오는 미래 정책 등)를 위해 F10 경로는 그대로 둔다: `onTimeout`/강제 중단 → `engine.onSystemLimit()` → 진행 항목 Failed(SystemLimit, keepPartial) + 큐 중지 → `stopSelf`(F10 T10.6, 가짜 입력으로 JVM 시험). 전환 조건: specialUse 가 정책상 막히면 `dataSync` 로(매니페스트 1줄 + 권한 1줄, 6시간 한도 [실측 https://developer.android.com/develop/background-work/services/fgs/timeout] 는 같은 F10 경로가 처리).
- 시작 조건: 큐 활성화는 항상 사용자 조작(앱 화면·공유 시트·알림 [중지] 제외)에서 시작되므로 백그라운드 FGS 시작 제한에 걸리지 않는다 [추정 — spike S6 에서 공유 시트 경로 확인].
- 공유 시트: `ShareActivity`(반투명 테마, `excludeFromRecents`, 별도 `taskAffinity`) + Compose `ModalBottomSheet` — 공유한 앱 위에 뜨고 같은 프로세스의 같은 엔진을 쓴다(F4).

### D8 캐시 — 도입 안 함
응답 시간·처리량 품질 속성이 없다. F2 는 24시간 규칙, F12 는 시작당 1회라 호출 수가 이미 적다. **도입 조건**: 로그에 GitHub 403/429 가 보이면 최신 버전 조회 결과를 `tools.json` 에 TTL 1시간으로 둔다(무효화 책임 `ToolsService`).

### D9 줄 수 상한 (지금 도입)
- 파일: Kotlin(본문·테스트) 목표 350줄(모듈 예산), 게이트 상한 500. `strings.xml` 도 언어별 350 넘으면 `strings_<영역>.xml` 로 나눈다.
- 함수: 50줄. 예외: 표 형태 `when`(인자 표·매핑 표)과 레이아웃만 있는 `@Composable` 은 80줄까지(로직이 섞이면 50).
- 넘을 신호가 오면 implementer 는 `분할 필요` 로 반환. 경계는 D1 "바뀌는 때"와 F 배치 표의 파일 단위.

### D10 로그 (지금 도입)
- 라이브러리: 없음(`android.util.Log` 를 감싼 `Logger` 포트 1개). `:core rules/` 는 로그를 쓰지 않는다(값 반환), `engine/`·`:platform`·`:app` 만 `Logger` 로 쓴다.
- 형식: 태그 `ytd`, 메시지 한 줄 `event key=value ...` — 예: `item finished item=17 attempt=1 exit=1 dur_ms=5321 reason=Unavailable`. 여러 줄 값(yt-dlp 출력 꼬리)은 줄마다 `line=` 이벤트로 나눈다.
- 상관 ID: 큐 항목 `item=<ItemId> attempt=<n>`(라이브러리 processId 도 `item-<id>-<attempt>`), 도구 `op=tools-prepare-<n>`·`op=ytdlp-update-<n>`, 앱 확인 `op=appcheck`, 서비스 `op=fgs`.
- 측정할 것: 항목별 종료 코드·소요 ms·실패 사유 코드·강제 종료 여부·종료 뒤 남은 프로세스 수, 도구 준비 단계별 ms, 업데이트 받은 바이트·검증 결과, MediaStore 저장 ms. yt-dlp 원문은 실패 시 마지막 50줄만 Logcat, 전체는 UI 로그 패널(F7). 로그에 인자를 쓸 때 쓰는 마스킹 함수 `YtDlpArgs.maskForLog` 를 지금 둔다(대상 목록은 비어 있음 — 쿠키 도입 시 채움).
- 파일 로그 **도입 조건**: adb 없이 실기기 문제를 봐야 하는 보고가 생기면 `filesDir/logs/`(3일 회전) + 설정 "로그 내보내기"(명세 변경 필요).

### D11 자동 검사 — 아래 표의 '켬' 전부 승인(2026-12-01), 뼈대 단계 첫 작업으로 설정
| 검사 | 제안 | 이유 |
|---|---|---|
| 의존 방향 | Gradle 모듈 의존(추가 도구 없음) + `:platform` 클래스 `internal`(공개는 `PlatformPorts` 하나) + detekt `ForbiddenImport` 로 `:core` 에서 `java.io.File`·`java.nio.file`·`java.net`·`java.lang.ProcessBuilder` 금지 | 규칙 3개, 린터 하나로 끝남 |
| ktlint (ktlint-gradle 플러그인, `./gradlew ktlintCheck`) | 켬 | 비용 0, 형식 논쟁 제거 |
| detekt (`./gradlew detekt`, 기본 규칙 + LongMethod 50·`ignoreAnnotated: Composable`·LargeClass 끔) | 켬 | D9 함수 상한을 자동 신호로 |
| Android Lint (`./gradlew lint`, `MissingTranslation`·`ExtraTranslation` error) | 켬 | F11 키 누락을 빌드 실패로 |
| 문자열 키 집합 테스트 (`:app` JVM 테스트가 `values/`·`values-ko/` XML 키 집합 비교) | 켬 | T11.1 을 Lint 와 별개로 빠르게 |
| Konsist(아키텍처 테스트) | 끔 — 도입 조건: 패키지 규칙 위반이 리뷰에서 2회 | 지금은 모듈·internal 로 충분 |
| Compose 전용 detekt 규칙 | 끔 — 도입 조건: 재구성 성능 문제 보고 | — |

### D12 모듈 안내 파일 전체 적용 (`FABLE_REQUIRE_FOLDER_MD`) — 켬 (승인 2026-12-01)
모듈 3개(`core/`·`platform/`·`app/`)에 한 장씩, 하위 폴더는 상위 안내로 통과. `prototype/` 은 이미 있음. `gradle/`(wrapper·`libs.versions.toml`)·`.github/`(F13) 에도 안내 한 장씩 둔다(사용자 결정). 루트 Gradle 파일(`settings.gradle.kts`·`build.gradle.kts`·`gradle.properties`·`gradlew`·`gradlew.bat`)은 `FABLE_ROOT_ALLOW` 등록이 필요할 것 [추정].

### D13 테스트 전략 (지금 도입)
- **JVM 단위 테스트(기기 없음)가 기본**: `:core` 는 순수 Kotlin/JVM 이라 `./gradlew :core:test` 가 android.jar 스텁 없이 돈다. JUnit 4 + kotlin-test + kotlinx-coroutines-test(가상 시간). 대상 규칙: 인자 생성(T6.1~6.6), 진행 줄 파싱·단계(T7.1~7.5), 큐 상태 전이·재시도·중지(T5.1~5.6), 실패 매핑(T5.5), 설정/기록 검증·손상 파일(T8·T9, 가짜 `TextStore`), 버전 비교·24시간(T1.4·T2.2·T12), URL 줄·공유 텍스트(T3·T4), 알림 규칙·1초 제한(T10.1·10.2·7.4), 엔진 흐름(T1.1~1.3·T2·T5·T6.7·T8.4·T10.3~10.6, 가짜 포트).
- `:platform`: JVM 테스트는 순수 도우미만(`/proc` 상태 줄 파싱 등). 실제 라이브러리·MediaStore 는 `androidTest`(에뮬레이터·실기기, `./gradlew :platform:connectedDebugAndroidTest`) — spike 계측 코드를 그대로 스모크 테스트로 남긴다.
- `:app`: JVM 테스트는 문자열 키 집합(T11.1)과 리소스 매핑(`FailureReason`·`NotificationSpec` → 문자열 id 빠짐없음). Compose UI 테스트 **도입 조건**: 화면 회귀 2회.
- 테스트 위치: 모듈마다 `src/test/kotlin/<영역>Test.kt`(공개 API 대상, 파일 350줄). 실제 다운로드·공유 진입·알림·앱 종료 후 완주는 F13 수동 점검 목록.
- 명령: `./gradlew :core:test` · `./gradlew :platform:testDebugUnitTest :app:testDebugUnitTest` · `./gradlew ktlintCheck detekt lint`(승인 시) · `./gradlew assembleDebug`. 개발 PC 에 JDK 17·Android SDK(platform 34~36)·x86_64 API 36 이미지가 있음 [실측 `java -version`·`ls ~/Android/Sdk`].

### D14 빌드·식별자 (지금 도입, 일부 승인 필요)
- applicationId·namespace: `io.github.gloriouslegacy.ytdownloader` (승인 2026-12-01 — 되돌리기 어려움). minSdk 29, targetSdk·compileSdk 36(설치된 최신 [실측 `platforms/android-36`]) [제안].
- youtubedl-android `library`·`ffmpeg` **0.18.1**(2025-11-16, 최신 릴리스 [실측 GitHub releases API]). 0.18.1 은 `libqjs.so` 를 4개 ABI 에 넣고 모든 실행에 `--js-runtimes quickjs:<nativeLibraryDir>/libqjs.so`·`--ffmpeg-location` 을 자동으로 붙인다 [실측 PR #338 `YoutubeDL.kt`] → C3 의 QuickJS 번들을 우리가 직접 할 필요가 없을 수 있다(QuickJS-NG 여부는 spike S2).
- 네이티브 라이브러리 추출(라이브러리 요구 [실측 README]): AGP 9.5 는 매니페스트 속성을 거부하므로 `packaging { jniLibs { useLegacyPackaging = true } }` 로 지정 → 병합 매니페스트에 `extractNativeLibs=true` [실측 S0]. ABI 는 split `include`(arm64-v8a·x86_64)만으로 제한(`abiFilters` 와 같이 쓰면 AGP 거부 [실측]), ABI split APK 2개(디버그 각 87·90MB [실측 S0]), versionCode = `기본 versionCode × 10 + ABI 코드(1=arm64, 2=x86_64)` [제안 — F13].
- APK 에 든 yt-dlp: 라이브러리 기본 `R.raw.ytdlp` 는 lazy-extractors 빌드(ytdlp-lazy)라 EJS 동봉 여부가 [모름]. 공식 zipimport `yt-dlp` 에는 yt-dlp-ejs 가 동봉된다 [실측 yt-dlp wiki EJS]. **도입 조건**: spike S3 에서 기본 yt-dlp 로 JS 처리 실패 시 `app/src/main/res/raw/ytdlp` 에 공식 `yt-dlp` 를 두어 라이브러리 리소스를 덮어쓴다(앱 리소스 우선 병합 [추정]).
- 버전 카탈로그 `gradle/libs.versions.toml`. Kotlin·AGP·Compose BOM 버전은 뼈대 작업에서 최신 안정판으로 고정 [모름 — 지금 조회 안 함].

## 근거
- 변경 축 3개가 고칠 곳 1~2곳으로 모인다: V1 = core rules 3파일 + 문구, V2 = `YtDlpArgs`(인자) 또는 `:platform`(런타임·공급원), V3 = 지금 0 / 조건부 `SiteProfile` 1파일.
- 외부 I/O 8종(프로세스·도구 준비·HTTP·JSON 파일·작업 폴더·MediaStore·시계·로그)이 전부 포트 뒤라 명세 T 대부분이 JVM 가짜로 돈다. 알림·서비스는 엔진 상태의 구독자라 포트 없이 규칙(`NotificationRules`)만 JVM 에서 시험한다.
- youtubedl-android 를 직접 읽은 결과가 경계를 정했다 [실측 master `YoutubeDL.kt`]: ① `destroyProcessById` 는 `pstree -p <processId 문자열> | grep -oP …` 로 자식을 죽이는데 인자가 PID 가 아니라 호출자가 준 문자열이고, toybox 에 `pstree`·`grep -P` 가 있는지 [모름] → Q2 를 라이브러리에 맡길 수 없어 `ProcessReaper` 를 둔다. ② 내장 업데이터는 검증 없이 기존 yt-dlp 를 먼저 지운다 → F2 "실패 시 기존 유지"를 위해 업데이트는 엔진이 직접(`Http` + `Tools.installYtDlp`). ③ `init` 은 `@Synchronized` 블로킹 압축 해제 → IO 디스패처에서 호출(Q1). ④ stderr 는 `redirectErrorStream=true` 일 때만 줄 콜백으로 온다 → 실패 매핑(F5)용 `ERROR:` 줄을 받으려 이 옵션을 쓴다.
- 문구를 `:app` res 한 곳에 두면 F11 키 집합 검사가 하나로 끝난다. 그래서 `:core`·`:platform` 은 사유·상태를 코드로만 낸다(Mac 기준선 D3 과 같은 원칙).

## 검토한 대안
| 안 | 내용 | 얻는 것 | 포기하는 것 | 판정 |
|---|---|---|---|---|
| A 단일 `:app` | 한 모듈 안 패키지 `core/`·`platform/`·`ui/` + detekt `ForbiddenImport` | 설정 파일 1벌, 시작이 가장 빠름 | 규칙 코드의 android·I/O 금지와 UI 의 라이브러리 직접 호출 금지를 린터·리뷰로만 막음, 규칙 테스트도 AGP 단위 테스트(android.jar 스텁 "not mocked" 함정), 라이브러리 교체 시 수정 범위가 앱 전체로 퍼질 수 있음, 안내 파일 1장에 파일 40개 | **되돌리기 쉬움**(나중에 모듈 추출). 사용자가 단순함을 우선하면 이 안 |
| B `:core` + `:app` | 규칙·엔진만 JVM 모듈로 | core 순수성은 컴파일러가 보장 | youtubedl-android 와 Compose 가 같은 모듈 — V2 공급원 교체·spike 실패 대안이 화면 모듈을 건드림, `:app` 안내 1장이 30줄을 넘김 | 차선 |
| **C(채택) `:core` + `:platform` + `:app`** | D1 | A·B 의 장점 + 위험 의존 격리, 모듈마다 안내 30줄 안 | Gradle 파일 1벌 더, 포트 조립(`PlatformPorts`) 코드 ~40줄 | 채택 |
| D 4개 이상(`:engine` 분리 또는 Now-in-Android 식 feature 모듈) | 기능별 모듈 | 빌드 병렬성·더 세밀한 경계 | 1인·F 13개에 설정 비용 과다, 기능 간 공유(큐·설정)가 많아 모듈 간 API 가 늘어남 | 기각. 도입 조건: `:core` 가 파일 30개를 넘거나 화면 기능이 독립 배포 단위가 될 때 |
| E WorkManager 로 큐 실행 | 항목마다 Worker + `setForeground` | 프로세스 재시작 후 재개 기반 | 큐는 메모리만(F3)이 명세, 순차·건너뛰기·중지를 WorkManager 체인으로 표현하면 상태 머신이 둘로 쪼개짐, 내부적으로 결국 FGS | 기각. 도입 조건: 큐 영속(재시작 후 이어받기) 요구가 생기면 |
| F FGS 유형 `specialUse` | 시간 한도 없음 | F10 시간 한도 처리가 사실상 불필요 | 용도가 "데이터 받기"로 명확한데 특수 용도로 신고하는 것, Play 심사 대상(Play 미배포라 지금은 무관), 향후 정책 변화 [모름] | 차선 — 6시간 한도가 실사용에서 걸리면 전환(매니페스트 1줄 + 권한 1줄, 되돌리기 쉬움) |
| G 사용자 시작 데이터 전송 작업(UIDT, JobScheduler) | 구글 권장 다운로드 경로 | 시간 한도 없음 | Android 14+ 전용 → API 29~33 은 FGS 경로를 따로 유지해야 함(구현 2벌) | 기각(C1) |
| H 스택 변경: youtubedl-android 대신 Python·yt-dlp·ffmpeg 직접 패키징 | 버전·종료 동작 완전 통제 | Python 크로스 빌드 파이프라인 유지 비용 | 기각(C2 확정). spike 실패 시 대안으로만 → `design/spike-runtime.md` |

## 결과
- 영향 모듈: 전부(새 프로젝트). 안내 초안 `docs/nav-drafts/{core,platform,app}.md`.
- 첫 구현 작업(승인 시): ① 뼈대(3모듈·버전 카탈로그·매니페스트·ABI split) + D11 승인 검사 ② `design/spike-runtime.md` 순서대로 spike(`:platform` androidTest). spike 결과가 나오기 전엔 F5·F6 실행 경로를 구현하지 않는다(규칙 `:core rules/` 는 병행 가능).
- 구현 규칙: D9 줄 수, D10 로그·상관 ID, yt-dlp 인자는 리스트(셸 없음)·URL 앞에 `--`, `--ignore-config` 항상.
- 다음 설계 문서(로드맵 단계 착수 전 architect): `design/download-pipeline.md`(F5·F6·F7: 출력 마커·이미 있음 판정 시점·`-P temp:`/`home:`·이어받기·MediaStore 이동) — spike 결과 반영.

## F 배치 (명세 배치 칸용 · 예상 증가 줄 수, 본문 / 테스트 별도)
| F | 배치 모듈(파일) | 본문 | 테스트 |
|---|---|---|---|
| F1 | core `engine/ToolsService.kt`·`rules/Versions.kt`(yt-dlp 날짜 버전 비교) · platform `LibraryTools.kt`·`PlatformPorts.kt` · app `ui/main/Banners.kt`·`ui/settings/ToolsSection.kt` | ~470 | ~200 |
| F2 | core `engine/YtDlpUpdater.kt`·`rules/Versions.kt`(24h)·`rules/ToolSources.kt` · platform `JavaHttp.kt`·`LibraryTools.kt`(installYtDlp) · app `ui/settings/ToolsSection.kt` | ~330 | ~160 |
| F3 | core `rules/UrlIntake.kt`·`engine/QueueEngine.kt`(enqueue) · app `ui/main/InputSection.kt`·`ui/main/MainViewModel.kt` | ~380 | ~160 |
| F4 | core `rules/ShareText.kt` · app `share/ShareActivity.kt`·`share/ShareSheet.kt`·`share/ShareViewModel.kt` | ~320 | ~70 |
| F5 | core `rules/QueueMachine.kt`·`rules/FailureMapper.kt`·`engine/QueueEngine.kt`·`engine/DownloadJob.kt` · platform `LibraryYtDlpRunner.kt`·`ProcessReaper.kt`·`FileWorkDir.kt` · app `ui/main/QueueList.kt`·`ui/main/QueueRow.kt` | ~1,150 | ~450 |
| F6 | core `model/Format.kt`·`rules/YtDlpArgs.kt`·`rules/FileNames.kt`·`rules/Placement.kt`·`engine/DownloadJob.kt`(저장) · platform `MediaStoreSaver.kt` | ~560 | ~300 |
| F7 | core `rules/ProgressParser.kt`·`rules/LogBuffer.kt` · app `ui/main/QueueRow.kt`(진행 표시)·`ui/main/LogPanel.kt` | ~280 | ~160 |
| F8 | core `rules/HistoryRules.kt`·`engine/HistoryService.kt` · platform `FileTextStore.kt`·`MediaStoreSaver.kt`(isAlive) · app `ui/history/HistoryScreen.kt`·`HistoryRow.kt`·`HistoryViewModel.kt`·`system/Opener.kt` | ~600 | ~160 |
| F9 | core `rules/SettingsRules.kt`·`engine/SettingsService.kt` · platform `FileTextStore.kt`(F8 공유) · app `ui/settings/SettingsScreen.kt`·`SettingsViewModel.kt` | ~560 | ~180 |
| F10 | core `rules/NotificationRules.kt`·`engine/QueueEngine.kt`(onSystemLimit) · app `service/DownloadService.kt`·`service/ServiceController.kt`·`service/Notifier.kt`·`ui/main/Banners.kt`(권한 안내) · 매니페스트 | ~500 | ~140 |
| F11 | app `res/values/strings.xml`·`res/values-ko/strings.xml`·`ui/Texts.kt`(코드→문자열 id)·`ui/theme/Theme.kt` | ~420 | ~50 |
| F12 | core `rules/Versions.kt`(semver)·`engine/AppUpdateCheck.kt` · app `ui/main/Banners.kt`·`ui/settings/AppInfoSection.kt` | ~200 | ~90 |
| F13 | `.github/workflows/release.yml` · `app/build.gradle.kts`(split·versionCode·서명) · `README.md` | ~200 | 워크플로 1회 |

- 예산 초과 예측(파일 350): core `engine/QueueEngine.kt`(F3·F4·F5·F10·F2 게이트가 모임) ≈ 280~320 → 선분할로 상태 전이는 처음부터 `rules/QueueMachine.kt`(≈220)에 두고 항목 실행은 `engine/DownloadJob.kt`(≈250)로 분리(표에 반영). app `ui/main/QueueList.kt` 는 행을 `QueueRow.kt` 로, `ui/settings/` 는 `ToolsSection.kt`·`AppInfoSection.kt` 로, `ui/history/` 는 `HistoryRow.kt` 로 처음부터 나눈다. platform `LibraryTools.kt` ≈ 230(라이브러리 내부 경로 의존이 모두 여기).
- 모듈 합계(본문 추정): core ≈ 2,400 · platform ≈ 800 · app ≈ 2,700.

## 승인 결과 (사용자 2026-12-01)
1. 모듈 구조: C 3모듈 — 승인.
2. applicationId `io.github.gloriouslegacy.ytdownloader` — 승인.
3. FGS 유형: `specialUse` — 사용자 결정(권장 dataSync 대신). D7 반영, 대안 F 는 '전환 조건'으로.
4. D11 자동 검사 전체 묶음 — 승인.
5. D12 require-md 켬 + `gradle/`·`.github/` 안내 한 장씩 — 승인.
6. QuickJS: 동봉 `libqjs.so` 가 QuickJS-NG 가 아니어도 yt-dlp 요구 하한(QuickJS 2023-12-9) 이상이고 spike 에서 유튜브가 받아지면 허용(C3 를 'QuickJS 계열'로 완화) — 승인.
7. 가정 A7(MediaStore Audio 컬렉션이 webm/opus '오디오 원본'을 받는지) — spike S7 결과를 본 뒤 결정(거부되면 명세 F6 변경 질문).
