# 0004 단계 3 잔여 + 단계 4(app 화면·서비스) 실행 계획
상태: 확정      날짜: 2026-12-01 (architect 초안 → 메인 확정)
확정 메모: Q1 = D2 프로퍼티(사용자 답) · Q2 = 0001 D13 유지(메인 결정, 기존 결정 그대로) · Q3 = 워크플로 1회 + 로컬 서명 빌드 덮어 설치(메인 결정, C5) · 단계 5 수동 점검은 x86_64 에뮬레이터로 하고 arm64 실기기는 릴리스 뒤 사용자 확인(사용자 답)

## 조건
단계 3 잔여(QueueEngine 분할 · F12 Engine 연결 · F2 교체 거절 · 후속 포트)와 단계 4(F3 · F4 · F5/F7 화면 · F8 · F9 · F10 서비스·알림 · F11 · F12 배너)를
implementer 발주(1건 = 완료 기준 1개 · 수정 파일 5개 이하)로 나눈다. 기준: 0001 baseline(D1·D5·D6·D7·D9·D11·D13), 0003 download-pipeline(D5·D6), `app/CLAUDE.md` 파일 표, prototype id.
표시: `[실측]` 명령·파일 근거 / `[추정]` / `[제안]` / `[모름]`.

### 현재 상태 (커밋 d11a954)
- core `Engine` 공개 함수 10개 [실측 Engine.kt]: `start` · `enqueue(text, origin)` · `command(QueueInput)` · `prepareTools` · `resetTools` · `updateYtDlp` · `updateSettings` · `deleteHistory` · `clearHistory` · `isMissing`. 흐름: `queue` · `tools` · `toolVersions` · `ytDlpNeedsNewApp` · `settings` · `history` · `logs` · `serviceNeeded`(StateFlow), `events`(QueueEvent) · `notifications`(NotificationSpec)(SharedFlow).
- detekt `TooManyFunctions` 는 설정 없이 기본값(클래스 11개부터 보고 [추정 — gradle/detekt.yml 에 항목 없음 실측]) → **Engine 은 이미 상한(10)이라 공개 함수를 하나도 더 못 붙인다**. QueueEngine 10개 · EffectWorker 9개 · YtDlpUpdater 7개 [실측].
- `AppUpdateCheck`(core, 85줄)는 있고 Engine 에 미연결(Engine.kt 128줄 주석) [실측]. `enqueue` 는 설정 스냅샷만 써서 **F4 시트 포맷·F8 [다시 큐에] 포맷을 넘길 길이 없다** [실측].
- platform 진입점 `PlatformPorts.create(context): Ports` · `PlatformPorts.paths(context): Paths` [실측].
- app: `MainActivity.kt`(빈 Surface 20줄) · `strings.xml`(app_name 1키, ko 동일) · `StringsKeySetTest` · `res/raw/ytdlp`. build.gradle.kts 에 Compose BOM·material3·activity-compose 있음, **lifecycle-viewmodel/runtime-compose·buildConfig 없음**. 매니페스트는 INTERNET + MainActivity 만 [실측].
- 350줄 초과: core `engine/QueueEngine.kt` 383(본문 유일), 테스트 `QueueEngineTest.kt` 390 · `DownloadJobTest.kt` 350(경계) [실측 wc].
- `LibraryTools.installYtDlp` 는 staged 를 원자 이동으로 소비한다(성공·실패 모두) [실측 LibraryTools.kt:72]. "이미 있음"은 `Location(path, uri = null)` 로 기록돼 F8 에서 재생목록 폴더처럼 보인다 [실측 SaveStep.kt:57·DownloadJob.kt:266].

## 결정

