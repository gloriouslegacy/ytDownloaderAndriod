# platform/
역할: 외부 I/O 방식(youtubedl-android 버전·호출, 자식 프로세스 종료, MediaStore, HTTP, 파일 원자 쓰기)이 바뀔 때 수정된다. Android library 모듈(`:platform`) — V2 바이너리 공급원
공개 진입점: `PlatformPorts.create(context: Context): Ports`(포트 8종 + Paths·ToolPaths). 그 밖의 클래스는 모두 `internal`
의존: 들어오는 것 app/(PlatformPorts 만) · 나가는 것 core/(port·model·rules 상수), youtubedl-android `library`·`ffmpeg` 0.18.1, AndroidX core · 금지: app/, Compose, 문자열 리소스(사용자 문구), 규칙 로직(인자 생성·파싱·검증은 core/rules)
| 파일(src/main/kotlin/platform/, 패키지 `…ytdownloader.platform`) | 역할 |
|---|---|
| PlatformPorts.kt | 포트 조립, 앱 전용 폴더·도구 경로 계산, SystemClock |
| LibraryYtDlpRunner.kt | YtDlpRunner: `YoutubeDL.execute(request, "item-<id>-<attempt>", redirectErrorStream=true, callback)` IO 디스패처, 취소 = destroyProcessById + ProcessReaper |
| ProcessReaper.kt | 앱 uid 자식(python·ffmpeg·qjs) `/proc` 스캔 → SIGTERM → 3초 → SIGKILL — 필수(spike S5: 라이브러리 취소는 python 만, pstree 없음) |
| LibraryTools.kt | Tools: init, 버전 명령 4개(ffprobe=libffprobe.so), yt-dlp 백업→교체→검증→복원, reset, APK 동봉 공식 yt-dlp. 라이브러리 내부 경로 의존은 이 파일에만 |
| JavaHttp.kt | Http: 연결 10초·읽기 15초·받기 30초 무수신, UA `ytDownloaderAndroid/<ver>`, 재시도 없음 |
| FileTextStore.kt | TextStore: 이름 검증, 임시 파일 → fsync → ATOMIC_MOVE, `.bak` |
| FileWorkDir.kt | WorkDir: `<root>/<id>/` 완성 파일 + `<id>/tmp` 임시, 링크 비추적, 시작 시 전체 삭제 |
| MediaStoreSaver.kt | MediaSaver: Video·Audio RELATIVE_PATH, IS_PENDING, 자기 파일 exists·isAlive (webm 오디오 불가 → mka) |
| LogcatLogger.kt | Logger: 태그 `ytd`, 한 줄 `event key=value`, 제어문자 `\xNN` |
테스트: ./gradlew :platform:testDebugUnitTest :platform:detekt :platform:ktlintCheck · ./gradlew :platform:connectedDebugAndroidTest (spike·스모크, AVD od_api36)
규칙: 실패는 core 의 IoResult·Exit 값으로(예외를 밖으로 던지지 않음). 라이브러리 내장 업데이터(updateYoutubeDL) 금지. 블로킹 호출은 Dispatchers.IO. 셸 명령 문자열 조립 금지(ProcessReaper 는 /proc 읽기·Process.sendSignal). 클래스는 경로(String)를 받아 JVM 테스트 가능하게, Context 는 PlatformPorts 에서만
ADR: docs/design/baseline.md (D2·D4·D14), docs/design/spike-runtime.md, docs/design/download-pipeline.md
