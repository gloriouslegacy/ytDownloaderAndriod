# core/
역할: yt-dlp 인자·진행 줄·실패 매핑·큐·설정/기록·버전 규칙(rules)과 유스케이스 순서·저장 시점(engine)이 바뀔 때 수정된다. Kotlin/JVM 모듈(`:core`)
공개 진입점: `engine/Engine`(`Engine(ports, paths, appVersion)` · `start()` · `queue`/`tools`/`settings` StateFlow · `events` SharedFlow · enqueue/skip/stopAll/resume/retry/delete/clearDone/prepareTools/resetTools/updateYtDlp/checkApp/onSystemLimit), `port/*` 인터페이스, `model/*` 타입, 순수 함수 `rules/*`
의존: 들어오는 것 platform/(port 구현)·app/ · 나가는 것 kotlinx-coroutines-core(api)·kotlinx-serialization-json · 금지: android.*, java.io.File·java.nio.file 쓰기, java.net, ProcessBuilder, `System.currentTimeMillis`(Clock 포트), youtubedl-android
| 파일(src/main/kotlin, 루트 패키지 폴더 생략) | 역할 |
|---|---|
| model/Format.kt · Item.kt | Format 7종(V1), ItemId·ItemOptions 스냅샷·QueueItem·ItemState·Progress·Stage·FailureReason 코드·Location |
| model/Records.kt | Settings(F9 기본값·schema)·HistoryEntry·ToolId·ToolVersions·ToolsState·ToolFailure·NotificationSpec |
| port/Ports.kt | 포트 8종(suspend, 실패는 IoResult·Exit 값) + Paths·ToolPaths + Ports 묶음 |
| rules/YtDlpArgs.kt · ToolSources.kt | F6 인자 표·공통 인자·`maskForLog`, yt-dlp 업데이트 소스(V2) |
| rules/FileNames.kt · Placement.kt | F6 파일명 대체·255바이트, 영상/음원 폴더·구조화 경로·mime |
| rules/ProgressParser.kt · LogBuffer.kt | F7 진행 줄·단계·n/m, 로그 5,000줄 |
| rules/FailureMapper.kt · QueueMachine.kt | F5 사유 ①~⑤, 큐 상태 전이(apply → effects) |
| rules/UrlIntake.kt · ShareText.kt | F3 줄·중복·상한, F4 URL 추출·64KiB |
| rules/SettingsRules.kt · HistoryRules.kt | F9 검증·기본값·JSON, F8 500 상한·JSON 감싸개 |
| rules/Versions.kt · NotificationRules.kt | semver·yt-dlp 날짜 버전·24시간, F10 알림 종류·1초 제한 |
| engine/Engine.kt · QueueEngine.kt · DownloadJob.kt | 조립·명령, 큐 액터(Channel), 항목 1개 실행·저장·기록 |
| engine/ToolsService.kt · YtDlpUpdater.kt · AppUpdateCheck.kt | F1 준비·다시 준비, F2 교체, F12 확인 |
| engine/SettingsService.kt · HistoryService.kt | settings.json·history.json 유일한 쓰기 주체 |
테스트: ./gradlew :core:test (JUnit4 + kotlinx-coroutines-test, 가짜 포트는 src/test 의 fakes/, 테스트 파일은 src/test/kotlin/<영역>/<이름>Test.kt)
규칙: rules/ 는 순수 함수만(포트·코루틴·로그 없음), engine 은 rules 를 쓰고 rules 는 engine 을 모른다. 사용자 문구 없음 — 사유·상태는 코드로. 큐 상태는 QueueEngine 액터만 바꾼다. yt-dlp 인자는 리스트, URL 앞 `--`, `--ignore-config` 항상. 저장 JSON: `schema` 필드, 시각은 epoch ms(Long), HistoryEntry 의 실패는 `failure: FailureReason?`(null=성공, sealed 직렬화). 없는 키는 기본값
ADR: docs/design/baseline.md (D1~D6·D9·D10·D13), docs/design/spike-runtime.md