### D1 QueueEngine.kt 분할 (지금 도입)
`EffectWorker` 클래스와 `isolated()` 를 `engine/EffectWorker.kt` 로 옮기고 가시성을 `private` → `internal` 로만 바꾼다(약 125줄 이동 → QueueEngine ≈ 260줄). `QueueView`·`QueueEvent`·`EnqueueOutcome`·`QueueEngine` 공개 시그니처와 companion 상수는 그대로. 바뀌는 때: QueueEngine.kt = 액터·명령 수신, EffectWorker.kt = 효과 실행(프로세스 취소·작업 폴더·기록).
- 대안: 공개 타입 3개를 `engine/QueueView.kt` 로 옮김(≈ 35줄) — 효과 작은데 import 가 흩어짐. 기각. 테스트 `QueueEngineTest` 390줄 분할은 **후속**(본문 아님, 상한 500 안).

### D2 F12 Engine 노출 — 프로퍼티 `val appUpdate: AppUpdateCheck` (지금 도입 [제안])
- Engine 이 `AppUpdateCheck(ports.http, ports.clock, ports.logger, appVersion)` 를 만들고 `val appUpdate` 로 내놓는다. 화면: `engine.appUpdate.latest`(배너), `engine.appUpdate.check(manual = true)`(설정). 공개 함수 0개 추가.
- `start()`: 설정·기록 읽기 뒤 `launch { appUpdate.check(false) }` 를 **도구 준비와 무관하게** 병렬로(실패는 로그만, 시작 흐름을 막지 않음 — F12 완료 기준).
- 포기: 명세 F12 인터페이스 칸 `Engine.checkApp(manual)` 와 이름이 달라진다 → 메인이 F12 끝에 `[변경]` 한 줄, `core/CLAUDE.md` 진입점 줄 수정(메인).
- 대안 ⓑ `@Suppress("TooManyFunctions")` + `checkApp(manual)` — 명세 그대로지만 D11 승인 검사에 첫 예외가 생기고 facade 가 계속 붙는다. ⓒ `deleteHistory`·`clearHistory` 를 `history(op)` 하나로 합쳐 자리 확보 — API 흔들림 대비 얻는 것 1칸.

### D3 enqueue 포맷 지정 — 기본 인자 추가 (지금 도입)
`suspend fun enqueue(text, origin, format: Format? = null)` — null 이면 설정 포맷, 아니면 설정 스냅샷의 format 만 바꿈(음원이면 `UrlIntake.lockSubs` 가 자막 고정). F4 시트 포맷(T4.2: 설정 불변)과 F8 [다시 큐에](그 포맷 + 현재 옵션)가 같은 길을 쓴다. 함수 수 변화 없음. 호환: 기본값이라 기존 호출 그대로.

### D4 yt-dlp staged 보관 → 큐가 비면 교체 (지금 도입, 메인 결정안 구현)
- `YtDlpUpdater.replace`: SUMS 의 기대 해시를 얻은 뒤 **먼저 `Tools.sha256(staged)` 가 기대 해시와 같으면 다운로드를 건너뛴다**(재시작 시 3MB 재다운로드 제거 — 파일이 없으면 Err 라 그냥 받음 [추정: LibraryTools.sha256 은 없는 파일에 Err]). 게이트 거부(Denied)면 staged 를 두고 메모리 `pending = latest` 를 둔다.
- 새 함수 `installPending(gate): UpdateResult?`(pending 없으면 null): mutex 안에서 게이트 → `installYtDlp(staged)` → 해제. Updated 면 `ytdlpLastCheck` 저장·`needsNewApp=false`·pending 해제, 다시 Denied 면 pending 유지.
- Engine `start()` 안에서 `events.filterIsInstance<QueueEvent.Drained>()` 를 구독해 **별도 launch** 로 `installPending(queueEngine)` 호출(설치 검증 최대 20초 동안 events 수집을 막지 않게). Engine 공개 함수 0개 추가.
- 포트 변화 없음. 시각 규칙 유지: 교체 성공·최신일 때만 저장 → Denied 뒤 재시작은 24시간 규칙상 다시 확인하지만(getJson + SUMS 수 KB) 해시가 같으면 받지 않는다.
- 포기: pending 은 메모리라 오프라인 재시작 때는 staged 가 있어도 교체하지 않는다(다음 온라인 시작 때 해결). staged 정리 포트 없음 → 해시 불일치 staged 는 다음 다운로드가 덮어쓴다(3MB 잔존 허용) — **후속**.
- 대안: pending 태그·해시를 `tools.json`/Settings 에 저장해 오프라인 시작에도 교체 — 저장 형식(schema) 변경이 생겨 되돌리기 어렵다. 지금 안 함.

