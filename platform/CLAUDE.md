# platform/
역할: 외부 I/O 방식(youtubedl-android 버전·호출, 자식 프로세스 종료, MediaStore, HTTP, 파일 원자 쓰기)이 바뀔 때 수정된다. Android library 모듈(`:platform`) — V2 바이너리 공급원
공개 진입점: `PlatformPorts.create(context, minLogLevel = Debug): Ports`(포트 8종, app 이 릴리스면 Info 를 넘김 — F14) · `PlatformPorts.paths(context): Paths`(filesDir·work·ffmpeg·qjs 경로). 그 밖의 클래스는 모두 `internal`
의존: 들어오는 것 app/(PlatformPorts 만) · 나가는 것 core/(port·model·rules 상수), youtubedl-android `library`·`ffmpeg` 0.18.1, AndroidX core · 금지: app/, Compose, 문자열 리소스(사용자 문구), 규칙 로직(인자 생성·파싱·검증은 core/rules)
| 파일(src/main/kotlin/platform/, 패키지 `…ytdownloader.platform`) | 역할 |
|---|---|
| PlatformPorts.kt | 포트 조립, 경로 계산, SystemClock, LibraryTools init 람다(Context 는 여기서만), `BuildConfig.YTDLP_VERSION`(gradle/ytdlp.version) |
| LibraryYtDlpRunner.kt | YtDlpRunner: `execute` 를 runInterruptible(IO), 실행 중 runId 만 취소·끝난 runId 무시·시작 전 취소 기억(상한 64), 스코프 취소 시 destroy+reap, 예외는 Exit 값 |
| ProcessReaper.kt | 앱 uid 자식(`^(lib)?(python|ffmpeg|ffprobe|qjs)`) `/proc` 스캔 → 신호 직전 재확인 → SIGTERM → 100ms 재스캔(최대 3초, 다 끝나면 즉시) → SIGKILL(NonCancellable) — 필수(spike S5) |
| LibraryTools.kt | Tools: init·버전 명령 4개(ffprobe=libffprobe.so, qjs 는 --help 버전 줄), yt-dlp 백업→교체→검증→복원, sha256, reset(init 플래그 반사 해제), 준비 기록 `ytd-tools.properties`, 앱 업데이트 시 keepUpdatedYtDlp |
| JavaHttp.kt | Http: https·GitHub 호스트 4개만(리다이렉트마다 재검사, 최대 5), 연결 10초·읽기 15초·받기 30초 무수신, getJson 1MiB, download 는 filesDir 아래만·`.part` 후 원자 이동·64MiB, UA `ytDownloaderAndroid/<ver>`, 재시도 없음 |
| FileTextStore.kt · FileWorkDir.kt | TextStore(이름 검증·원자 쓰기·`.bak`), WorkDir(`<id>/` 완성 + `<id>/tmp`, 링크 비추적) |
| MediaStoreSaver.kt | MediaSaver: Video·Audio RELATIVE_PATH, IS_PENDING, 원본 toRealPath 가 workRoot 밖·링크·NUL 이면 거부, webm 오디오 불가(→ core 가 mka) |
| LogcatLogger.kt | Logger: 태그 `ytd`, 한 줄 `event key=value`, 제어문자 `\xNN` · `LevelFilterLogger`(최저 레벨 미만 버림, JVM 테스트용 위임 — F14) |
테스트: ./gradlew :platform:testDebugUnitTest :platform:detekt :platform:ktlintCheck · ./gradlew :platform:connectedDebugAndroidTest (스모크·EndToEndSmokeTest, AVD od_api36 — 한 번에 하나만)
규칙: 실패는 core 의 IoResult·Exit 값으로(예외를 밖으로 던지지 않음). 라이브러리 내장 업데이터 금지. 블로킹 호출은 IO. 셸 명령 조립 금지. 클래스는 경로(String)를 받아 JVM 테스트 가능하게. release minify 를 켜면 LibraryTools 반사 대상 keep 규칙 필요
ADR: docs/design/baseline.md (D2·D4·D14), docs/design/spike-runtime.md, docs/design/download-pipeline.md
