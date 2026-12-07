# app/
역할: 화면·문구·테마, 공유 시트, 포그라운드 서비스·알림 수명, 권한 흐름, 조립이 바뀔 때 수정된다. Android app 모듈(`:app`), applicationId `io.github.gloriouslegacy.ytdownloader`
공개 진입점: 매니페스트 컴포넌트 — `MainActivity`(런처, EXTRA_TAB=history), `share/ShareActivity`(ACTION_SEND text/plain), `service/DownloadService`(foregroundServiceType=specialUse), `App`(Application)
의존: 들어오는 것 없음 · 나가는 것 core/(Engine·model), platform/(`PlatformPorts` 만), Compose BOM, AndroidX lifecycle·activity · 금지: youtubedl-android 직접 import, platform 내부 클래스, URL 파싱·검증·인자 생성 같은 규칙(core/rules 로)
| 파일(패키지 루트 기준) | 역할 |
|---|---|
| App.kt | Application + AppContainer(수동 DI): PlatformPorts(릴리스면 로그 최저 Info — F14) → Engine 1회, opener·logger·Notifier·ServiceController, engine.start() |
| MainActivity.kt · ui/Nav.kt | 단일 Activity(edge-to-edge, testTagsAsResourceId, 전체 imePadding 없음), 하단 탭과 설정 이동(enum 상태, BackHandler). 상단 바는 화면마다 AppTopBar |
| ui/common/ | AppTopBar(위·좌우 safeDrawing), FormatPicker(영상/음원 전환, 칩은 항상 한 행), ExpandableReason(사유 2줄 + 펼침), StopUpwardFling(빠르게 넘겨도 시트가 안 닫힘) |
| ui/main/MainScreen.kt · MainViewModel.kt · MainUiState.kt | F17 목록·FAB·더보기·맨 위 유지, onAction 하나, 순수 UiState.from. 추가 경고는 `EnqueueOutcome` 으로 계산, 경고 없으면 `MainMessage.Added` |
| ui/main/AddSheet.kt · InputUi.kt · SyncedField.kt · LogSheet.kt | F3·F17 추가 시트(입력 칸 로컬 상태·echo 무시, 낮은 높이면 전체 스크롤), F7 로그 시트(복사 200,000자 상한)와 시트 틀 `MainSheet` |
| ui/main/QueueList.kt · QueueRow.kt · RunningItem.kt · Banners.kt | 받는 중 → 대기 → 실패·건너뜀 → 완료(key=id), 큰 진행 표시, F1·F10·F12 배너(무채색 면 + 글자 버튼) |
| ui/history/HistoryScreen.kt · HistoryRow.kt · HistoryViewModel.kt · HistoryUiState.kt | F8·F19 기록(URL 줄 없음)·행 메뉴·전체 삭제, [다시 큐에] 경고는 `requeueWarning` 토스트 |
| ui/settings/SettingsScreen.kt · DefaultsSection.kt · ToolsSection.kt · AppInfoSection.kt · SettingsViewModel.kt | F9·F20 설정, F1·F2 도구, F12 앱 정보(`updateLink` — APK 또는 릴리스 페이지) |
| share/ShareActivity.kt · ShareSheet.kt · ShareViewModel.kt | F4·F18 공유 시트(반투명, excludeFromRecents), [시작] 뒤 serviceNeeded 최대 1초 대기 후 finish |
| service/DownloadService.kt · ServiceController.kt · Notifier.kt | F10 FGS: 시작=startForegroundService(START), 종료=startService(SHUTDOWN), 분기는 순수 `startAction`, 진행 알림은 Notifier 한 잠금 |
| ui/Texts.kt · ui/theme/Theme.kt · res/values{,-night}/themes.xml | 코드→문자열 id(`TextRes.resolve`), Android 12+ dynamic color·10~11 은 docs/design/ui.md 색 표, 창 테마(ActionBar 없음) |
| system/Opener.kt · NotifPermission.kt | 열기·공유·폴더·브라우저·알림 설정 Intent(결과 코드만), 13+ 권한 판정·프로세스당 1회 요청 |
| res/values{,-ko}/strings.xml · drawable/ic_*.xml · mipmap-anydpi-v26 | 모든 화면 문구(en 기본, ko), 화면 아이콘(24dp, tint 필요), F15 런처 아이콘(배경 #2869D0) |
테스트: ./gradlew :app:testDebugUnitTest (ko/en 키 집합·Texts 매핑·UiState·testTag 커버리지·색 표·서비스 판정) · 수동 점검 F13 목록
규칙: 사용자 문구는 res 에만, 코드(FailureReason·NotificationSpec)를 Texts.kt 로 번역. ViewModel 은 엔진 호출·표시 변환만(Context 없음). 요소에 `Modifier.testTag("<prototype id>")`. 아이콘은 drawable 만(글자 기호 금지), 색은 Material 역할만. 시트는 skipPartiallyExpanded + 아래 버튼 고정(추가 시트만 낮은 높이에서 예외). 진행 알림 갱신은 NotificationRules 의 1초 제한을 따른다. Composable 은 레이아웃만 80줄, 로직이 섞이면 50줄. detekt TooManyFunctions(11) 넘으면 파일을 나눈다. 앱 안 APK 다운로드·설치 금지(브라우저로 URL 만 연다)
ADR: docs/design/baseline.md (D1·D6·D7·D9·D11·D14), docs/design/spike-runtime.md, docs/design/app-plan.md (0004) · 화면 docs/design/ui.md, docs/spec/ui-redesign.md