### D5 후속 포트 선별
| 포트 | 단계 4 필요 | 결정 |
|---|---|---|
| MediaSaver 이미 있음 uri | **필요** — F8 "이미 있음" 단일 영상 행 [열기]·F10 완료 알림 탭이 파일 대신 폴더로 감 | 지금: `MediaSaver.find(rel, name): IoResult<String?>`(Ok(null)=없음) **추가**, `exists` 는 유지(호출처·스모크 테스트 무변경). SaveStep 이 find 로 uri 를 Location 에 채움 |
| WorkDir 파일 1개 삭제 | 아님(긴 재생목록 공간 문제 신호 때) | 후속 |
| staged 정리 | 아님(D4) | 후속 |
| history load 예외 시 백업 | 아님(화면 무관, 손상은 이미 .bak) | 후속 |

### D6 app 패키지 구조와 ViewModel ↔ Engine (지금 도입)
- 패키지(루트 `io.github.gloriouslegacy.ytdownloader`): `App.kt`(Application + `AppContainer`), `MainActivity.kt`, `ui/Nav.kt`, `ui/Texts.kt`, `ui/theme/Theme.kt`, `ui/main/*`, `ui/history/*`, `ui/settings/*`, `share/*`, `service/*`, `system/*` — `app/CLAUDE.md` 표 그대로 + 화면별 `*UiState.kt`(아래).
- 화면마다 **Route / Screen 분리**: `XxxRoute()` 는 ViewModel 을 얻어 `collectAsStateWithLifecycle()` 후 `XxxScreen(state, onAction)` 호출. Screen 이하 Composable 은 상태 없는 레이아웃만(testTag = prototype id).
- ViewModel 1개 = 화면 1개(Main·History·Settings·Share 4개 — 0001 D6 Hilt 조건 8개 미만). 생성은 `viewModelFactory { initializer { XxxViewModel((app as App).container.engine) } }`. 입력은 `fun onAction(action: XxxAction)` **하나**(sealed) — detekt TooManyFunctions 회피 + 명령 목록이 한 파일에 보임.
- 상태: `combine(engine.queue, engine.tools, engine.settings, …)` → **순수 함수** `XxxUiState.from(...)`(별도 파일 `XxxUiState.kt`) → `stateIn(viewModelScope, WhileSubscribed(5_000), 초기값)`. 일회성(경고 토스트·저장 실패)은 `engine.events` + 명령 결과를 VM 의 `SharedFlow<UiMessage>` 로. UiState·UiMessage 는 문구가 아니라 코드(FailureReason·IntakeWarning 등)를 들고, Composable 이 `Texts` 로 `stringResource` 한다(VM 에 Context 없음).
- 테스트: UiState 순수 함수를 JVM 단위 테스트(기기·Engine 없음). VM 자체 테스트(0001 D5 "실제 Engine + 가짜 포트")는 **도입 조건**: core 가짜를 `java-test-fixtures` 로 내보낼 때(core build 변경 필요) — 지금 VM 은 combine·launch 만 남게 얇게 둔다.

