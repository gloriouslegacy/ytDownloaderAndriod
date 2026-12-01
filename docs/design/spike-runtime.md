# 0002 실행 환경 spike — 가정 A1~A6 검증 계획
상태: 확정      날짜: 2026-12-01 (사용자 승인 2026-12-01, A5 는 specialUse 로 변경)

## 조건
F1(A1·A2)·F6(A3·A4·A6)·F10(A5)·F5 완료 기준(종료 시 자식 프로세스 미잔존), 명세 "변경 위험" 절의 높음 3건(W^X·QuickJS 실행·EJS/처리 시간), C1(API 29+, arm64-v8a·x86_64)·C2·C3, Q2·Q4.
한 줄: 구현 첫 단계에 youtubedl-android 0.18.1 을 붙인 최소 앱으로 "도구가 돈다 → JS 를 푼다 → 죽이면 다 죽는다 → 닫아도 산다 → 저장된다" 순서로 재고, 깨지면 아래 대안표로 간다.

## 결정

### 형태 (지금 도입)
- spike 코드는 버리지 않는다: `:platform` 의 `androidTest`(계측 테스트, `./gradlew :platform:connectedDebugAndroidTest`)로 S1~S5·S7~S9 를 쓰고, 이후 스모크 테스트로 남긴다. S6(서비스·앱 종료)은 뼈대 앱 + 수동 점검.
- 각 측정은 Logcat 한 줄 `spike step=<S#> device=<emu29|emu36|arm64> ok=<true|false> ms=<n> detail=<...>` 로 남기고, 결과는 implementer 가 반환 → 메인이 이 문서 끝 "결과" 절에 적는다.
- 측정용 URL 은 공개 짧은 영상 1개·재생목록(3개 이하) 1개·채널 1개. 실제 URL 은 발주 때 메인이 정한다.

### 기기 (지금 도입)
| 기호 | 기기 | 이유 | 상태 |
|---|---|---|---|
| emu36 | x86_64 에뮬레이터 API 36 (google_apis_playstore) | FGS 시간 한도(Android 15+)·최신 정책 | 설치됨 [실측 `~/Android/Sdk/system-images/android-36/…/x86_64`, AVD `od_api36`] |
| emu29 | x86_64 에뮬레이터 API 29 | minSdk(C1) — W^X·scoped storage 최초 버전 | **미설치** [실측] → `sdkmanager "system-images;android-29;google_apis;x86_64"` + AVD 생성 필요(사용자 환경 작업) |
| arm64 | 사용자 arm64 실기기 | 배포 ABI 주력, 제조사 배터리 최적화 | Android 버전 [모름] |
- 순서: 모든 단계를 emu36 에서 먼저 → emu29 → arm64. arm64 는 S1·S2·S3·S5·S6 만 필수(나머지는 에뮬레이터 결과로 갈음).

