# app/
역할: 화면·문구·테마, 공유 시트, 포그라운드 서비스·알림 수명, 권한 흐름, 조립이 바뀔 때 수정된다. Android app 모듈(`:app`), applicationId `io.github.gloriouslegacy.ytdownloader`
공개 진입점: 매니페스트 컴포넌트 — `MainActivity`(런처), `share/ShareActivity`(ACTION_SEND text/plain), `service/DownloadService`(foregroundServiceType=specialUse), `App`(Application)
의존: 들어오는 것 없음 · 나가는 것 core/(Engine·model), platform/(`PlatformPorts` 만), Compose BOM, AndroidX lifecycle·activity · 금지: youtubedl-android 직접 import, platform 내부 클래스, URL 파싱·검증·인자 생성 같은 규칙(core/rules 로)
| 파일(패키지 루트 기준) | 역할 |
|---|---|
| App.kt | Application + AppContainer(수동 DI): PlatformPorts → Engine 1회, engine.start() |
| MainActivity.kt · ui/Nav.kt | 단일 Activity, 큐·기록 탭과 설정 화면 이동 |
| ui/main/MainScreen.kt · MainViewModel.kt | 메인 화면 조합, 엔진 상태 → UiState |
| ui/main/InputSection.kt · Banners.kt | F3 입력·포맷·옵션, 도구/업데이트/알림 권한 배너(F1·F10·F12) |
| ui/main/QueueList.kt · QueueRow.kt · LogPanel.kt | F5 큐·행 버튼, F7 진행 표시·로그 패널 |
| ui/history/HistoryScreen.kt · HistoryRow.kt · HistoryViewModel.kt | F8 기록·행 메뉴·전체 삭제 |
| ui/settings/SettingsScreen.kt · ToolsSection.kt · AppInfoSection.kt · SettingsViewModel.kt | F9 설정, F1·F2 도구, F12 앱 정보 |
| share/ShareActivity.kt · ShareSheet.kt · ShareViewModel.kt | F4 공유 시트(반투명, excludeFromRecents) |
| service/DownloadService.kt · ServiceController.kt · Notifier.kt | F10 FGS 시작·종료·onTimeout, 진행/완료/실패/종료 알림 |
| ui/Texts.kt · ui/theme/Theme.kt · system/Opener.kt | 코드→문자열 id 매핑, F11 시스템 다크 모드, 열기·공유·폴더·브라우저 Intent |
| res/values/strings.xml · res/values-ko/strings.xml | 모든 화면 문구(en 기본, ko) |
테스트: ./gradlew :app:testDebugUnitTest (ko/en 키 집합·Texts 매핑 누락) · 수동 점검 F13 목록
규칙: 사용자 문구는 res 에만, 코드(FailureReason·NotificationSpec)를 Texts.kt 로 번역. ViewModel 은 엔진 호출·표시 변환만. 요소에 `Modifier.testTag("<prototype id>")`. 진행 알림 갱신은 NotificationRules 의 1초 제한을 따른다. Composable 은 레이아웃만 80줄, 로직이 섞이면 50줄
ADR: docs/design/baseline.md (D1·D6·D7·D9·D11·D14), docs/design/spike-runtime.md