### D7 내비게이션 — 라이브러리 없이 상태 1개 (지금 도입)
`ui/Nav.kt`: `enum Screen { Queue, History, Settings }` 를 `rememberSaveable` 로, 하단 `nav-queue`·`nav-history`, 상단 `btn-settings` → Settings, `BackHandler` 로 Settings → 직전 탭. 알림 탭(재생목록 완료 → 기록 탭)은 Intent extra `EXTRA_TAB`(상수는 `system/Opener.kt`) 를 MainActivity 가 `onCreate`·`onNewIntent` 에서 읽는다. 루트에 `Modifier.semantics { testTagsAsResourceId = true }` — 에뮬레이터 `uiautomator dump` 에서 testTag 가 resource-id 로 보여 runner 가 화면 요소를 셀 수 있다.
- 대안: Navigation Compose — 목적지 3개·인자 없음·딥링크 1개에 의존 1개와 route 문자열이 늘어난다. 도입 조건: 인자 있는 목적지나 화면 4개 이상.

### D8 서비스·알림 배치 (지금 도입, 0001 D7 구체화)
- `ServiceController`(App 스코프, AppContainer 가 생성·시작): `engine.serviceNeeded` 가 true 로 바뀌면 `startForegroundService(ACTION_START)`, false 면 시작한 적이 있을 때만 `startService(ACTION_SHUTDOWN)` — stopService 가 onStartCommand 보다 먼저 와 생기는 FGS 크래시 방지(service_notify_r2). 서비스 분기는 순수 함수 `startAction(action, foreground)`: START 만 `Notifier.enterForeground`(startForeground, 실패 시 stopSelf), SHUTDOWN 은 foreground 면 stopForeground+stopSelf·아니면 stopSelf, STOP 은 StopAll 후 새 인스턴스면 stopSelf. foreground 상태와 진행 알림 갱신은 Notifier 한 잠금 안(service_polish).
- `Notifier`(App 스코프): `engine.notifications` 수집 — `Progress` 는 서비스 알림 id 로 갱신(1초 제한은 core NotifyDriver 가 이미 함), `Done`·`Failed`·`Drained` 는 별도 id. 서비스가 이미 끝난 뒤 오는 Drained 도 보내야 해서 서비스 밖에 둔다. 채널 2개(진행 LOW·결과 DEFAULT). 탭: 단일 완료 → `Opener` 파일 열기, 재생목록 → MainActivity `EXTRA_TAB=history`.
- `DownloadService`(얇게): `onStartCommand` 에서 `ServiceCompat.startForeground(id, Notifier.initial, SPECIAL_USE)`, `ACTION_STOP`([중지]) → `engine.command(StopAll)`, `onTimeout` → `engine.command(QueueInput.SystemLimit)` + `stopSelf`.
- 알림 권한 요청(13+, 미허용): MainActivity 가 큐가 처음 활성일 때 프로세스당 1회 `RequestPermission`. 공유 시트 경로는 요청하지 않음(배너가 다음 앱 열 때 안내) [제안].
- 공유 시트 FGS 시작 제한 회피: ShareActivity 는 `enqueue` 뒤 `serviceNeeded == true`(최대 1초)를 기다린 다음 `finish()` — 보이는 Activity 가 있을 때 서비스가 시작되게 [추정, 에뮬레이터 확인 항목 E5].

### D9 문구 리소스 — 한 발주에서 일괄 (지금 도입, 권장)
`app_texts_theme` 발주가 명세 F1~F12 문구와 prototype 버튼·라벨을 ko/en 으로 한 번에 넣고(예상 130키 내외, 언어별 350줄 미만 [추정]) `ui/Texts.kt` 가 코드 → `@StringRes` 를 `when` 표로 매핑. 이후 화면 발주는 **strings.xml 을 수정하지 않는다** — 키가 모자라면 반환 open issue 에 적고, 메인이 모아 `app_texts_more` 1건으로 순차 발주.
- 대안: 화면별 `strings_<영역>.xml` 을 각 화면 발주가 소유 — 병렬 충돌은 없지만 ko/en 2파일이 발주마다 5파일 예산을 먹고, 공통 사유 문구(실패 사유·포맷)는 결국 한 파일에 둬야 한다.

