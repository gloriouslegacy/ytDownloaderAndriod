# core/
역할: yt-dlp 인자·마커·진행 줄·실패 매핑·큐·저장 대상·설정/기록·버전 규칙(rules)과 유스케이스 순서·저장 시점(engine)이 바뀔 때 수정된다. Kotlin/JVM 모듈(`:core`)
공개 진입점: `engine/Engine`(`Engine(ports, paths, appVersion)` · `start()` · `queue`/`tools`/`toolVersions`/`settings`/`history`/`logs`/`serviceNeeded` StateFlow · `events`·`notifications` SharedFlow · `enqueue(text, origin, format = null)` · `command(QueueInput)`(skip/stopAll/resume/retry/delete/clearDone/SystemLimit/ClearLogs) · prepareTools/resetTools/updateYtDlp/updateSettings/deleteHistory/clearHistory/isMissing · `appUpdate: AppUpdateCheck`(`latest`·`check(manual)`, NewVersion 에 assets)), `port/*` 인터페이스, `model/*` 타입, 순수 함수 `rules/*`
의존: 들어오는 것 platform/(port 구현)·app/ · 나가는 것 kotlinx-coroutines-core(api)·kotlinx-serialization-json · 금지: android.*, java.io.File·java.nio.file 쓰기, java.net, ProcessBuilder, `System.currentTimeMillis`(Clock 포트), youtubedl-android
| 파일(src/main/kotlin, 루트 패키지 폴더 생략) | 역할 |
|---|---|
| model/Format.kt · Item.kt · Records.kt | Format 7종(V1), 큐 항목·상태·FailureReason 코드·Location, Settings·HistoryEntry·도구·알림 타입 |
| port/Ports.kt | 포트 8종(suspend, 실패는 IoResult·Exit 값, MediaSaver.exists/find/save/isAlive) + Paths·ToolPaths + Ports 묶음 |
| rules/YtDlpArgs.kt · RunMarkers.kt · ToolSources.kt | F6 인자 표·RunMode(Probe/Entries)·`-o` ID, 마커 템플릿·파서(0003 D3), yt-dlp 업데이트 소스 |
| rules/FileNames.kt · Placement.kt · SaveTarget.kt | 파일명 치환·255바이트, 영상/음원 폴더·mime, 최종 이름·폴더·이미 있음 후보·재생목록 집계 |
| rules/ProgressParser.kt · LogBuffer.kt · LogRedact.kt | F7 진행 줄·단계·n/m, 로그 5,000줄·한 줄 2,000자·항목 머리줄 `── 이름 ──`, F14 로그 `file` 경로의 파일 이름 가림 |
| rules/QueueTypes.kt · QueueMachine.kt · FailureMapper.kt | 큐 입력·효과 타입, 상태 전이(apply → effects), 사유 ①~⑤ |
| rules/UrlIntake.kt · ShareText.kt | F3 줄·중복·상한, F4 URL 추출·64KiB |
| rules/SettingsRules.kt · HistoryRules.kt | F9 검증·기본값·JSON·CorruptCause, F8 500 상한·JSON 감싸개 |
| rules/Versions.kt · NotificationRules.kt · UpdateAsset.kt | semver·yt-dlp 날짜 버전·24시간, F10 알림 종류·1초 제한·force, F12 릴리스 assets 파싱·ABI 별 APK URL 고르기(접두 `.../releases/download/`) |
| engine/SettingsService.kt · HistoryService.kt | settings.json·history.json 유일한 쓰기 주체(Mutex) |
| engine/DownloadJob.kt · SaveStep.kt | 항목 1개 실행·저장("이미 있음"은 find 로 uri 채움), 실패 시도의 `ytdlp_tail` 50줄(F14) |
| engine/QueueEngine.kt · EffectWorker.kt | 큐 액터·명령 수신(ClearLogs 는 상태 머신 앞에서 가로채 로그만 비움, 머리줄은 작업자가 StartRun 으로 Job 만들 때), 효과 실행(프로세스 취소·작업 폴더·기록) |
| engine/ToolsService.kt · YtDlpUpdater.kt | F1 도구, F2 교체(거절 시 staged+기대 해시 보관 → Drained 때 재검증 후 교체) |
| engine/AppUpdateCheck.kt · NotifyDriver.kt · Engine.kt | F12 확인, 알림 구동, 조립·명령(공개 함수 10개 — detekt 11 상한) |
테스트: ./gradlew :core:test :core:detekt :core:ktlintCheck (JUnit4 + kotlinx-coroutines-test, 가짜 포트는 src/test/kotlin/fakes/)
규칙: rules/ 는 순수 함수만(포트·코루틴·로그 없음), engine 은 rules 를 쓰고 rules 는 engine 을 모른다. engine 은 디스패처를 고정하지 않고 호출자 문맥을 쓴다. 사용자 문구 없음 — 사유·상태는 코드로. 큐 상태는 QueueEngine 액터만 바꾼다(0003 D4·D5). Engine 에 공개 함수를 더하지 말고 프로퍼티·기본 인자·command 로(0004 D2·D3). yt-dlp 인자는 리스트, URL 앞 `--`, `--ignore-config` 항상. 외부 메타는 FileNames/SaveTarget 정규화를 거쳐야 경로가 된다. 저장 JSON: `schema`, 시각 epoch ms, 없는 키는 기본값. 로그 경로 필드 `file` 은 LogRedact.path 를 거친다(F14)
ADR: docs/design/baseline.md (0001), docs/design/spike-runtime.md (0002), docs/design/download-pipeline.md (0003), docs/design/app-plan.md (0004)