### 단계 (순서 = 막히는 정도가 큰 것부터)
| 단계 | 가정 | 무엇을 재나 | 통과 기준 | 실패 시 |
|---|---|---|---|---|
| S0 뼈대 | — | 3모듈 + youtubedl-android `library`·`ffmpeg` 0.18.1, `extractNativeLibs=true`, abiFilters 2개, ABI split | APK 2개 빌드·설치, APK 크기 기록 | 빌드 실패 → 버전 카탈로그 조정, 막히면 반환 |
| S1 도구 준비 | A1 | `YoutubeDL.init`·`FFmpeg.init` 소요 ms·사용 용량, `yt-dlp --version`, `libffmpeg.so -version`, ffprobe 존재·실행(이름이 `libffprobe.so` 인지 [모름]), `yt-dlp -v` 헤더의 Python 버전·선택 라이브러리 목록 | 4개 실행 성공(종료 0), 앱 데이터 삭제 후 재실행도 성공. Python 버전 기록(F2 "새 앱 버전 필요" 판정 근거) | → 대안 R1 |
| S2 QuickJS | A2 | 라이브러리 동봉 `nativeLibraryDir/libqjs.so` 직접 실행(`--help`/버전) — QuickJS 인지 QuickJS-NG 인지, 버전. NG 는 0.12.0 이상, QuickJS 는 2025-04-26 이상이어야 처리 시간이 정상 [실측 yt-dlp wiki EJS] | 실행 성공 + 버전이 위 하한 이상 | NG 아님 → 사용자 결정(baseline 승인 대기 6). 실행 불가·하한 미만 → 대안 R2 |
| S3 EJS·처리 시간 | A3 | 공개 영상 1개 `-v --simulate` 와 실제 다운로드: JS 런타임 인식 줄, n/sig 챌린지 경고 유무, JS 처리 구간 시간. APK 기본 yt-dlp(ytdlp-lazy 빌드)와 공식 zipimport `yt-dlp` 둘 다 | JS 경고 없이 포맷 목록이 나오고 1개 영상 JS 처리 30초 이하(명세 변경 위험 절 문턱) | 기본 yt-dlp 만 실패 → baseline D14 도입 조건(공식 `yt-dlp` 를 `res/raw/ytdlp` 로 덮어씀). 둘 다 실패 → 대안 R3. 30초 초과 → 반환(명세 문턱) |
| S4 인자 중복 | — | 우리 인자에도 `--js-runtimes quickjs:<경로>`·`--ffmpeg-location` 을 넣었을 때(라이브러리가 같은 옵션을 또 붙임 [실측 PR #338]) 동작 | 오류·경고 없이 같은 결과 | 해롭다 → `LibraryYtDlpRunner` 가 그 두 옵션을 빼고 넘김(core 인자 표는 그대로, T6.6 유지) |
| S5 종료·잔존 (Q2) | F5 완료 기준 | 다운로드 중 / ffmpeg 병합 중 / mp3 변환 중 / JS 처리 중 각각 `destroyProcessById` 후 `adb shell ps -A -o PID,PPID,NAME \| grep -E 'python\|ffmpeg\|qjs'`. 라이브러리 `pstree` 경로가 실제로 자식을 죽이는지(toybox `pstree`·`grep -P` 존재 [모름]), `ProcessReaper`(앱 uid `/proc` 스캔 → SIGTERM → 3초 → SIGKILL) 를 더했을 때 | 4가지 시점 모두 3초 + 여유 안에 잔존 0, `work/<id>/` 삭제 성공 | 리퍼로도 남음 → 대안 R4 |
| S6 백그라운드 (Q4·A5) | A5 | 뼈대 앱 + `DownloadService(specialUse)`(2026-12-01 사용자 결정): 다운로드 중 홈 → 최근 앱에서 지움 → 완료까지 진행·알림, 화면 끔 10분. 시간 한도 경로(T10.6)는 JVM 가짜 입력으로 시험(specialUse 는 기기 한도 없음). 공유 시트에서 [시작] 했을 때 FGS 시작 허용 여부 | 세 기기 모두 완주(제조사 강제 종료는 Q4 예외로 기록), 한도 시나리오가 F10 대로, ANR 없음 | 한도 처리 실패 → 구현 결함으로 반환. 최근 앱 제거에 죽음 → 대안 R5 |
| S7 MediaStore | (신규 제안 A7) | Video `Movies/ytDownloader/채널/재생목록/` 에 mp4, Audio `Music/ytDownloader/` 에 mp3·flac·**오디오 원본(webm/opus/m4a)** 삽입 — mime·확장자 조합별 성공 여부, 권한 없이 `exists` 조회가 자기 파일만 보는지, 앱 재설치 뒤 같은 이름 조회 결과 | mp4·mp3·flac·m4a 성공, 오디오 원본 확장자별 결과 기록, 자기 파일 판정이 맞음 | 오디오 원본 일부 확장자 거부 → 사용자 결정 필요(예: 그 경우만 `Download/` 컬렉션 또는 mka 로 remux — 명세 F6 변경) |
| S8 커버 내장 | A6 | S1 의 `-v` 선택 라이브러리 목록에 `mutagen` 이 있는지, FLAC·opus 커버 내장 실제 결과 | 기록만(실패해도 F6 "커버 없이 성공" 규칙) | 없음 → F6 규칙대로 진행, 로그 한 줄 |
| S9 yt-dlp 교체 | F2 | GitHub `yt-dlp` 최신 자산을 받아 `Tools.installYtDlp`(백업→교체→`--version` 20초→실패 시 복원) — 받은 것이 동봉 Python 에서 도는지, 일부러 깨진 파일로 복원 확인 | 성공 교체 + 깨진 파일이면 기존 yt-dlp 가 그대로 실행 | Python 버전 부족 → F2 "새 앱 버전 필요" 경로(명세대로) |
| S10 이어받기 | F5 | 다운로드 중 네트워크 끊김(에뮬레이터 비행기 모드) → 같은 `work/<id>/` 로 재실행 시 `.part` 이어받기 | 받은 바이트부터 재개(진행 % 가 0 으로 돌아가지 않음) | 재개 안 됨 → `--continue` 명시·임시 폴더 규칙 조정, 그래도 안 되면 사용자 보고(F5 변경) |
| (구현 때) A4 | A4 | 채널 루트 URL + 구조화 폴더 + 최대 N | 재생목록 단계에 탭 이름, 전체 N 개 | 다르면 반환(명세 F6 변경) |

### 대안표 (실패 시 갈 곳 — 쉬운 것부터)
| 기호 | 상황 | 대안 1 (먼저) | 대안 2 | 대안 3 |
|---|---|---|---|---|
| R1 | 라이브러리 도구가 실행 안 됨(W^X·SELinux) | 0.18.0·0.17.x 로 낮춰 재시험(16KB 페이지 지원 이전 판과 비교) | 라이브러리 이슈 확인 후 포크해 패키징 수정 | 직접 패키징(Termux 빌드 Python·ffmpeg 를 `lib*.so` 로) — C2 변경, 사용자 승인 |
| R2 | 동봉 `libqjs.so` 실행 불가·느림 | QuickJS-NG 공식 Linux 정적 빌드(aarch64·x86_64, musl)를 `libqjsng.so` 로 `:app` jniLibs 에 넣고 `--js-runtimes quickjs:<경로>` 를 우리 인자로 지정(S4 결과에 따라 라이브러리 것 제거) | QuickJS-NG 를 NDK 로 직접 빌드(CI 에 NDK 단계 추가) | Node(Termux 빌드) — 수십 MB 증가, C3 변경, 사용자 승인 |
| R3 | EJS 처리 실패 | 공식 zipimport `yt-dlp` 로 덮어쓰기(D14) | `--remote-components ejs:github`(실행 때 EJS 받기 [실측 wiki]) — 네트워크 추가, 명세 F1 "네트워크 없음"과 무관(다운로드 시점) | JS 런타임 교체(R2 대안 3). Deno 는 C3 로 제외 |
| R4 | 종료 뒤 자식 잔존 | `ProcessReaper` 를 앱 uid 전체 스캔으로(주 프로세스 pid 제외) — 동시 실행 1개(F5)라 오살 위험 낮음 | 라이브러리 대신 우리 `ProcessBuilder` 로 실행(라이브러리 `init` 이 만든 경로·환경변수를 `LibraryTools` 가 재구성 — 라이브러리 내부 상수 의존 증가) | 사용자 보고(Q2 완화) |
| R5 | FGS 로도 프로세스가 죽음 | 배터리 최적화 예외 요청 안내(설정 화면 문구 — 명세 변경) | FGS 유형 `specialUse` 로 바꿔 재시험 | Q4 예외로 기록(명세 허용 범위: 시스템 강제 종료) |

### A5 포그라운드 서비스 유형 결정 (지금 도입 → baseline D7)
- [대체됨 2026-12-01 → 사용자 결정으로 **specialUse** 채택, baseline D7. 아래 dataSync 근거는 전환 조건용 기록으로 남긴다]
- (초안) **dataSync** 채택(명세 가정 A5 를 받아들임). 근거: 사용자가 시작한 데이터 받기가 이 유형의 정의에 맞고, Android 15+ 의 24시간 중 6시간 한도는 사용자가 앱을 전면으로 가져오면 리셋된다 [실측 https://developer.android.com/develop/background-work/services/fgs/timeout]. 개인용 사용량에서 6시간 연속 백그라운드는 드물다 [추정].
- 포기하는 것: 6시간을 넘는 무인 대용량 큐(채널 전체 등)는 중간에 멈춘다 — F10 "시스템 제한으로 중단됐어요" + 부분 파일 유지로 [재시도] 이어받기.
- 되돌리기: 쉬움(매니페스트 `foregroundServiceType`·권한 1줄씩). 전환 조건: 사용자 보고로 한도 도달이 주 1회 이상이면 `specialUse` 검토(baseline 대안 F).
- `mediaProcessing`(별도 6시간 예산)과 섞어 쓰는 방식은 용도 위장이라 쓰지 않는다.

## 근거
- 0.18.1 이 `libqjs.so` 를 동봉하고 실행마다 `--js-runtimes quickjs:…` 를 자동으로 붙인다 [실측 PR #338] → A2 는 "우리가 넣을 수 있나"에서 "동봉본이 NG·충분한 버전인가"로 바뀌었다.
- 라이브러리 README 는 "python 3.8 bundled" 라 적지만 BUILD 문서가 3.7/3.8 예시라 낡았다 [실측 README·BUILD_PYTHON.md]. 실제 Python 버전은 [모름] → S1 에서 `-v` 로 기록.
- 라이브러리 기본 yt-dlp 는 lazy-extractors 빌드(ytdlp-lazy) [실측 README], 공식 zipimport 는 EJS 동봉 [실측 wiki EJS] → S3 에서 둘을 비교한다.
- 라이브러리 자식 종료가 `pstree -p <processId 문자열>` 이라 [실측 `YoutubeDL.kt` L142-152] Q2 를 따로 재야 한다(S5).

## 검토한 대안
| 안 | 얻는 것 | 포기하는 것 |
|---|---|---|
| **계측 테스트(androidTest)로 spike(채택)** | 결과가 재현되고 이후 스모크 테스트로 남음 | 테스트 하네스 설정 비용, S6 은 어차피 수동 |
| 버리는 spike 앱(별도 브랜치) | 가장 빠름 | 결과 재현 불가, 같은 코드를 `:platform` 에 다시 씀 |
| spike 없이 F 구현과 동시에 확인 | 단계 하나 줄임 | 높음 위험 3건이 F5·F6 구현 뒤에 드러나면 `:platform` 재작성 |

## 결과
- 영향: `:platform`(`LibraryTools`·`LibraryYtDlpRunner`·`ProcessReaper`·`MediaStoreSaver`), `app/src/main/res/raw/`(D14 조건), 매니페스트(FGS 유형).
- 로드맵 1단계 = S0~S5, 2단계 착수 전 S6~S10. 결과는 아래 절에 단계별 한 줄(메인).

## 결과 (spike 후 기록)
- 환경(2026-12-01, emu36 = AVD `od_api36` x86_64 API 36, `-no-window -no-audio`): `./gradlew :platform:connectedDebugAndroidTest` 5회, 마지막 실행 4 tests / failures 0. 측정 URL `https://www.youtube.com/watch?v=jNQXAC9IVRw`. 근거 로그(마지막 실행) `/tmp/claude-1000/-home-noname-work-ytDownloaderAndriod/fe5cd953-0dda-4025-9418-b04da3e69d03/scratchpad/spike_emu36_logcat.txt`(Logcat 태그 `ytd-spike`, scratchpad 라 재부팅 시 사라짐 — 재현은 위 명령). 계측 테스트 APK 에 INTERNET 권한이 없으면 yt-dlp 가 `[Errno 7] No address associated with hostname` 으로 실패한다(`platform/src/androidTest/AndroidManifest.xml` 로 해결 — 앱 매니페스트에도 필요).
- S1 **통과**: init `YoutubeDL` 546ms·`FFmpeg` 747ms(새 설치 5회 1,282~1,511ms), 풀린 용량 `noBackupFilesDir/youtubedl-android/packages` 242,826KB + nativeLibraryDir 53,174KB(x86_64). `yt-dlp --version` 2025.11.12 종료 0, `libffmpeg.so -version` 7.1.1 종료 0, ffprobe 는 `libffprobe.so` 7.1.1 종료 0(yt-dlp `exe versions: ffmpeg 7.1.1 (setts), ffprobe 7.1.1` 로 자동 인식). Python **3.12.11**(OpenSSL 3.5.2). 선택 라이브러리 Cryptodome-3.23.0·**mutagen-1.47.0**(S8 참고: 있음)·sqlite3-3.50.4·yt_dlp_ejs-0.3.1. 매 실행이 새 설치(실행 뒤 패키지 제거 확인)라 "데이터 삭제 후 재실행" 5회 모두 성공. 기본 yt-dlp 가 매번 `older than 90 days` 경고를 낸다(F2 갱신 경로 필요성 근거).
- S2 **하한 통과·NG 아님**: `libqjs.so --help` 첫 줄 `QuickJS version 2025-04-26`(QuickJS-NG 아님, 하한 2025-04-26 충족), `-e` 실행 결과 `qjs 42` 종료 0(약 100ms). 표의 "NG 아님 → 사용자 결정(baseline 승인 대기 6)" 해당 — 단 아래 S3 공식 yt-dlp 에서 이 QuickJS 로 JS 처리 5.4초.
- S3 **통과(조건부)**: 기본 yt-dlp(2025.11.12): `-v --simulate -F` 종료 0·포맷 15줄·6.0초, `-f wv*+wa/w` 다운로드 종료 0·병합 mp4 316,403B·13.2초, JS 런타임 인식 `JS runtimes: quickjs-2025-04-26`, 챌린지 경고 0 — 그러나 **JS 챌린지가 한 번도 돌지 않음**(포맷을 JS 없는 android sdkless 클라이언트에서 얻음; `player_client=web_safari` 강제 → SABR 로 "No video formats found", `tv` 강제 → UNPLAYABLE). 공식 zipimport yt-dlp(2026.11.23, yt_dlp_ejs-0.8.0, 같은 Python·환경으로 직접 실행): `[jsc:quickjs] Solving JS challenges using quickjs` 후 **JS 구간 5,469ms(simulate)·5,449ms(다운로드)** — 30초 문턱 이하, 포맷 25줄, 다운로드 317,179B 종료 0, 경고 0.
- S4 **통과**: 우리 인자에 `--js-runtimes quickjs:<경로>`·`--ffmpeg-location <경로>` 를 더하면 명령에 두 번씩 들어가지만(`Command-line config` 로 확인) 기본 yt-dlp 종료 0·포맷 15줄·같은 파일 316,403B·경고는 S3 와 같은 2종(버전·SABR)뿐. 공식 yt-dlp 에 중복 인자를 넣어도 JS 구간 5,439ms·포맷 25줄·경고 0 → `LibraryYtDlpRunner` 에서 두 옵션을 뺄 필요 없음.
- S5 **통과(리퍼 필수)**: `SpikeRuntime2Test`(emu36, 같은 URL, 전체 실행 8 tests / failures 0, 로그 `/tmp/claude-1000/-home-noname-work-ytDownloaderAndriod/fe5cd953-0dda-4025-9418-b04da3e69d03/scratchpad/spike2_emu36_logcat_full.txt`·`…/spike2_emu36_logcat_run3.txt`). 라이브러리 `destroyChildProcesses` 는 `pstree -p <processId 문자열>` 이고 `/system/bin/pstree` 가 없어 자식에 닿지 않는다(디스어셈블 + 실측 `pstree=false`) — `Process.destroy` 는 python 만 죽인다. `destroyProcessById` 후 4초(3초+1초) 잔존: 다운로드 중 3회 모두 0(python 만 있음), ffmpeg 병합 중(`--ppa` 로 4K mpeg4 재인코딩해 구간을 늘림) 3회 중 1회 `libffmpeg.so` 1개 잔존, mp3 변환 중(`-stream_loop 200`) 3/3회 `libffmpeg.so` 1개 잔존 → 앱 uid `/proc` 스캔 SIGTERM→3초→SIGKILL 시험 리퍼로 모두 0, `work/<id>/` 삭제 성공. 대안 R4 불필요(ProcessReaper 그대로 구현). JS 처리 중 시점은 기본 yt-dlp 가 JS 를 안 돌려(S3) 이번에 재지 않음.
- S7 **부분 통과 → A7 사용자 결정 필요**: 권한 없이(INTERNET 만) 실제 인코딩 파일 1초짜리 삽입. Video `Movies/ytDownloader/채널/재생목록/` mp4(video/mp4) 성공·한글 경로 유지, Audio `Music/ytDownloader/` mp3(audio/mpeg)·flac(audio/flac)·m4a(audio/mp4)·opus(audio/ogg, audio/opus → 저장 mime audio/ogg)·mka(audio/x-matroska) 성공, **webm 은 audio/webm `Unsupported MIME type`, video/webm `expected MIME type under audio/*` 로 Audio 컬렉션 거부**, Downloads `Download/ytDownloader/` 에는 audio/webm 이 video/webm 으로 저장됨. IS_PENDING=1 동안 자기 조회에 안 보이고 0 으로 바꾸면(update 1행) RELATIVE_PATH+DISPLAY_NAME 조회로 보임. 재설치(테스트 실행마다 새 설치) 뒤 같은 이름 조회 `pre_visible=false`(이전 설치 파일 안 보임) + 삽입 이름이 자동으로 `이름 (1).ext`·`(2)` 로 바뀜, Download 쪽은 `spike-s7-webm.webm (1)`·mime `application/octet-stream` 으로 확장자가 깨짐.
- S9 **통과**: GitHub latest `yt-dlp`(3,073,120B, 1.3초) 를 `noBackupFilesDir/youtubedl-android/yt-dlp/yt-dlp` 에 백업→`ATOMIC_MOVE` 교체→라이브러리 `execute("--version")` 20초 검증: 2025.11.12 → **2026.11.23** 동봉 Python 3.12.11 에서 종료 0. 앞 64KB 만 남긴 깨진 파일은 `SyntaxError: source code cannot contain null bytes`(라이브러리가 YoutubeDLException) → 백업 복원 후 2026.11.23 그대로 실행. 라이브러리 내장 업데이터 미사용. 테스트 끝에 동봉 원본을 되돌려 이어서 돈 S1 이 2025.11.12 확인.
- S10 **통과**: `-f b`(18, 614KiB) `-r 50K --http-chunk-size 100K` 로 받다 20.5~20.8% 에서 `svc wifi disable`+`svc data disable`(UiAutomation 셸) → `[Errno 7]` 10회 재시도 후 실패, `.part` 197,918~199,543B 유지 → 망 복구 후 같은 `work/` 로 재실행 `Resuming download at byte <같은 값>`, 첫 진행 31.6~31.9%(0 으로 안 돌아감)·완료 629,172B 종료 0. `--continue` 명시 불필요(기본값). 청크 없이 `-r` 만 쓰면 소켓 버퍼에 파일 전체가 먼저 들어와 끊어도 완주했다(1차 실행 — 큰 파일에서는 해당 없음 [추정]).