### D10 build·매니페스트 — 한 발주 (지금 도입)
`app_build_manifest`: `app/build.gradle.kts` 는 **dependencies·buildFeatures 만**(서명·versionName·splits 블록은 건드리지 않음 — 다른 발주가 수정 중이라 그 발주가 끝난 뒤 시작), `buildConfig = true`, `lifecycle-viewmodel-compose`·`lifecycle-runtime-compose`·`androidx-core-ktx`(NotificationCompat·ServiceCompat)·테스트 `kotlinx-coroutines-test`. `gradle/libs.versions.toml` 에 버전. 매니페스트: `android:name=".App"`, `POST_NOTIFICATIONS`·`FOREGROUND_SERVICE`·`FOREGROUND_SERVICE_SPECIAL_USE`, `service/DownloadService`(`foregroundServiceType="specialUse"`, exported=false, `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`), `share/ShareActivity`(SEND text/plain, `@android:style/Theme.Translucent.NoTitleBar`, excludeFromRecents, 별도 taskAffinity). 같은 발주에서 `App.kt`(AppContainer: PlatformPorts → Engine(…, BuildConfig.VERSION_NAME) → start) 를 만들어 런처 실행 시 클래스 누락이 없게 한다.
- 주의: ShareActivity·DownloadService 클래스는 뒤 발주가 만든다 → 그 사이 `./gradlew lint`(MissingClass)는 단계 끝 E1 에서만 돌린다. 그 사이 공유·서비스 경로는 실행하지 않는다.

## 발주 목록

### 단계 3 잔여 (core·platform — 단계 4 화면 발주 전에)
| # | 이름 | Goal(완료 기준 1개) | 수정 파일 | 선행 | 병렬 그룹 |
|---|---|---|---|---|---|
| 1 | `s3_queue_split` | `:core:test :core:detekt :core:ktlintCheck` 통과 + QueueEngine.kt ≤300줄 + 공개 선언 diff 0 (D1) | core/src/main/kotlin/engine/QueueEngine.kt · engine/EffectWorker.kt(새) | — | G1 |
| 2 | `s3_app_update` | `EngineTest.startChecksAppOnceWithoutBlockingTools`(http 실패여도 tools Ready·autoCheck 진행, `appUpdate.latest` 반영) PASS (D2) | core/…/engine/Engine.kt · core/src/test/kotlin/engine/EngineTest.kt | — | G1 |
| 3 | `s3_media_find` | `FakesTest.findReturnsUriOnlyForExisting` PASS + `:platform:testDebugUnitTest` 컴파일 통과 (D5) | core/…/port/Ports.kt · platform/…/platform/MediaStoreSaver.kt · core/src/test/kotlin/fakes/FakeStores.kt · fakes/FakesTest.kt | — | G1 |
| 4 | `s3_share_format` | `EngineTest.enqueueFormatOverridesSnapshotWithoutSaving`(음원 지정 시 자막 끔 고정, settings 불변) PASS (D3) | Engine.kt · EngineTest.kt | 2 | G2 |
| 5 | `s3_exists_uri` | `ExistsUriTest.singleAlreadyExistsKeepsUri`(Done.location.uri = 가짜 uri, 기록 엔트리에도) PASS (D5) | core/…/engine/SaveStep.kt · engine/DownloadJob.kt · core/src/test/kotlin/engine/ExistsUriTest.kt(새) | 3 | G2 |
| 6 | `s3_staged_update` | `YtDlpUpdaterTest.deniedKeepsStagedAndInstallsOnDrained`(Denied → Drained 뒤 교체·시각 저장, 같은 해시 staged 면 download 0회) PASS (D4) | engine/YtDlpUpdater.kt · Engine.kt · YtDlpUpdaterTest.kt · EngineTest.kt · fakes/FakeToolsHttp.kt(필요 시) | 4 | G3 |

- Engine.kt·EngineTest.kt 를 2→4→6 이 순서대로 쓴다(같은 파일 동시 금지). 1·3 은 2 와 병렬.
- 단계 3 Note: Engine 공개 함수 10개 상한(D2) — 2·4·6 모두 함수를 늘리지 않는다. YtDlpUpdater 는 6에서 +2(installPending·staged 해시 비교)까지 여유.

