# app/
역할: 화면·문구·테마, 공유 시트, 포그라운드 서비스·알림 수명, 권한 흐름, 조립이 바뀔 때 수정된다. Android app 모듈(`:app`), applicationId `io.github.gloriouslegacy.ytdownloader`
공개 진입점: 매니페스트 컴포넌트 — `MainActivity`(런처, EXTRA_TAB=history), `share/ShareActivity`(ACTION_SEND text/plain), `service/DownloadService`(foregroundServiceType=specialUse), `App`(Application)
의존: 들어오는 것 없음 · 나가는 것 core/(Engine·model), platform/(`PlatformPorts` 만), Compose BOM, AndroidX lifecycle·activity · 금지: youtubedl-android 직접 import, platform 내부 클래스, URL 파싱·검증·인자 생성 같은 규칙(core/rules 로)
| 파일(패키지 루트 기준) | 역할 |
|---|---|
| App.kt | Application + AppContainer(수동 DI): PlatformPorts(릴리스면 로그 최저 Info — F14) → Engine 1회, opener·logger·Notifier·ServiceController, engine.start() |
| MainActivity.kt · ui/Nav.kt | 단일 Activity(testTagsAsResourceId), 큐·기록 탭과 설정 화면 이동(enum 상태, BackHandler) |
| ui/main/MainScreen.kt · MainViewModel.kt · MainUiState.kt | 메인 화면 LazyColumn 조립·권한 요청·클립보드, onAction 하나, 순수 UiState.from(abis 는 Factory 가 `Build.SUPPORTED_ABIS` 주입) |
| ui/main/InputSection.kt · InputUi.kt · SyncedField.kt · Banners.kt | F3 입력·포맷·옵션(입력 칸 로컬 상태·echo 무시), 도구/업데이트/알림 권한 배너(F1·F10·F12 — 버튼은 배너 LocalContentColor, 업데이트는 APK 있으면 [APK 내려받기]) |
| ui/main/QueueList.kt · QueueRow.kt · LogPanel.kt | F5 큐(`LazyListScope.queueItems`, key=id)·행 버튼, F7 진행 표시·로그 패널(복사 200,000자 상한, [지우기]=ClearLogs·줄 있을 때만 활성) |
| ui/history/HistoryScreen.kt · HistoryRow.kt · HistoryViewModel.kt · HistoryUiState.kt | F8 기록·행 메뉴·전체 삭제 |
| ui/settings/SettingsScreen.kt · ToolsSection.kt · AppInfoSection.kt · SettingsViewModel.kt | F9 설정, F1·F2 도구, F12 앱 정보(`updateLink` — APK 또는 릴리스 페이지, abis 는 SettingsScreen 본문에서 읽음) |
| share/ShareActivity.kt · ShareSheet.kt · ShareViewModel.kt | F4 공유 시트(반투명, excludeFromRecents), [시작] 뒤 serviceNeeded 최대 1초 대기 후 finish |
| service/DownloadService.kt · ServiceController.kt · Notifier.kt | F10 FGS: 시작=startForegroundService(START), 종료=startService(SHUTDOWN), 분기는 순수 `startAction`, foreground 상태·진행 알림은 Notifier 한 잠금 |
| ui/Texts.kt · ui/theme/Theme.kt | 코드→문자열 id 매핑(`TextRes.resolve`), F11 시스템 다크 모드·dynamic color |
| system/Opener.kt · NotifPermission.kt | 열기·공유·폴더·브라우저·알림 설정 Intent(결과 코드만), 13+ 권한 판정·프로세스당 1회 요청 |
| res/values/strings.xml · res/values-ko/strings.xml | 모든 화면 문구(en 기본, ko, 126키) |
| res/mipmap-anydpi-v26 · drawable/ic_launcher_foreground.xml · values/ic_launcher_colors.xml | F15 적응형 런처 아이콘(배경 #3A6EA5, 흰 화살표 벡터 = 전경·흑백), 알림 아이콘은 시스템 것 |
테스트: ./gradlew :app:testDebugUnitTest (ko/en 키 집합·Texts 매핑·UiState·testTag 커버리지·서비스 판정) · 수동 점검 F13 목록
규칙: 사용자 문구는 res 에만, 코드(FailureReason·NotificationSpec)를 Texts.kt 로 번역. ViewModel 은 엔진 호출·표시 변환만(Context 없음). 요소에 `Modifier.testTag("<prototype id>")`. 진행 알림 갱신은 NotificationRules 의 1초 제한을 따른다(app 에서 다시 안 함). Composable 은 레이아웃만 80줄, 로직이 섞이면 50줄. detekt TooManyFunctions(파일·클래스 11) 넘으면 파일을 나눈다. 앱 안 APK 다운로드·설치 금지(브라우저로 URL 만 연다)
ADR: docs/design/baseline.md (D1·D6·D7·D9·D11·D14), docs/design/spike-runtime.md, docs/design/app-plan.md (0004)
