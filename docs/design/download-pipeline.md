# 0003 다운로드 파이프라인 — 항목 1개 실행 흐름(F5·F6·F7)과 도구 준비·업데이트(F1·F2)
상태: 확정      날짜: 2026-12-01 (architect 초안, 사용자 승인 2026-12-01 — U1 지금 넣음 · U2 재생목록 소유자 1폴더 · U3 같은 이름 파일)

## 조건
F5(큐 실행·사유 매핑·이어받기·잔존 0)·F6(파일명·폴더·이미 있음·재생목록 N)·F7(진행·단계·로그·알림 1초 제한)·F1·F2(도구 준비·yt-dlp 교체), Q1·Q2·Q4, V1·V2·V3. 기준선 0001(D1~D14)·spike 0002 결과 S1~S4.
한 줄: 항목 1개 = yt-dlp **1회(단일 영상) 또는 2회(재생목록: 평면 목록 → 없는 것만 받기)** 실행. 우리 마커 줄(`YTD1 …`)로 메타·완성 파일을 받아 엔진이 최종 이름·폴더를 다시 계산하고, 큐 상태는 액터가 혼자 바꾸며 효과는 순차 작업자 하나가 완료를 기다리며 실행한다.

표시: `[실측]` 명령·파일 근거 / `[추정]` 미확인(아래 발주 #P0 스모크가 확인) / `[제안]` 설계 선택 / `[모름]`.

### 이 문서가 기대는 사실
- 라이브러리 `execute` 는 출력 전체를 `StringBuffer` 에 쌓고(줄 콜백과 별개) 끝에 문자열로 돌려준다 [실측 javap `StreamProcessExtractor`·`YoutubeDL.executeImpl` 의 `outBuffer.toString()`]. 긴 재생목록에서 진행 줄만큼 메모리가 는다(1시간 ≈ 수 MB [추정]).
- 라이브러리는 같은 processId 가 실행 중이면 `Process ID already exists` 로 거부한다 [실측 javap 문자열] → 실행마다 다른 runId.
- 라이브러리 `init_ytdlp` 는 `<packages>/yt-dlp/yt-dlp` 가 **없을 때만** `R.raw.ytdlp` 를 복사한다 [실측 javap: `File.exists` → `openRawResource`] → F2 로 바꾼 파일은 앱 업데이트 뒤에도 남고, APK 의 새 yt-dlp 도 자동으로 깔리지 않는다(F1 "APK 것으로 다시 준비"는 우리가 지워야 함).
- 라이브러리는 요청에 `--cache-dir` 가 없으면 `--no-cache-dir` 를 붙인다 [실측 javap 문자열] → 실행마다 JS 챌린지를 새로 푼다(공식 yt-dlp 기준 약 5.4초 [실측 S3]).
- 공식 yt-dlp 2026.11.23 + 동봉 QuickJS 2025-04-26 은 JS 를 5.4초에 통과, 동봉 2025.11.12 는 JS 경로를 한 번도 타지 않았다 [실측 S3]. 중복 `--js-runtimes`·`--ffmpeg-location` 무해 [실측 S4].
- S5(취소 잔존)·S7(MediaStore)·S9(교체)·S10(이어받기)은 아직 측정 기록이 없다 [실측 spike-runtime.md 결과 절] → 아래 #P1·#P3·#P4·#P6 스모크에 넣는다.

## 결정

### D1 DownloadJob 단계 순서와 실패 처리 (지금 도입)
`engine/DownloadJob.run(item): RunResult` 가 아래 순서를 한 코루틴에서 수행한다(IO 디스패처). 기록·작업 폴더 정리는 Job 이 하지 않고 `QueueMachine` 효과(`AddHistory`·`DeletePartials`·`KeepPartials`)가 한다 — 정리 규칙이 한 곳(rules, T5.6)에 모인다.

| # | 단계 | 하는 일 | 실패 → RunResult.Failed(reason, FailStage) | 부분 파일 |
|---|---|---|---|---|
| 1 | 준비 | `WorkDir.itemDir(id)`(재시도면 같은 폴더 = 이어받기) | NoSpace→`NoSpace`, 그 밖→`Raw(detail)` · Download | 이전 시도의 `.part` 유지 |
| 2 | 1차 실행 | `YtDlpArgs.build(Probe(url))`(본 인자 + `--flat-playlist` + 마커). 단일 영상이면 이것이 본 다운로드, 재생목록이면 평면 목록만(다운로드 없음) | `Exit.NotStarted`→`ToolMissing`(머신이 큐 중지) · Download / `Exit.Code≠0`→`FailureMapper.map(lines) ?: Raw("exit <n>")` | 아래 '부분 파일 규칙' |
| 2a | 이미 있음(단일) | `ENTRY` 마커(`_type=video`) 도착 즉시 예상 이름으로 `MediaSaver.exists` → 있으면 자기 실행 `cancel(runId)` 후 `Done(alreadyExists=true)` | — | 작업 폴더 삭제(효과) |
| 3 | 2차 실행(재생목록만) | 1차의 `ENTRY` 목록(앞 N 개) 중 공용 폴더에 없는 것의 URL 만 `Entries(urls)` 로 1회 실행(`--no-playlist -i`) | 1차와 같음. 일부 실패는 6에서 집계 | 같음 |
| 4 | 결과 파일 찾기 | `FILE` 마커(`after_move`)의 `filepath` 를 작업 폴더 아래인지 검사 | 종료 0 인데 단일 영상 `FILE` 0개 → `SaveFailed` · Save | 삭제 |
| 5 | 공용 폴더 저장 | `FILE` 이 올 때마다 Job 안 순차 저장 코루틴이 `exists` 재확인(안전망) → `MediaSaver.save` → 성공하면 그 작업 파일 삭제(공간 확보). yt-dlp 종료 뒤 남은 저장 동안 단계 `Saving`(`ProgressParser.afterExit`) | 단일: `SaveFailed` · Save / 재생목록: 그 파일을 실패 개수에 더함 | 삭제 |
| 6 | 결과 | 단일 → `Done(false, Location(rel+name, uri))`. 재생목록 → 실패 0 이면 `Done(alreadyExists = 받은 0개, Location(rel 폴더, null))`, 실패 ≥1 이면 `Failed(Partial(failed, total=N), Download)` | — | — |
| 7 | 정리 | (효과) Done·Save·Convert 실패 → `DeletePartials`, Download 실패 → `KeepPartials` | — | — |

- **부분 파일 규칙** [제안 — F5·F6 일치]: `QueueMachine` 이 `keepPartial = stage == Download && reason !in {NoSpace, LoginRequired, Unavailable, Postprocess}` 로 정한다(F6 예외 "저장 공간 부족·로그인 필요 → 중간 파일 삭제"와 F5 "네트워크·비정상 종료 → .part 유지"를 함께 만족). Job 은 단계만 보고한다: 실행 중 `ProgressParser` 가 `Converting` 을 본 뒤 종료 코드≠0 이면 `Convert`, 그 전이면 `Download`.
- 머신 변경 2개(지금 도입): ① `RunFinished(Done)` 에도 `DeletePartials` 효과 ② 위 keepPartial 규칙. 둘 다 T5.6 에 사례 추가.
- 새 `FailureReason` 하위형은 만들지 않는다 — `history.json` 에 직렬화되므로 옛 앱으로 롤백하면 기록 전체가 손상 판정된다(**되돌리기 어려움**). "출력 파일 없음"은 `SaveFailed`, "빈 재생목록"은 `Raw("playlist is empty")`[제안].
- 취소: `CancelRun` 은 Job 의 `cancelRun()`(현재 runId 로 `runner.cancel` → 리퍼 완료까지 대기) 뒤 코루틴 `cancelAndJoin`. 저장 중 취소면 `MediaStoreSaver` 가 `NonCancellable` 로 IS_PENDING 행을 지운다(이미 끝난 저장 행은 지우지 않음 — 0001 D4).
- runId: `item-<id>-<attempt>-p<1|2>`(0001 D10 상관 ID 에 실행 차수만 붙임). 로그 `item finished item= attempt= pass= exit= dur_ms= files= skipped= reason=`.
- 포기하는 것: 재생목록 도중 건너뛰면 이미 저장된 파일은 공용 폴더에 남고 기록은 안 남는다(F8 "건너뜀 제외"와 일치하지만 사용자는 일부 파일을 보게 됨).

### D2 "이미 있음" 판정 시점 (지금 도입: 다운로드 직전, 추가 실행 0~1회)
| 안 | 단일 영상 비용 | 재생목록(N개 중 K개 있음) 비용 | 정확도 |
|---|---|---|---|
| A 저장 단계 사후 판정만 | 있으면 전체 재다운로드 후 버림 | K 개 재다운로드(채널 재실행마다 반복) | 확정 이름으로 정확 |
| B 별도 메타 실행(`-J`/`--print`) 먼저 | +1회 실행(파이썬 기동 + 추출 + JS 5.4초 [실측 S3] ≈ 7~11초 [추정]) | +1회 | 정확(AUDIO 확장자 예측 필요) |
| **C(채택) 1차 실행 안에서 판정** | **+0회**: `ENTRY` 마커(형식 선택 직후·다운로드 전)에서 판정, 있으면 취소. 버리는 바이트 ≈ 0 | **+1회 평면 목록**(`--flat-playlist` 는 항목별 플레이어 JS 를 안 거침 → 2~4초 [추정]) 후 없는 것만 2차 | 같은 이름 규칙(D3) + 저장 직전 재확인 안전망 |
| D yt-dlp `--download-archive`(영상 ID 기준) | +0회 | +0회, 추출도 생략 | ID 기준이라 F6 "같은 이름 파일"과 의미가 다르고(지운 파일 재다운로드 안 됨), 저장 파일 색인(새 JSON 형식)이 필요 |
- C 의 판정 이름: 영상 포맷·MP3·FLAC 은 확장자가 정해져 있다(mp4·mp3·flac). **AUDIO(원본)** 는 단일이면 `ENTRY.acodec` → 확장자 표(opus→opus, mp4a→m4a, vorbis→ogg, mp3→mp3, flac→flac [추정 yt-dlp `-x` 'best' 동작]), 재생목록 평면 항목은 코덱을 모르므로 후보 {opus, m4a, ogg, mp3} 중 하나라도 있으면 "있음" [제안 — 같은 제목·다른 확장자를 있음으로 볼 위험은 수용].
- 포기하는 것: 단일 영상도 JS 챌린지(약 5초)는 판정 전에 쓴다. 이를 없애려면 D 안(새 데이터 형식, 명세 의미 변경)이 필요 — **도입 조건**: 사용자가 "ID 같은 영상은 이름이 바뀌어도 건너뜀"을 원할 때.
- 재생목록 2차 실행 대상은 평면 항목의 `url` 목록(인덱스 `--playlist-items` 대신) — 두 실행 사이 새 업로드로 순번이 밀려도 대상이 바뀌지 않고, ID 를 `--match-filter` 에 넣을 때의 따옴표 처리(V3 사이트 ID)도 없다. 999개 × 약 45바이트 ≈ 45KB 인자 [추정 ARG_MAX 충분].

### D3 최종 파일명·폴더 정보 전달 (지금 도입: 마커 줄 + 엔진 재계산)
- yt-dlp 작업 이름은 **`-o "%(id).100B.%(ext)s"`** 로 바꾼다 [제안, 기존 `%(title).NB [화질]` 대체]. 최종 이름은 엔진이 `FileNames.fileName(title, format, ext)` 로 만들므로 작업 이름에 제목이 필요 없다. 얻는 것: yt-dlp 의 전각 치환·같은 제목 두 영상의 작업 파일 충돌(`has already been downloaded`)이 사라지고, 재시도 때 같은 ID → 같은 `.part` 로 이어받는다. 포기: 작업 폴더를 사람이 봐도 제목을 모름(로그 마커에 있음). F6 "작업 중 이름 255바이트"는 ID 이름이라 자동 충족, 최종 이름은 `titleByteBudget` 그대로(T6.2 불변).
- 마커(새 `rules/RunMarkers.kt`, 템플릿과 파서가 한 파일 — 같이 바뀌므로):
  - `--no-quiet` — `--print` 는 `--quiet` 를 함축하므로 진행·후처리 줄(F7)을 살린다 [추정 yt-dlp `opts.quiet` 가 None 일 때만 함축].
  - `--print "video:YTD1 ENTRY %(.{_type,id,url,title,ext,acodec,uploader,channel,playlist_title,playlist_uploader,playlist_channel,playlist_index,n_entries})j"` — 평면 항목(`_type=url`)·단일 영상(`_type=video`, 형식 선택 뒤라 병합 확장자 mp4) 모두 한 줄 [추정].
  - `--print "after_move:YTD1 FILE %(.{id,title,ext,filepath,uploader,channel})j"` — 후처리·이동 뒤 최종 경로·확장자 [추정]. `after_move` 가 있으면 `--simulate` 를 함축하지 않는다 [추정].
  - JSON 변환 `j` 는 개행을 이스케이프해 한 줄이 된다. 마커 줄은 `LogBuffer` 에 넣지 않는다(사용자 로그는 yt-dlp 원문만).
- 폴더(구조화 켬): 업로더 = `playlist_uploader ?: playlist_channel ?: uploader ?: channel`, 재생목록 = 1차 실행의 `playlist_title`(2차는 `--no-playlist` 라 없음 → 엔진이 1차 값을 들고 간다). 재생목록이면 모든 파일이 **한 폴더** `업로더/재생목록/` 에 들어가고 기록 위치도 그 폴더 1개 [제안 — 사용자 확인 질문 U2]. 새 순수 함수 `rules/SaveTarget.target(entry, ctx, options): Target(rel, name, mime)` 가 `FileNames`·`Placement` 를 조합한다.
- 항목 제목(F5 "메타를 받으면 제목을 바꾼다"): 단일 = `ENTRY.title`, 재생목록 = 첫 평면 `ENTRY.playlist_title`.
- 재생목록 저장·기록: 파일은 `FILE` 마다 각각 저장(D1 #5), 기록은 항목당 1줄(F8 재생목록 행 = 폴더). n/m 은 2차 실행이 "item i of m" 줄을 내지 않으므로 Job 이 `m = N`, `n = 건너뛴 수 + 2차의 ENTRY 순번` 으로 직접 채운다.
- 대안: `--write-info-json` 으로 작업 폴더에 JSON 을 쓰고 읽기 — 파일 읽기 포트(`WorkDir.readText`)가 새로 필요하고 테스트 가짜가 늘어 기각. `--print-to-file` 도 같은 이유로 기각(도입 조건: `--no-quiet` 가 진행 줄을 살리지 못한다는 #P0 결과).

### D4 QueueMachine 진행·제목 입력 (지금 도입: 머신 입력 추가)
- `QueueInput.Progressed(id, attempt, running: ItemState.Running, title: String?)` 를 추가. 머신은 진행 중 항목·attempt 가 같을 때만 상태를 바꾸고(늦게 온 값 무시) 효과는 내지 않는다. 큐 상태의 쓰기 주체는 여전히 액터 하나(0001 D6).
- Job 이 줄마다 보내지 않는다: Job 안에서 `ProgressParser.apply` 로 로컬 `Running` 을 갱신하고, 단계·n·제목이 바뀌면 즉시, 그 밖엔 **250ms 에 1회 이하** 로 보낸다 [제안]. `StateFlow` 가 화면 쪽을 다시 합친다(Q1).
- 로그 줄은 큐 상태가 아니다: `Engine.logs: StateFlow<List<String>>`(쓰기 주체 = QueueEngine 의 로그 수집 코루틴 1개, 100ms 묶음 → `LogBuffer.append`). 명세 F7 인터페이스 칸의 "QueueView 의 로그 스냅샷"을 별도 흐름으로 둔다 — 로그 갱신이 큐 목록 재구성을 부르지 않게(화면 동작 변화 없음).
- 대안: Job 이 별도 `MutableStateFlow<Map<ItemId, Running>>` 에 직접 쓰고 QueueView 에서 합치기 — 채널 통과가 없어 가볍지만 쓰기 주체가 둘이 되어 건너뛰기 직후 늦은 진행 값이 Skipped 행 위에 다시 보이는 경쟁을 따로 막아야 함. 기각.

### D5 QueueEngine 효과 실행·완료 대기·알림 마지막 값 (지금 도입)
- [변경 2026-12-01 · 메인 결정] 알림 전달은 "액터가 NotifyDriver 를 동기 호출" 대신 QueueEngine 이 `QueueEvent.ItemFinished(item, result)` 를 Drained 보다 먼저 suspend emit 하고 NotifyDriver 가 그 이벤트로 완료·실패를 판단한다(진행 알림만 queue 구독). 상태 구독만으로는 Done 직후 ClearDone·실패 직후 Retry 때 알림이 빠졌음(재현 테스트로 확인). SystemLimit 실패도 같은 이벤트. events 구독자는 계속 수집해야 한다(버퍼 64, 넘치면 액터가 기다림).
- 구성: **액터**(입력 Channel → `QueueMachine.apply` → `state` 갱신, 응답형 효과 `EnqueueRejected`·`ToolGateGranted/Denied` 는 호출자 `CompletableDeferred` 에 즉시 응답) + **효과 작업자 1개**(효과 Channel, 받은 순서대로 하나씩 끝까지 실행).
  - `CancelRun(id)` → `jobs[id].cancelRun()`(리퍼 완료까지, 최대 약 3초 + α) → `cancelAndJoin`. 끝나야 다음 효과로 간다.
  - `DeletePartials(id)` → `WorkDir.delete(id)` / `KeepPartials` → 로그만.
  - `StartRun(item)` → Job 시작(엔진 스코프·IO), 끝나면 `RunFinished(id, attempt, result)` 를 액터에 보냄(취소된 Job 은 보내지 않음).
  - `AddHistory(item)` → `HistoryService.add`. `Drained` → 이벤트.
  - 이 순서 덕에 `Skip → CancelRun → DeletePartials → StartRun(다음)` 이 겹치지 않는다: 다음 실행은 이전 프로세스가 죽고 폴더가 지워진 뒤 시작한다(F5 동시 1개·Q2). 화면은 머신 상태로 즉시 다음 항목을 진행 중으로 보이고 실제 프로세스는 최대 수 초 뒤 시작 — 수용.
  - 대안: 액터가 효과까지 직접 `suspend` 실행 — 코드가 가장 짧지만 취소 대기(≤3초) 동안 UI 명령·진행 입력이 밀린다. 기각.
- 알림(F7·F10): 새 `engine/NotifyDriver` 가 액터에서 전이마다 (이전 상태, 새 상태, 효과)를 동기 호출로 받는다(StateFlow 구독은 중간 상태를 버려 완료 이벤트를 놓칠 수 있음). 규칙 변경: `NotifyEvent.ProgressTick` 에 `force: Boolean` 추가 — 항목 id·단계·n·제목이 바뀌면 `force=true`(1초 제한 무시). 1초 제한으로 버린 값은 `NotifyDriver` 가 남은 간격 뒤 한 번 더 보낸다(trailing, `delay` — 가상 시간으로 T7.4). 종료 때는 `ItemDone/ItemFailed` → `Drained` 순.
- 포그라운드 서비스 필요 여부는 `QueueView` 파생값(`대기+진행 ≥1 && !stopped`)을 `:app ServiceController` 가 구독(0001 D7, T10.3 은 이 파생값 테스트).

### D6 도구 준비·업데이트 흐름 (F1·F2)
`Engine.start()` 순서(지금 도입): ① `WorkDir.deleteAll()`(T10.5) ② 설정·기록 읽기 ③ `ToolsService.prepare()` ④ Ready 면 `YtDlpUpdater.autoCheck()` 와 `AppUpdateCheck` 를 병렬로 시작(큐를 막지 않음).
- **첫 실행 자동 확인**: `Settings.ytdlpLastCheck` 기본값 null → `Versions.dueForCheck(null, now) == true` [실측 `Versions.kt`] → 도구 준비가 끝나자마자 GitHub 최신 yt-dlp 를 확인·교체한다. 교체 순서: `getJson` → 버전 비교 → `Http.download`(staged, 게이트 없이 — 받는 동안 큐 사용 가능) → `ToolGateStart`(거부면 설치 안 함·시각 미갱신, T2.3·T2.4) → `Tools.installYtDlp` → `ToolGateEnd` → 성공·최신일 때만 시각 저장.
- **오프라인 첫 실행**: 확인 실패는 로그만(`op=ytdlp-update-<n> ok=false reason=Network`), 시각 미갱신 → 다음 시작 때 재확인. 그동안 다운로드는 APK 의 yt-dlp 로 진행된다.
- **APK 업데이트 뒤(T1.4)**: `tools.json{versionCode, ytdlp{version, source: apk|update}}` 의 versionCode 가 바뀌었고 `source == update` 이며 `Versions.isNewerYtDlp(installed, apkVersion)` 이면 유지, 아니면 `LibraryTools` 가 설치된 yt-dlp 파일을 지운 뒤 `init`(라이브러리가 raw 에서 다시 복사). APK 에 든 yt-dlp 버전은 빌드 상수(아래 D14 파일과 같이 둠).
- **D14 재판단 — 지금 도입 권장** [제안, 사용자 확인 질문 U1]: S3 에서 동봉 2025.11.12 는 JS 경로를 한 번도 타지 않았고(android 클라이언트 덕) 공식 2026.11.23 만 JS 를 검증했다. 오프라인 첫 실행·자동 확인 실패 시에도 검증된 판으로 받도록 공식 zipimport `yt-dlp` 를 `app/src/main/res/raw/ytdlp` 로 넣어 라이브러리 리소스를 덮는다(앱 리소스가 라이브러리보다 우선 [추정 — AGP 병합 우선순위, #P4 스모크가 `--version` 으로 확인]). 버전·SHA-256 은 `gradle/ytdlp.version` 한 파일. 포기: 레포에 약 3MB 바이너리 [추정](릴리스마다 교체 = C5 상 1~2회), 라이선스 표기(Unlicense) README 1줄.
  - 대안 D14-b: 덮어쓰지 않고 첫 실행 F2 에 맡김 — 레포·빌드 무변경이지만 오프라인 첫 실행·GitHub 실패 동안은 JS 미검증 판으로 받는다(android 클라이언트가 막히면 첫 다운로드부터 실패).
- `--cache-dir <noBackupFilesDir>/ytdlp-cache` 전달: **도입 조건** — #P0 에서 같은 영상 2회 실행의 JS 구간이 2초 이상 줄면 `LibraryYtDlpRunner` 가 붙인다(V2, platform 1파일). 지금은 라이브러리 기본(`--no-cache-dir`) 유지.

### D7 테스트 전략 (지금 도입)
- **JVM(`:core:test`, 가상 시간)**: 엔진은 `Engine(ports, paths, appVersion, dispatchers = EngineDispatchers.Default)` — 테스트는 `StandardTestDispatcher` 하나를 default·io 로 주입(생성자 기본값 추가라 공개 진입점 호환).
  - 가짜(`core/src/test/kotlin/fakes/`): `FakeRunner`(실행별 대본 = 줄 목록·줄 사이 지연·종료 값, 받은 args·runId·cancel 호출 기록, `cancel` 시 `Exit.Cancelled` 반환), `FakeWorkDir`(메모리 트리·delete 기록), `FakeMediaSaver`(미리 채운 (rel,name) 집합·save 실패 주입·isAlive 표), `FakeTextStore`·`FakeTools`·`FakeHttp`·`FixedClock`(진행 가능)·`RecordingLogger`.
  - T5.1~5.4: 대본 3개(성공·`ERROR: Video unavailable`·성공) → 상태 전이·다음 자동 시작·중지·재시도(같은 id·attempt+1). T5.6: 단계·사유별 `KeepPartials`/`DeletePartials` 와 FakeWorkDir 삭제 여부. 효과 순서: Skip 시 `cancel` 호출 → delete → 다음 실행 args 기록 순서를 기록 리스트로 단언.
  - T6.7: 단일 = FakeMediaSaver 에 예상 이름 존재 → ENTRY 직후 `cancel(runId)` 호출·`Done(alreadyExists=true)`·save 0회. 재생목록 = 1차 대본(평면 ENTRY 3줄, 1개 존재) → 2차 args 의 URL 2개 단언 → `Done(false)`. AUDIO 후보 확장자 사례.
  - T8.4: `HistoryService` + `FakeMediaSaver.isAlive`. T10.3: 파생 `serviceNeeded`. T10.4: `stopAll`. T10.5: `start()` 가 `deleteAll` 을 먼저. T10.6: `onSystemLimit` → Failed(SystemLimit, keepPartial) + 중지 + `cancel`. T7.4: 1.0초 안 두 번째 tick 버림 → 1초 뒤 trailing 1회.
- **platform androidTest(에뮬레이터 emu36, 실기기는 수동)**: 스모크는 spike 와 같은 Logcat 한 줄 형식. #P0 마커 의미 확인, #P1 취소 4시점 잔존 0(S5), #P3 MediaStore 확장자 조합·자기 파일 판정(S7·A7), #P4 준비·교체·복원·raw 덮어쓰기(S1·S9·D14), #P6 PlatformPorts + Engine 으로 단일 영상 1개 끝까지(도구 준비 → 다운로드 → 저장 → 작업 폴더 비움). S10 이어받기는 수동 점검(비행기 모드).
- 포기: 실제 유튜브 응답은 기기 테스트에서만 본다 — 유튜브 변경으로 스모크가 깨질 수 있다(V2 신호로 쓴다).

## 파일 경계 (무엇이 바뀔 때 수정되나)
| 파일 | 상태 | 바뀌는 때 | 예상 줄 |
|---|---|---|---|
| core `rules/QueueTypes.kt` | 새(QueueMachine 에서 타입만 이동) | 큐 입력·효과 종류 | ~140 |
| core `rules/QueueMachine.kt` | 수정 | 큐 전이 규칙(Progressed·keepPartial·Done 정리) | ~210 |
| core `rules/RunMarkers.kt` | 새 | 마커 템플릿·필드(yt-dlp 출력 템플릿 문법, V2) | ~90 |
| core `rules/YtDlpArgs.kt` | 수정(`RunMode` Probe/Entries, `-o` ID, 마커·`-i`) | yt-dlp 인자(V1·V2) | ~100 |
| core `rules/SaveTarget.kt` | 새 | 최종 이름·폴더·mime 조합, AUDIO 확장자 표, 재생목록 결과 집계 | ~90 |
| core `rules/NotificationRules.kt` | 수정(`force`) | 알림 발송 규칙 | ~85 |
| core `engine/DownloadJob.kt` | 새 | 항목 1개 실행 순서·실패 단계(D1) | ~240 |
| core `engine/SaveStep.kt` | 새 | 이미 있음 확인·저장·작업 파일 삭제 순서(D1 #2a·#5) | ~100 |
| core `engine/QueueEngine.kt` | 새 | 액터·효과 작업자·로그 수집(D4·D5) | ~230 |
| core `engine/NotifyDriver.kt` | 새 | 전이 → 알림 이벤트·trailing(D5) | ~90 |
| core `engine/ToolsService.kt`·`YtDlpUpdater.kt`·`Engine.kt` | 새 | F1·F2 흐름, 조립·start 순서(D6) | ~180·~150·~180 |
| platform `LibraryYtDlpRunner.kt`·`ProcessReaper.kt` | 새 | 라이브러리 실행·종료 방식 | ~120·~120 |
| platform `MediaStoreSaver.kt`·`FileWorkDir.kt`·`LibraryTools.kt` | 새 | MediaStore·작업 폴더·도구 준비/교체 | ~150·~80·~230 |

예산(350): `QueueMachine.kt` 는 지금 310줄 [실측 `wc -l`] — Progressed·정리 규칙(~35줄)을 더하면 넘으므로 타입 이동을 먼저 한다(#C1). `DownloadJob` 은 저장 순서를 `SaveStep` 으로 처음부터 나눈다.

## 검토한 대안 (전체 흐름)
| 안 | 내용 | 얻는 것 | 포기하는 것 | 판정 |
|---|---|---|---|---|
| **A(채택)** 한 번(단일)·두 번(재생목록) 실행 + 마커 | D1~D3 | 단일 추가 실행 0, 재생목록 재실행 때 있는 영상 재다운로드 0, 파일 정보가 yt-dlp 이름 치환과 무관 | yt-dlp 출력 템플릿·`--print` 의미에 기댐(#P0 확인 필요), 재생목록은 평면 실행 2~4초 추가 [추정] | 채택 |
| B 항목별 별도 실행(평면 목록 뒤 영상마다 1회) | 재생목록 entry 마다 `--no-playlist` 실행 | entry 별 이미 있음·실패 단계·이어받기가 정확 | 영상마다 파이썬 기동 1~2초 [추정] 추가, 취소·진행 n/m 코드 증가 | 도입 조건: 2차 실행 한 번 안의 일부 실패 집계가 실기기에서 틀릴 때 |
| C 사후 판정만(마커 없이 `WorkDir.outputs` 로 파일 찾기) | 실행 1회, 저장 단계에서 판정 | 가장 단순 | 재생목록 재실행마다 N 개 재다운로드, 업로더·재생목록 이름을 못 얻어 구조화 폴더 불가 | 기각 |

## 근거
- 큐 소유권(0001 D6)을 지키면서 취소 대기를 액터 밖으로 빼는 것이 F5 "동시 1개"와 Q1 을 동시에 만족하는 가장 작은 구조다.
- 파일 정보 출처를 yt-dlp 작업 파일명이 아니라 마커 JSON 으로 두면 F6 이름 규칙이 `FileNames` 한 곳에만 있다(V1 새 포맷 = 지금처럼 core 3파일 + 문구).
- V3: 마커 필드는 사이트 무관(`uploader`·`playlist_title` 없으면 단계 생략), 2차 실행 대상이 URL 목록이라 사이트별 ID 문법에 기대지 않는다.

## 결과
- 영향: core `rules/`(4 수정·3 새), `engine/`(새 7), platform(새 8), `gradle/ytdlp.version`·`app/src/main/res/raw/ytdlp`(U1 승인 시). 명세 변경 없음(U2 답에 따라 F6 문구 1줄 명확화 가능). 공개 진입점: `Engine` 에 `logs` StateFlow·`dispatchers` 기본값 인자 추가(호환).
- 확인 대기 [추정] 목록(#P0 이 확인): `--no-quiet` 로 진행·후처리 줄 유지 / `video:` print 가 평면 항목·단일 영상 모두에 1줄 / 단일 영상 `video` 단계의 `ext` 가 병합 뒤 mp4 / `after_move` 의 `filepath`·`ext` 가 최종값 / `%(.{…})j` 한 줄 / `--flat-playlist` 에서 단일 영상은 정상 다운로드 / 채널 루트 평면 항목이 영상인지 탭인지(A4) / 2차 실행 `-i` 로 일부 실패 뒤 계속 진행. 하나라도 다르면 `RunMarkers`·`YtDlpArgs` 만 고친다(대안 B·`--print-to-file` 로).

## 사용자 확인 질문 (2026-12-01 답: U1 권장·U2 권장·U3 권장 — 모두 권장안 채택)
- U1 D14 공식 yt-dlp 를 APK 에 넣기: 권장 = 지금 넣음(레포 바이너리 약 3MB) / 대안 = 넣지 않고 첫 실행 F2 에 맡김.
- U2 재생목록 구조화 폴더의 '업로더': 권장 = 재생목록 소유자 1폴더(`업로더/재생목록/`, 기록 위치 1개) / 대안 = 영상별 업로더(여러 폴더에 나뉨, 기록 위치는 기본 폴더).
- U3 이미 있음 판정 범위: 권장 = 같은 이름 파일(명세 그대로, D2-C) / 대안 = 영상 ID 기준(D2-D, 지운 파일은 다시 안 받음·새 색인 파일).

## 구현 발주 분할안 (발주 1건 = 완료 기준 1개 · 수정 파일 5개 이하)
| # | 의존 | 대상 파일 | Spec | 완료 기준 |
|---|---|---|---|---|
| P0 | — | platform `androidTest/kotlin/PipelineSmokeTest.kt` | F6 A4·F7 | 위 '확인 대기' 8가지를 emu36 에서 Logcat `smoke step=` 로 기록(결과는 메인이 이 문서 결과 절에) |
| C1 | — | core `rules/QueueMachine.kt`·`rules/QueueTypes.kt`(새) | F5 | 타입 이동만, `:core:test` 그대로 PASS (effort medium) |
| C2 | C1 | `rules/QueueTypes.kt`·`rules/QueueMachine.kt`·`test/rules/QueueMachineTest.kt` | F5 T5.1·T5.6 | Progressed 반영·늦은 값 무시, Done 정리, keepPartial 사유 규칙 테스트 PASS |
| C3 | — | `rules/RunMarkers.kt`(새)·`rules/YtDlpArgs.kt`·`test/rules/RunMarkersTest.kt`·`test/rules/YtDlpArgsTest.kt` | F6 T6.1·T6.5·T6.6 | Probe/Entries 인자·`-o` ID·마커 파싱(평면·단일·FILE·깨진 줄 무시) PASS |
| C4 | C3 | `rules/SaveTarget.kt`(새)·`test/rules/SaveTargetTest.kt` | F6 T6.2·T6.4·T6.7(규칙) | 이름·폴더·mime·AUDIO 후보·재생목록 집계(Partial total=N) PASS |
| C5 | — | `rules/NotificationRules.kt`·`test/rules/NotificationRulesTest.kt` | F7 T7.4 | `force` 사례 PASS(기존 T10.1·10.2 유지) |
| C6 | — | `test/kotlin/fakes/` 4~5파일 | D7 | 가짜 포트 자체 테스트 PASS |
| E1 | C6 | `engine/SettingsService.kt`·`engine/HistoryService.kt`·테스트 2 | F8 T8.2~8.4·F9 T9.2·9.3 | PASS (나눌 땐 서비스별 1건씩) |
| E2 | C2·C3·C4·C6 | `engine/DownloadJob.kt`·`engine/SaveStep.kt`·`test/engine/DownloadJobTest.kt` | F5 T5.5·T5.6, F6 T6.7 | D1 표의 단계별 결과·이미 있음(단일·재생목록) PASS |
| E3 | C2·E1·E2 | `engine/QueueEngine.kt`·`test/engine/QueueEngineTest.kt` | F5 T5.1~5.4, F10 T10.4·T10.6 | 효과 순서(cancel→delete→다음 시작) 단언 포함 PASS |
| E4 | C5·E3 | `engine/NotifyDriver.kt`·`test/engine/NotifyDriverTest.kt` | F7 T7.4, F10 T10.1·10.2 | trailing·force·완료/큐 종료 이벤트 PASS |
| E5 | C6·E1 | `engine/ToolsService.kt`·`engine/YtDlpUpdater.kt`·`rules/ToolSources.kt`·테스트 2 | F1 T1.1~1.4, F2 T2.1~2.4 | PASS(나눌 땐 F1·F2 각 1건) |
| E6 | E3·E4·E5 | `engine/Engine.kt`·`test/engine/EngineTest.kt` | F10 T10.3·T10.5, F2 첫 실행 | start 순서·첫 실행 즉시 확인·오프라인 시각 미갱신 PASS |
| P1 | P0 | platform `LibraryYtDlpRunner.kt`·`ProcessReaper.kt`·`test/ProcessReaperTest.kt`·`androidTest/RunnerSmokeTest.kt` | F5 완료 기준(S5) | 4시점 취소 뒤 잔존 0, runId 차수 구분 |
| P2 | — | platform `FileWorkDir.kt`·`FileTextStore.kt`·`LogcatLogger.kt`·JVM 테스트 2 | F5·F8·F9 | 임시 폴더 JVM 테스트 PASS |
| P3 | — | platform `MediaStoreSaver.kt`·`androidTest/MediaStoreSmokeTest.kt` | F6·F8 T8.4(S7·A7) | 확장자 조합 결과 기록·자기 파일 exists·isAlive·취소 시 pending 행 삭제 |
| P4 | P0, U1 답 | platform `LibraryTools.kt`·`androidTest/ToolsSmokeTest.kt`·(U1 승인 시) `app/src/main/res/raw/ytdlp`·`gradle/ytdlp.version` | F1·F2(S1·S9·D14) | 준비·교체·깨진 파일 복원·APK 판 버전 확인 |
| P5 | P1~P4 | platform `JavaHttp.kt`·`PlatformPorts.kt` | F2·F12 | 조립 컴파일 + Http 타임아웃 값 단위 테스트 |
| P6 | E6·P5 | platform `androidTest/EndToEndSmokeTest.kt` | 로드맵 단계 3 스모크 | 단일 영상 1개: 준비→다운로드→MediaStore→작업 폴더 비움 |

병렬: {P0, C1, C3, C5, C6, P2, P3} 동시 → {C2, C4, E1, P1} → {E2, E5, P4} → {E3} → {E4, P5} → {E6} → {P6}. F12 `AppUpdateCheck` 는 이 문서 범위 밖(E6 와 같은 묶음에서 별도 1건).

## 결과 (P0 스모크)
- 환경(2026-12-01): emu36(AVD `od_api36` x86_64 API 36, `-no-window -no-audio`), `./gradlew :platform:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=io.github.gloriouslegacy.ytdownloader.platform.PipelineSmokeTest` 3회(1회차는 테스트 URL `BaW_jenozKc` 가 지금 unavailable 이라 교체), 마지막 2 tests / failures 0 — 2·3회차 판정 같음. 인자는 `YtDlpArgs.build(Probe|Entries, maxN=3)` 그대로, 마커는 `RunMarkers.parse`. yt-dlp 동봉 2025.11.12(`p0_bundled`)·공식 2026.11.23(`p1_official`, S9 방식 교체 후 복원) 각 1회. URL: 단일 `jNQXAC9IVRw`, 재생목록 `PLBB231211A4F62143`, 채널 `@jawed`, 2차 `[xxxxxxxxxxx(없는 영상), jNQXAC9IVRw, RlJy2Kt8Be0]`(AUDIO). 근거 로그 `/tmp/claude-1000/-home-noname-work-ytDownloaderAndriod/fe5cd953-0dda-4025-9418-b04da3e69d03/scratchpad/p0_emu36_logcat.txt`(태그 `ytd-smoke`, `smoke check=<n>` 줄 — scratchpad 라 재부팅 시 사라짐, 1회차 `…/p0_emu36_logcat_run1.txt`).
- ① `--no-quiet` 진행·후처리 줄 **통과**(두 판 모두): `[download] NN%`·`[Merger]`·`[ExtractAudio]`·`[MoveFiles]` 줄이 마커와 함께 나옴.
- ② `video:` 1줄 **다름(일부)**: 평면 항목은 항목마다 1줄 `_type=url`(3/3), 단일 영상도 1줄 — 그러나 단일의 `_type` 은 `"video"` 가 아니라 **필드 없음(null)**. → 고칠 곳: 단일/평면 구분을 `type == "url"` 여부로(DownloadJob·SaveTarget 쓰는 쪽), `RunMarkersTest`·`SaveTargetTest` 의 `_type: "video"` 고정값을 null 로. 덤: 단일 ENTRY 의 `url` 은 형식 1개일 때 googlevideo 재생 URL(약 1KB), 병합(`bv*+ba`)일 때 없음 — 단일 ENTRY.url 을 페이지 URL 로 쓰지 말 것.
- ③ 단일 `video` 단계 `ext` 병합 뒤 mp4 **통과**: BEST `395+251` → ENTRY `ext=mp4, acodec=opus`. MP3 는 ENTRY `ext=webm`(후처리 전) — D2 대로 MP3·FLAC 는 고정 확장자로 판정해야 함(확인).
- ④ `after_move` filepath·ext 최종값 **통과**: BEST `…/work/<id>/jNQXAC9IVRw.mp4`(병합 뒤, temp 아님, 실제 존재), MP3 `….mp3`, AUDIO `….opus`(ENTRY.acodec=opus → opus, D2 표와 일치).
- ⑤ `%(.{…})j` 한 줄 **통과**: `YTD1` 로 시작하는 줄 전부(동봉 11·공식 12) `RunMarkers.parse` 성공, 이어진 조각 줄 없음.
- ⑥ `--flat-playlist` 단일 영상 다운로드 **통과**: Probe 인자 그대로 종료 0·FILE 1개(약 12초, 공식판은 JS 챌린지 포함).
- ⑦ 채널 루트 평면 항목(A4) **영상**: `@jawed` → `Downloading all uploads of the channel`, 항목 `_type=url`·`watch?v=` URL, `playlist_title="jawed - Videos"`. 채널 ENTRY 에는 `uploader`·`channel` 이 없고 `playlist_uploader`·`playlist_channel` 만 있음(D3 업로더 우선순위로 충족). [추정] 탭이 여러 개인 채널도 같은 "all uploads" 경로 — 미측정.
- ⑧ 2차 `-i` 일부 실패 뒤 계속 **통과**: 첫 URL `ERROR: … This video is unavailable` 뒤 다음 URL 다운로드·FILE 출력. 공식판 FILE 2/2, 동봉판은 셋째 영상이 `HTTP Error 403`(형식 `251-20`, 동봉판 문제)로 FILE 1/2 — 계속 진행 자체는 같음. 일부 실패면 종료 코드≠0 이라 라이브러리 `execute` 가 `YoutubeDLException` 을 던짐(줄 콜백은 이미 전달됨) → P1 `LibraryYtDlpRunner` 는 예외를 `Exit.Code` 로 번역하고 받은 마커를 버리지 않아야 함.
- 덤: 평면 실행 시간 재생목록 약 3.0초·채널 약 2.3~3.0초(D2 의 2~4초 [추정] 확인). `n_entries` 는 전체(29)가 아니라 `--playlist-end` 로 자른 수(3). 동봉판은 매 실행 `older than 90 days` 경고 4줄. D6 `--cache-dir` 효과는 이번에 재지 않음.

## 결과 (P6 스모크)
- 환경(2026-12-01): emu36(AVD `od_api36` x86_64 API 36, `-no-window -no-audio`), `./gradlew :platform:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=io.github.gloriouslegacy.ytdownloader.platform.EndToEndSmokeTest` 1회 — 1 tests / 0 failed(약 37초). 실제 `Engine(PlatformPorts.create(ctx), PlatformPorts.paths(ctx), "smoke")`, URL `jNQXAC9IVRw`, 기본 설정(BEST) → AUDIO. 앞뒤로 설정·기록·작업 폴더·같은 제목 MediaStore 행을 지움. 근거 로그 `/tmp/claude-1000/-home-noname-work-ytDownloaderAndriod/fe5cd953-0dda-4025-9418-b04da3e69d03/scratchpad/p6_emu36_logcat.txt`(태그 `ytd`·`ytd-smoke`, scratchpad 라 재부팅 시 사라짐).
- 도구 준비(F1) **통과** 2.9초: Ready, yt-dlp 2025.11.12(동봉)·ffmpeg/ffprobe 7.1.1·QuickJS 2025-04-26.
- 단일 영상 BEST(F6) **통과** 12.6초: `Done(alreadyExists=false)`, `Movies/ytDownloader/Me at the zoo [best].mp4`, MediaStore 행 `video/mp4` 475,957바이트·isAlive true.
- 기록(F8) **통과**: 1건, failure=null, location 있음(uri 포함).
- 작업 폴더 비움 **통과**: `RunFinished` 효과 `DeletePartials` 뒤 `noBackupFilesDir/work/` 아래 0개.
- 같은 URL 재추가(F6 이미 있음) **통과** 8.8초: `Done(alreadyExists=true, uri=null)`. yt-dlp 시작 약 5.8초 뒤 `item.exists` → 실행 취소 → reap 3.0초(targets=1, forced_kill=0, leftover=0).
- AUDIO(F6) **통과** 12.1초: `Music/ytDownloader/Me at the zoo [audio].opus`(`audio/ogg`, 247,109바이트, isAlive true) — opus 경로, mka 는 이번에 안 나옴.
- 진행 표시(F7) **통과**: Running 관측 BEST 6회·AUDIO 5회, 단계 `Downloading`·`Converting`, 최대 100.0%, 첫 값은 `progress=null`(불확정). `Saving` 단계는 관측 못 함(저장이 짧아 상태 수집 사이에 끝난 것으로 [추정]).
- 정리: 테스트가 만든 행 2개(video·audio)를 uri 로 지운 뒤 같은 제목 조회 0건.
- 덤(관찰): 시작 직후 yt-dlp 자동 확인(F2)이 최신 2026.11.23 을 받고 sha256 까지 했지만 첫 항목이 이미 실행 중이라 `ToolGateDenied` → `result=Denied checkSaved=false`(다음 시작 때 다시 받음). 이미 있음 항목도 기록에 1건 추가됨(기록 3건). reap 은 대상이 SIGTERM 에 끝나도 3초를 다 기다림.