### 단계 4 (app)
| # | 이름 | Goal(완료 기준 1개) | 수정 파일(app/src/… 생략: main/kotlin = M, test/kotlin = T) | 선행 | 병렬 그룹 |
|---|---|---|---|---|---|
| 7 | `app_build_manifest` | `./gradlew :app:assembleDebug` 성공 + 병합 매니페스트(`processDebugMainManifest` 산출)에 specialUse·POST_NOTIFICATIONS·SEND intent-filter·`.App` 존재 (D10) | app/build.gradle.kts(서명 블록 제외) · gradle/libs.versions.toml · M/../AndroidManifest.xml · M/App.kt(새) | 외부 서명 발주 | G4 |
| 8 | `app_texts_theme` | `TextsTest.everyCodeHasString`(FailureReason·IntakeWarning·ToolFailure·UpdateFailure·AppUpdateFailure·NotificationSpec·Format·Stage 전부) + `StringsKeySetTest` PASS (D9, F11) | res/values/strings.xml · res/values-ko/strings.xml · M/ui/Texts.kt(새) · M/ui/theme/Theme.kt(새) · T/TextsTest.kt(새) | — | G4 |
| 9 | `app_system` | `OpenTargetTest`(단일 완료=File(uri) · 재생목록=Folder(path) · 실패=None · uri 없는 완료=Folder) PASS | M/system/Opener.kt(새: 열기·공유·폴더·브라우저·알림 설정 Intent, EXTRA_TAB) · M/system/NotifPermission.kt(새) · T/OpenTargetTest.kt(새) | — | G4 |
| 10 | `main_state` | `MainUiStateTest`(요약 "N대기·N진행·N실패" 수 · 행 종류 6종 · [큐에 추가] 비활성 = 빈 입력∨도구 미준비∨toolGate · 진행 문자열 값 42%/3.1MB/s/0:37 · 배너 우선순위) PASS | M/ui/main/MainUiState.kt(새) · M/ui/main/MainViewModel.kt(새) · T/MainUiStateTest.kt(새) | 2·4·7·8 | G5 |
| 11 | `history_screen` | `HistoryUiTest`(행 4종 success/playlist/failed/missing · 실패 행 메뉴 [공유] 없음 · 최신 위 · 로컬 시각) PASS | M/ui/history/HistoryUiState.kt(새) · HistoryViewModel.kt · HistoryScreen.kt · HistoryRow.kt · T/HistoryUiTest.kt | 4·7·8·9 | G5 |
| 12 | `settings_screen` | `SettingsUiTest`(최대 N 0·1000 → 오류 코드·저장 안 함 · 자막 언어 형식 · [도구 다시 준비]·[지금 업데이트] 큐 활성 시 비활성 · 앱 정보 수동 확인 결과 3종) PASS | M/ui/settings/SettingsViewModel.kt(UiState 포함) · SettingsScreen.kt · ToolsSection.kt · AppInfoSection.kt · T/SettingsUiTest.kt | 2·7·8·9 | G5 |
| 13 | `share_sheet` | `ShareUiTest`(URL 0 → 시트 없음 · 4개 → 3개+"외 1개" · 도구 Preparing/Updating/Failed 별 [시작] 비활성·문구 · 시트 포맷이 enqueue 인자로만 감) PASS | M/share/ShareActivity.kt · ShareSheet.kt · ShareViewModel.kt(UiState 포함) · T/ShareUiTest.kt | 4·7·8·9 | G5 |
| 14 | `service_notify` | `ServiceControllerTest`(serviceNeeded false→true→true→false 에 start 1회·stop 1회, 가짜 starter) PASS | M/service/DownloadService.kt · ServiceController.kt · Notifier.kt · M/App.kt(조립 추가) · T/ServiceControllerTest.kt | 7·8·9 | G5 |
| 15 | `main_input` | 담당 id(`input-urls`…`url-warning`·`format-*`·`opt-*`·`banner-*`·`btn-tools-retry`·`btn-open-release`·`btn-notif-allow`) 가 소스에 testTag 로 전부 존재(grep 누락 0) + `:app:compileDebugKotlin detekt ktlintCheck` 통과 | M/ui/main/InputSection.kt · M/ui/main/Banners.kt | 10 | G6 |
| 16 | `main_queue` | 담당 id(`queue-summary`·`btn-stop-all`·`btn-resume`·`btn-clear-done`·`queue-*`·`btn-row-*`·`row-*`·`log-panel`·`log-text`·`btn-log-copy`) testTag 누락 0 + 같은 검사 통과 | M/ui/main/QueueList.kt · QueueRow.kt · LogPanel.kt | 10 | G6 |
| 17 | `app_nav` | `TestTagCoverageTest`(prototype 4개 html 의 id 중 `notif-*`·`toast-*`·`mock-*`·`mk-*` 제외 전부가 app 소스 testTag 로 존재) PASS | M/MainActivity.kt · M/ui/Nav.kt(새) · M/ui/main/MainScreen.kt(새) · T/TestTagCoverageTest.kt(새) | 10~16 | G7 |
| 18 | `stage4_check` (runner) | `./gradlew :app:testDebugUnitTest ktlintCheck detekt lint assembleDebug` 통과 + 에뮬레이터 점검 E1~E8 결과 표 | 없음(실행·로그만) | 17 | G8(단독, AVD 1개) |

