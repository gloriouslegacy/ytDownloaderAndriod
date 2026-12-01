# platform/
역할: 외부 I/O 방식(youtubedl-android 버전·호출, 자식 프로세스 종료, MediaStore, HTTP, 파일 원자 쓰기)이 바뀔 때 수정된다. Android library 모듈(`:platform`) — V2 바이너리 공급원
공개 진입점: `PlatformPorts.create(context: Context): Ports`(포트 8종 + Paths·ToolPaths). 그 밖의 클래스는 모두 `internal`
의존: 들어오는 것 app/(PlatformPorts 만) · 나가는 것 core/(port·model), youtubedl-android `library`·`ffmpeg` 0.18.1, AndroidX core · 금지: app/, Compose, 문자열 리소스(사용자 문구), 규칙 로직(인자 생성·파싱·검증은 core/rules)
| 파일(패키지 루트 기준) | 역할 |
|---|---|
| PlatformPorts.kt | 포트 조립, 앱 전용 폴더·도구 경로 계산, SystemClock |
| LibraryYtDlpRunner.kt | YtDlpRunner: `YoutubeDL.execute(request, "item-<id>-<attempt>", redirectErrorStream=true, callback)` 를 IO 디스패처에서, 취소 = destroyProcessById + ProcessReaper |
| ProcessReaper.kt | 앱 uid 자식 프로세스(python·ffmpeg·qjs) `/proc` 스캔 → SIGTERM → 3초 → SIGKILL, 남은 수 반환 |
| LibraryTools.kt | Tools: YoutubeDL·FFmpeg init, 버전 명령 4개(20초), yt-dlp 백업→교체→검증→복원, reset. 라이브러리 내부 경로 의존은 이 파일에만 |
| JavaHttp.kt | Http: HttpURLConnection, 연결 10초·읽기 15초·받기 30초 무수신, UA `ytDownloaderAndroid/<ver>`, 재시도 없음 |
| FileTextStore.kt | TextStore: filesDir JSON, 임시 파일 → ATOMIC_MOVE, `.bak` |
| FileWorkDir.kt | WorkDir: `noBackupFilesDir/work/<item-id>/`, `.part` 유지/삭제, 시작 시 전체 삭제 |
| MediaStoreSaver.kt | MediaSaver: Video·Audio 컬렉션 RELATIVE_PATH, IS_PENDING, 자기 파일 exists·isAlive |
| LogcatLogger.kt | Logger: 태그 `ytd`, 한 줄 `event key=value` |
테스트: ./gradlew :platform:testDebugUnitTest (순수 도우미) · ./gradlew :platform:connectedDebugAndroidTest (spike·스모크, 에뮬레이터/실기기)
규칙: 실패는 core 의 코드·Result 로 번역해 내보낸다(라이브러리 예외를 밖으로 던지지 않음). 라이브러리 내장 업데이터(updateYoutubeDL)는 쓰지 않는다(검증 없이 기존 파일 삭제). 블로킹 호출은 Dispatchers.IO. 셸 명령 문자열 조립 금지(ProcessReaper 는 /proc 읽기·Process.sendSignal). 측정 로그: exit·dur_ms·forced_kill·leftover·bytes
ADR: docs/design/baseline.md (D2·D4·D14), docs/design/spike-runtime.md