- 병렬: G4(7·8·9)는 단계 3 과 겹쳐 시작 가능(app 파일만, 7 은 외부 서명 발주 뒤). G5(10~14) 5건 동시, G6(15·16) 2건 동시. App.kt 는 7 → 14 순차, 그 밖에 파일 공유 없음.
- 줄 수 예산 [추정]: InputSection ≈ 220 · QueueRow ≈ 180 · SettingsScreen ≈ 220 · Texts ≈ 200 · MainUiState ≈ 200 — 모두 350 미만. SettingsScreen 이 300을 넘으면 `NotifSection.kt` 로 나눈다(발주 12 안에서 파일 6개가 되면 `분할 필요` 반환 → AppInfoSection 을 별도 발주).
- 발주 수: 단계 3 6건 + 단계 4 11건(implementer) + runner 1건.

## 에뮬레이터 점검과 단계 5 순서
1. **E(에뮬레이터, 발주 18 runner, AVD od_api36 한 번에 하나)** — `adb install` 후 `uiautomator dump` 로 resource-id(testTag) 확인:
   E1 앱 데이터 지운 첫 실행 → `banner-tools-preparing` → `banner-tools-ready` 3초 뒤 사라짐(F1) · E2 URL 2줄+"hello" → 항목 2개·`url-warning`·입력창에 "hello" 남음(F3) · E3 진행 행 `row-progress-*`·`row-stage`, 완료 뒤 `nav-history` 에 행(F5/F7/F8) · E4 기록 행 메뉴·`dialog-clear-all`(F8) · E5 `am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT …` → `share-sheet`·[시작] → `dumpsys activity services` 에 DownloadService, `dumpsys notification` 에 진행 알림(F4·F10) · E6 설정 최대 N 0 → `set-max-n-error`, 재시작 후 값 유지(F9) · E7 `cmd uimode night yes/no` 재시작 없이 반영, `cmd locale set-app-locales <pkg> --locales en` 로 [Add to Queue](F11, 안 먹으면 기기 언어 변경 [추정]) · E8 앱 정보 `btn-app-update-check` → `app-update-msg`(F12, 네트워크 있는 상태) · 마지막에 `adb shell ps -A | grep -E 'python|ffmpeg|qjs'` 잔존 0.
2. 실패 항목은 메인이 해당 화면 발주의 `_r2` 로 고친 뒤 18을 다시(실패 항목만) 돌린다.
3. **단계 5 수동(사용자, arm64 실기기 — 에뮬레이터 통과 뒤)**, F13 테스트 줄 순서: ① 포맷 7종 실제 다운로드(QuickJS 경유, 재생목록 1개 포함) ② 공유 진입(유튜브 앱 → 시트 → 시작) ③ 앱 닫은 뒤 완료(최근 앱에서 지움) ④ 알림 3종·권한 거부 시에도 완료·설정 끔이면 ② 미발송 ⑤ 공용 폴더 노출(갤러리·음악 앱, "이미 있음" 행 [열기]) + F5 수동(비행기 모드 이어받기·진행 중 입력 반응 1초) ⑥ 업데이트 설치는 마지막: 릴리스 워크플로 1회(v1.0.0) → 같은 keystore 로 versionCode 올린 빌드를 위에 설치해 데이터 유지 확인.
- 이유: 에뮬레이터 자동 점검이 싸고 반복 가능하니 먼저, 실기기 점검은 사용자 시간을 쓰니 한 번에, 워크플로는 C5(1~2회)라 맨 끝.

## 근거
- Engine 함수 10개·detekt 기본 임계 → 공개 함수 추가 불가가 D2·D3·D4 의 공통 제약 [실측 Engine.kt, detekt.yml].
- installYtDlp 가 staged 를 소비 [실측 LibraryTools.kt:72] → 성공 경로에 정리 포트가 필요 없어 D4 가 포트 변경 0.
- 0001 D13 "Compose UI 테스트 도입 조건: 화면 회귀 2회" → 화면 발주 완료 기준을 UiState 순수 테스트 + testTag grep/커버리지 테스트로 둔다.
- 0001 D6 단방향 흐름·`collectAsStateWithLifecycle`·수동 DI → D6 그대로 구체화.

## 검토한 대안 (전체 계획)
- **대안 A: 화면 단위 세로 발주**(메인 화면 1건에 VM·UiState·섹션 전부) — 발주 수 ≈ 7 로 줄지만 메인 화면만 파일 8개라 5파일 규칙 위반, 1건 타임아웃 위험 큼. 기각.
- **대안 B: Compose UI 테스트(Robolectric JVM) 지금 도입** — 화면 발주마다 실제 클릭 테스트 이름을 완료 기준으로 쓸 수 있고 에뮬레이터 의존이 준다. 대가: 의존 2개(robolectric·ui-test-junit4), app 테스트 시간 증가, 0001 D13 변경(사용자 승인). 질문 Q2.
- **대안 C: 문구를 화면별 파일로** — D9 대안 참조.

## 결과
- 영향: core(engine 4파일·port 1·test 5), platform(MediaStoreSaver 1), app(새 파일 약 25개 + build·매니페스트).
- 메인 후속: 명세 F12 인터페이스 `[변경]`(D2), F4·F8 인터페이스에 `format` 인자(D3), `core/CLAUDE.md`(진입점·EffectWorker 행·MediaSaver.find), `app/CLAUDE.md`(UiState 파일·system/NotifPermission), `docs/structure.md` 변경 없음.
- 로그(0001 D10): ServiceController `op=fgs-<n> event=fgs.start|stop`, Notifier `notify kind=… item=<id>`, VM 은 명령 실패만 `ui.action action=… ok=false`.
- 후속(이번 계획 밖): WorkDir 파일 1개 삭제, staged 정리, history load 예외 백업, QueueEngineTest 분할, VM testFixtures.

## 사용자 확인 질문
- Q1 F12 노출 방식 — 권장 D2 프로퍼티 `appUpdate` / ⓑ `@Suppress` + `checkApp` / ⓒ history 함수 합치기.
- Q2 화면 테스트 — 권장 0001 D13 유지(UiState 순수 테스트 + testTag 커버리지 + 에뮬레이터 점검) / Robolectric Compose UI 테스트 지금 도입.
- Q3 업데이트 설치 점검 — 권장 워크플로 1회 + 로컬 서명 빌드로 덮어 설치 / 워크플로 2회(v1.0.0·v1.0.1).
