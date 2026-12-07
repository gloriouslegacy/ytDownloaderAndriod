# ytDownloader Android 기능명세

요구사항: docs/requirements/android-app.md. 작성 2026-12-01 (메인). 화면 칸은 prototype 승인(2026-12-01)으로 확정, 인터페이스·배치 칸은 구조 결정(2026-12-01 확정, design/baseline.md)으로 보강.
배포 형태: 모바일(운영 로그 = F14). 화면 재설계 F16~F20 은 docs/spec/ui-redesign.md — F3·F4·F5·F7·F8·F9·F15 와 화면 동작이 다르면 그쪽이 앞선다(사용자 승인 2026-12-07).
공통 용어: **앱 전용 폴더** = 앱의 내부 files/cache 폴더(다른 앱이 못 봄). **도구** = yt-dlp(Python 포함), ffmpeg, ffprobe, QuickJS(qjs). **항목** = 큐의 한 줄(URL 1개 + 고정된 옵션). **공용 폴더** = MediaStore 로 쓰는 `Movies/ytDownloader/`(영상)·`Music/ytDownloader/`(음원).
공통 문구 말투: "~어요/~해 주세요" (Mac 과 같음). 모든 화면 문구는 ko/en 리소스에만 둔다.

## F1 도구 준비 (첫 실행)
조건: S1-1~5, C2, C3
입력: 앱 시작(자동, 사용자 입력 없음), 배너 [재시도], 설정 > 도구 [도구 다시 준비](준비된 도구를 지우고 같은 절차로 다시 준비. 큐에 진행·대기 항목이 있으면 비활성 + "다운로드 중엔 다시 준비할 수 없어요"). 기기 ABI(arm64-v8a/x86_64).
출력: 도구 4개가 실행 가능한 상태. 준비 중이면 메인 화면 상단 배너 "도구 준비 중…"(불확정 진행), 끝나면 "준비 완료" 3초 표시 후 사라짐. 설정 > 도구에 yt-dlp·ffmpeg·QuickJS 버전 문자열 표시.
예시: 새로 설치한 앱 첫 실행 → 배너 "도구 준비 중…" → 완료 후 [큐에 추가]·공유 시트 [시작] 활성. / 예외: 저장 공간 부족으로 압축 해제 실패 → 배너 "도구를 준비하지 못했어요: 저장 공간이 부족해요" + [재시도].
예외: 압축 해제 실패 / 저장 공간 부족 / 버전 확인 명령 실패(실행 불가) → 만들다 만 파일 삭제, 배너에 사유 한 줄 + [재시도]. 준비 전·실패 상태에선 [큐에 추가]·[시작] 비활성. 실패해도 앱은 종료하지 않는다. 앱 업데이트(새 APK) 직후 첫 실행은 APK 에 든 도구로 다시 준비한다(F2 로 받은 yt-dlp 가 APK 것보다 새것이면 유지).
상태 변화: 앱 전용 폴더에 도구 파일 생성. 네트워크 사용 없음.
가정: (A1) youtubedl-android 가 APK 에 든 Python·yt-dlp·ffmpeg 를 첫 실행 때 앱 전용 폴더에 풀어 실행할 수 있다. (A2) QuickJS-ng 의 Linux 정적 빌드(aarch64·x86_64)를 `libqjs.so` 이름으로 APK 네이티브 라이브러리 폴더에 넣으면 Android 10+ 에서 실행된다. 둘 다 구현 첫 단계 spike 로 실측, 깨지면 반환.
화면: prototype/main.html `banner-tools-preparing`·`banner-tools-failed`·`banner-tools-failed-reason`·`btn-tools-retry`·`banner-tools-ready`·`btn-add-queue`(비활성), share-sheet.html `share-tools-msg`·`btn-share-open-app`, settings.html `tool-ytdlp-version`·`tool-ffmpeg-version`·`tool-quickjs-version`·`btn-tool-reprepare`·`tool-reprepare-msg`
완료 기준: 앱 데이터를 지운 상태로 시작하면 도구 4개의 버전 확인 명령이 모두 성공하고, 압축 해제 실패를 흉내 내면 [재시도]가 보이고 부분 파일이 남지 않는다.
인터페이스: core `Engine.prepareTools`·`Engine.resetTools`·`tools: StateFlow<ToolsState>` · port `Tools.prepare/versions/reset` · platform `LibraryTools`
배치: core engine/ToolsService·rules/Versions · platform LibraryTools·PlatformPorts · app ui/main/Banners·ui/settings/ToolsSection · ~470 (테스트 ~200)
테스트: T1.1 준비 안 됨 → 준비 후 4개 버전 확인 성공 / T1.2 준비 중 실패 → 부분 파일 없음·오류 상태 / T1.3 이미 준비됨 → 다시 풀지 않음 / T1.4 APK 업데이트 후 yt-dlp 버전 비교(새것 유지)

## F2 yt-dlp 업데이트
조건: S2-1~5, V2
입력: ① 앱 시작 시 자동 확인 1회(마지막 확인 시각 후 24시간 지났을 때만. 실행 중 주기 확인 없음) ② 설정 > 도구 [지금 업데이트]. 대상은 yt-dlp 만(ffmpeg·QuickJS 는 APK 업데이트로만).
출력: 새 버전이면 교체 후 새 버전 문자열 표시, 최신이면 "최신 버전이에요", 마지막 확인 시각 갱신.
예시: yt-dlp 2026.10.01, 최신 2026.11.20 → 교체, 도구 탭 "yt-dlp 2026.11.20 · 방금 확인". / 예외: 큐에 진행·대기 항목 있음 → [지금 업데이트] 비활성 + 아래 문구 "다운로드 중엔 업데이트할 수 없어요".
예외: 네트워크·검증 실패(받은 yt-dlp 의 버전 명령 실패 포함) → 기존 yt-dlp 가 그대로 실행된다. 최신 yt-dlp 가 앱에 든 Python 버전에서 돌지 않아 검증이 계속 실패하면 도구 탭에 "yt-dlp 를 업데이트하려면 새 앱 버전이 필요해요" 표시. 수동이면 "업데이트하지 못했어요: <사유>", 자동이면 로그에만. 자동 확인 중 큐에 항목이 생겨 교체하지 못하면 시각을 갱신하지 않는다(다음 시작 때 재확인). 교체 중엔 [큐에 추가]·[시작] 비활성.
상태 변화: 앱 전용 폴더의 yt-dlp 교체, 확인 성공 시에만 마지막 확인 시각 저장(F9), 외부 HTTP(GitHub yt-dlp 릴리스).
화면: prototype/settings.html `tool-ytdlp-checked`·`btn-tool-update`·`tool-update-msg`
완료 기준: 교체 중 실패해도 기존 yt-dlp 가 실행된다. 24시간 안 재시작에선 확인 요청을 보내지 않는다. 큐에 진행·대기 항목이 있으면 교체하지 않는다.
인터페이스: core `Engine.updateYtDlp`·자동 확인(`start()` 안) · rules `Versions.dueForCheck` · port `Http.download`·`Tools.installYtDlp` (라이브러리 내장 업데이터 미사용)
배치: core engine/YtDlpUpdater·rules/Versions·rules/ToolSources · platform JavaHttp·LibraryTools · app ui/settings/ToolsSection · ~330 (테스트 ~160)
테스트: T2.1 검증 실패 시 기존 유지 / T2.2 24시간 판정(23h 안 함, 25h 함) / T2.3 큐 진행 중 교체 거부 / T2.4 교체 거부 시 시각 미갱신

## F3 URL 입력과 큐 추가 (앱 안)
조건: S3-1~5, C6, V1
입력: 메인 화면 URL 입력창(여러 줄, 줄마다 URL 1개, 앞뒤 공백 제거, 빈 줄 무시), [붙여넣기](클립보드 텍스트를 입력창 끝에 줄 단위로 덧붙임). 포맷: 최고화질 / 1080p / 720p / 480p (mp4) / mp3 / 오디오 원본 / FLAC, 기본값은 F9 기본 포맷. [큐에 추가] 시점의 옵션: 자막(켬/끔·언어), 썸네일, 구조화 폴더, 최대 N(1~999), 단일 영상만.
출력: 유효한 줄마다 큐 끝에 항목 1개(상태 대기, 포맷 배지, 제목 자리에 URL). 추가된 줄은 입력창에서 지우고 유효하지 않은 줄만 남긴다. 음원 포맷(mp3·오디오 원본·FLAC)을 고르면 자막 옵션은 꺼진 채 비활성이고 항목에도 자막 끔으로 고정된다. 큐가 중지 상태면 추가만 하고 중지를 유지한다(Mac 과 같음).
예시: 입력 "https://youtu.be/abc\n\nhttps://www.youtube.com/@chan" + mp3 → 항목 2개(둘 다 mp3). / 예외: "hello" 한 줄 섞임 → 그 줄은 남고 경고 "URL 이 아닌 줄 1개는 추가하지 않았어요".
예외: 빈 입력 → 버튼 비활성. http/https 스킴이 아닌 줄 → 추가 안 함 + 경고(개수 포함). 도구 미준비(F1)·교체 중(F2) → 버튼 비활성. 같은 URL·같은 포맷이 대기/진행 중이거나 한 입력 안에 중복 → 하나만 추가(같은 URL = 앞뒤 공백 제거 후 문자열 일치), 경고 "이미 큐에 있는 URL 1개는 건너뛰었어요"(개수 포함), 중복 줄은 입력창에서 지움. 빈 줄 뺀 10,000줄 초과 → 앞 10,000줄만, 나머지는 남기고 경고 "한 번에 10,000줄까지 추가돼요. 나머지 N줄은 입력창에 남겼어요". 한 줄 8,192바이트 초과·공백·제어문자 포함 줄은 URL 아님. 클립보드가 비었거나 텍스트가 아님 → 아무것도 하지 않음.
상태 변화: 메모리 큐에 항목 추가(앱 프로세스가 끝나면 사라짐). 메인 화면 옵션 값 저장(F9).
화면: prototype/main.html `input-urls`·`btn-paste`·`format-chips`(`format-best`·`format-1080`·`format-720`·`format-480`·`format-mp3`·`format-audio`·`format-flac`)·`options-panel`·`opt-subs`·`opt-subs-lang`·`opt-thumb`·`opt-structured`·`opt-max-n`·`opt-max-n-error`·`opt-single`·`btn-add-queue`·`url-warning`, 공통 `btn-settings`·`nav-queue`·`nav-history`
완료 기준: 큐 실행 중에도 추가되고, 추가 후 옵션을 바꿔도 이미 들어간 항목 옵션은 그대로다. URL 아님·중복·10,000줄 경고가 각 문구로 나오고, 빈 입력·도구 미준비면 버튼이 비활성이다.
인터페이스: core `Engine.enqueue(text, options, origin=App)` · rules `UrlIntake.parse`
배치: core rules/UrlIntake·engine/QueueEngine · app ui/main/InputSection·MainViewModel · ~380 (테스트 ~160)
테스트: T3.1 여러 줄 파싱(공백·빈 줄·잘못된 줄) / T3.2 옵션 스냅샷 불변 / T3.3 중복 판정 / T3.4 음원 포맷이면 자막 옵션 꺼진 채 고정 / T3.5 상한(10,000줄·8,192바이트·제어문자)

## F4 공유로 큐 추가
조건: S4-1~5, C6
입력: 다른 앱의 공유(ACTION_SEND, text/plain) 텍스트, 최대 64KiB(UTF-8 바이트). 텍스트를 공백·줄바꿈으로 나눈 토큰 중 http/https 로 시작하는 것 전부(순서 유지, F3 의 줄 규칙 적용).
출력: 바텀시트(앱 메인 화면 위가 아니라 공유한 앱 위에 뜸): 찾은 URL 목록(최대 3개 표시 + "외 N개"), 포맷 선택(기본값 F9), [시작]·[취소]. [시작] → F3 와 같은 규칙으로 큐에 추가(옵션은 F9 현재 값), 토스트 "N개를 큐에 넣었어요", 시트 닫힘, 다운로드 자동 시작(F5). 큐가 중지 상태였으면 [재개]와 같이 중지를 풀고 시작한다 [사용자 답 2026-12-01].
예시: 유튜브 앱 공유 텍스트 "https://youtu.be/abc?si=xyz" → 시트에 URL 1개·포맷 최고화질 → [시작] → 큐 추가, 상태바 진행 알림. / 예외: 텍스트 "좋은 노래" → 토스트 "공유한 내용에 URL 이 없어요", 시트 띄우지 않음.
예외: URL 없음 → 위 토스트. 도구 준비 중·교체 중 → 시트는 띄우되 [시작] 비활성 + "도구를 준비하는 중이에요"(끝나면 자동 활성). 도구 준비 실패(F1) → [시작] 비활성 + "도구를 준비하지 못했어요. 앱을 열어 [재시도]를 눌러 주세요" + [앱 열기]. 중복 → F3 문구로 토스트. 64KiB 초과 → 앞 64KiB 만 처리하고, 잘린 지점에 걸친 마지막 토큰은 버린다. [취소]·바깥 탭 → 아무것도 추가하지 않음.
상태 변화: 메모리 큐에 항목 추가, 시트에서 바꾼 포맷은 저장하지 않음(이번 항목에만).
화면: prototype/share-sheet.html `share-sheet`·`share-url-count`·`share-url-list`·`share-url-more`·`share-format-chips`(`share-format-*` 7개)·`btn-share-cancel`·`btn-share-start`·`share-tools-msg`·`btn-share-open-app`·`toast-share-added`·`toast-share-no-url`·`toast-share-dup`
완료 기준: 공유 텍스트에서 URL 을 찾아 시트에 보이고, [시작] 한 번으로 큐에 들어가 다운로드가 시작된다. URL 없는 텍스트는 시트 없이 토스트만 나온다.
인터페이스: core `ShareText.extract` · `Engine.enqueue(urls, options, origin=Share)`(중지 상태면 재개) · app `ShareActivity`(ACTION_SEND text/plain)
배치: core rules/ShareText · app share/ShareActivity·ShareSheet·ShareViewModel · ~320 (테스트 ~70)
테스트: T4.1 공유 텍스트 URL 추출(앞뒤 문구·여러 URL·URL 없음) / T4.2 시트 포맷이 F9 를 바꾸지 않음 / T4.3 64KB 상한
[변경 2026-12-01 · 원인: 구현 누락(포맷 전달 경로) · spec-reviewer 예측: 없음] 인터페이스 `Engine.enqueue` 에 기본 인자 `format: Format? = null`(시트 포맷·F8 [다시 큐에] 포맷, 설정은 안 바꿈, 사용자 승인)

## F5 큐 실행
조건: S5-1~5, Q1, Q2
입력: 큐 대기 항목(자동 시작 — 진행 중 항목이 없으면 바로 시작). 사용자 조작: 행 [건너뛰기](진행 중) / [재시도](실패·건너뜀) / [삭제](대기) / [전체 중지](중지 상태면 [재개]) / [완료 항목 지우기].
출력: 상태 전이 대기 → 진행 → 완료|실패|건너뜀. 실패 사유 한 줄: yt-dlp 의 마지막 `ERROR:` 줄(후처리 실패는 `Postprocessing:` 줄 포함)을 위부터 대소문자 무시 부분 일치 — ① `Private video`·`Video unavailable` → "영상을 볼 수 없음: <원문>" ② `Sign in to confirm`·`age-restricted` → "로그인이 필요한 영상이에요" ③ `No space left` → "저장 공간이 부족해요" ④ `Postprocessing`·`ffmpeg` → "변환 실패" ⑤ 일치 없음 → `ERROR:` 뒤 원문. 재생목록·채널 항목 = 1항목 여러 파일, 메타 정보를 받으면 제목을 바꾼다. 하위 일부 실패 → 항목 실패, 사유에 "N개 중 M개 실패". 요약 "N개 대기 · N개 진행 · N개 실패".
예시: 항목 3개, 2번이 "Video unavailable" → 1 완료, 2 실패("영상을 볼 수 없음: Video unavailable"), 3 자동 시작·완료. / 예외: 진행 중 [전체 중지] → 현재 항목 건너뜀, 나머지 대기 유지, 자동 시작 멈춤, [재개]로 다시 시작.
예외: yt-dlp 비정상 종료 → 그 항목 실패 + 다음 진행. 도구 실행 불가 → 항목 실패 "도구가 없어요. 설정 > 도구에서 다시 준비해 주세요" + 큐 중지 상태. [재시도] → 같은 고정 옵션으로 큐 끝에 대기. 이어받기 [사용자 답 2026-12-01]: 다운로드 단계 실패(네트워크 오류·yt-dlp 비정상 종료)는 부분 파일(.part)을 남기고 재시도 때 이어받는다. 변환·저장 단계 실패, 건너뛰기·중지는 그 항목 임시 파일을 모두 지우고 재시도는 처음부터. 남아 있는 부분 파일은 그 항목을 [완료 항목 지우기]로 지울 때와 다음 앱 시작 때 삭제. 건너뛰기·중지 → 그 항목 프로세스 전부 종료.
상태 변화: yt-dlp 프로세스 실행·종료, 앱 전용 폴더 임시 파일, 끝난 항목은 공용 폴더로 이동(F6)·기록(F8).
화면: prototype/main.html `queue-summary`·`btn-stop-all`·`btn-resume`·`btn-clear-done`·`queue-list`·`queue-row-running`·`btn-row-skip`·`queue-row-waiting`·`btn-row-delete`·`queue-row-done`·`queue-row-done-exists`·`queue-row-skipped`·`btn-row-retry-skipped`·`queue-row-failed`·`row-failed-reason`·`btn-row-retry-failed` (행 id 는 행 종류별 대표, 실제는 반복 템플릿)
완료 기준: 동시 진행 항목은 최대 1개. 실패 뒤 다음 항목이 자동 시작된다. 건너뛰기·중지·실패 뒤 yt-dlp·ffmpeg·qjs 프로세스가 남지 않는다(`adb shell ps` 확인). 사유 매핑 ①~⑤가 예시대로. 다운로드 단계 실패 뒤 [재시도]하면 이미 받은 바이트부터 이어받는다(가짜 실행기에서 이어받기 인자·부분 파일 유지 확인 + 수동 점검). 다운로드 중에도 화면 입력이 막히지 않는다(수동 점검: 진행 중 큐 스크롤·URL 입력·버튼 반응이 1초 안).
인터페이스: core `Engine.skip/stopAll/resume/retry/delete/clearDone` · `queue: StateFlow<QueueView>` · rules `QueueMachine.apply`·`FailureMapper.map` · port `YtDlpRunner.run/cancel`·`WorkDir` · platform `LibraryYtDlpRunner`·`ProcessReaper`
배치: core rules/QueueMachine·rules/FailureMapper·engine/QueueEngine·engine/DownloadJob · platform LibraryYtDlpRunner·ProcessReaper·FileWorkDir · app ui/main/QueueList·QueueRow · ~1,150 (테스트 ~450)
[변경 2026-12-01 · 원인: 경계값(빈 ERROR 줄·ERROR 줄 없음) · spec-reviewer 예측: 없음] 사유 ⑤ 보충 — 뒤가 빈 `ERROR:` 줄은 건너뛰고, ERROR 줄이 없으면 마지막 비어 있지 않은 출력 줄(진행 줄 제외) 원문, 그것도 없으면 `exit <코드>`. 사유가 빈 문자열이 되지 않는다 · 메인 결정(에뮬레이터 비행기 모드 점검에서 빈 사유 발견)
테스트: T5.1 상태 전이(가짜 실행기) / T5.2 실패 후 다음 시작 / T5.3 전체 중지 후 자동 시작 멈춤 / T5.4 재시도 = 같은 옵션·큐 끝 / T5.6 실패 단계별 부분 파일 유지·삭제 / T5.5 사유 매핑 ①~⑤·우선순위

## F6 다운로드 결과물 규칙
조건: S6-1~5, C3, C6, C7, V1, V2
입력: 항목의 URL 과 고정 옵션(F3·F4).
출력(파일):
- 파일명 `제목 [화질].확장자`(제목이 비면 영상 ID, 둘 다 없으면 `_` — 이때는 "이미 있음" 판정 없이 받음) — 화질 표기: 최고화질 `best`, `1080p`/`720p`/`480p`, mp3 `mp3`, 오디오 원본 `audio`, FLAC `flac`. `/ \ : * ? " < > |`·제어문자는 `_`(MediaStore 가 바꾸는 문자를 미리 같은 규칙으로 바꿔 실제 이름과 일치시킨다). 작업 중 이름(`.part`·포맷 접미 포함)까지 255바이트 이하가 되도록 제목을 자른다. 구조화 폴더의 업로더·재생목록 폴더 이름도 같은 치환·길이 규칙.
- 포맷별 선택(판정 기준):

| 포맷 | 선택 | 후처리 |
|---|---|---|
| 최고화질 | `bv*+ba/b` | mp4 병합 |
| 1080p/720p/480p (H) | `bv*[height<=H][vcodec^=avc1]+ba[acodec^=mp4a]/bv*[height<=H]+ba/b[height<=H]` | mp4 병합 |
| mp3 | `ba/b` | 오디오 추출 mp3, 품질 0(V0), 썸네일 커버 삽입, 메타데이터 삽입 |
| 오디오 원본 | `ba/b` | 오디오 추출, 재인코딩 없음. 결과 컨테이너가 webm 이면 재인코딩 없이 mka 로 바꿔 저장(Music 컬렉션이 webm 을 거부 — spike S7 실측) |
| FLAC | `ba/b` | 오디오 추출 flac |

- 모든 실행에 QuickJS 를 JS 런타임(`--js-runtimes quickjs:<qjs 경로>`)으로, ffmpeg 위치를 도구 경로로 지정. 다운로드·후처리는 앱 전용 폴더에서 한다.
- 자막(켬, 영상 포맷만): 직접 자막 우선, 없으면 자동 생성 자막, 그 언어 자막을 mp4 에 내장. 둘 다 없으면 자막 없이 성공.
- 썸네일(켬, 영상 포맷): 썸네일을 mp4 커버로 내장. 별도 이미지 파일은 만들지 않는다. mp3 커버는 옵션과 무관하게 항상. 오디오 원본·FLAC 은 썸네일 켬일 때 커버 내장을 시도하고, 내장이 안 되면 커버 없이 성공(항목 실패 아님, 로그에 한 줄).
- 완료 파일 이동: 영상 → `Movies/ytDownloader/`, 음원(mp3·오디오 원본·FLAC) → `Music/ytDownloader/`. 구조화 폴더(켬)면 그 아래 `업로더/재생목록/`(재생목록 아니면 재생목록 단계 생략). 재생목록·채널 항목의 '업로더'는 재생목록 소유자 한 명 — 항목의 모든 파일이 한 폴더에 모인다 [사용자 답 2026-12-01]. 이동 뒤 앱 전용 폴더 사본 삭제.
- 재생목록·채널: yt-dlp 기본 순서(채널은 최신 업로드순, 재생목록은 목록 순서)로 앞에서 N 개. 단일 영상만(켬)은 영상+재생목록 파라미터 URL 에서 영상 하나만, 순수 재생목록·채널 URL 엔 영향 없음.
- 공용 폴더 같은 경로에 이 앱이 만든 같은 이름 파일이 있으면 다시 받지 않는다. 단일 영상 → 완료 "이미 있음", 재생목록 → 받은 것·건너뛴 것 합쳐 완료.
예시: `https://youtu.be/abc`(제목 "Lo-fi Mix"), 1080p, 자막 ko → `Movies/ytDownloader/Lo-fi Mix [1080p].mp4`(ko 자막 트랙 포함), 앱 전용 폴더에 남는 파일 없음. / 예외: 같은 항목 다시 실행 → 파일 그대로, 완료 "이미 있음".
예외: 병합·변환 실패, 저장 공간 부족, 로그인 필요·연령 제한 → 항목 실패, 사유는 F5 매핑, 중간 파일 삭제. 공용 폴더 이동 실패 → 항목 실패 "파일을 저장하지 못했어요", 앱 전용 폴더 사본 삭제. 앱 재설치 전에 만든 파일은 "이 앱이 만든 파일"로 판정하지 못해 같은 이름 뒤에 번호가 붙은 새 파일이 생길 수 있다(허용).
상태 변화: 앱 전용 폴더 임시 파일 생성·삭제, MediaStore 에 파일 추가(갤러리·음악 앱에 보임).
가정: (A3) 공식 yt-dlp 배포물에 EJS 스크립트가 포함돼 있고 QuickJS-ng 로 유튜브 JS 처리가 된다 — F1 spike 에서 실측. (A4) 채널 URL 의 구조화 폴더 재생목록 단계엔 채널 탭 이름이 들어가고, 채널 루트 URL 에서도 받는 파일은 최대 N 개다(탭마다 N 개가 아님) — 구현 때 실측, 다르면 반환. (A6) 앱에 든 Python 에 yt-dlp 가 FLAC·opus 커버 내장에 쓰는 모듈이 있는지 spike 에서 확인(없으면 위 '커버 없이 성공' 규칙으로 처리).
완료 기준: 7개 포맷 각각 yt-dlp 인자가 위 표·규칙과 일치한다(인자 생성 단위 테스트). 공용 폴더 경로 결정(포맷·구조화 폴더)이 단위 테스트로 맞다. 실제 다운로드는 수동 점검 목록에 둔다.
인터페이스: core rules `YtDlpArgs.build`·`FileNames`·`Placement` · port `MediaSaver.exists/save` · platform `MediaStoreSaver`
배치: core model/Format·rules/YtDlpArgs·rules/FileNames·rules/Placement·engine/DownloadJob(저장) · platform MediaStoreSaver · ~560 (테스트 ~300)
테스트: T6.1 포맷 7종 인자 / T6.2 파일명·화질 표기·대체 문자·255바이트 / T6.3 자막 내장은 영상만·자동 자막 / T6.4 공용 폴더 경로(영상/음원·구조화) / T6.5 최대 N·단일 영상만 / T6.6 QuickJS·ffmpeg 경로 인자 / T6.7 이미 있음 판정
[변경 2026-12-01 · 원인: 모호 · spec-reviewer 예측: 없음] 재생목록 업로더 기준 명시(사용자 승인)
[변경 2026-12-01 · 원인: 경계값 · spec-reviewer 예측: 없음] 제목 없을 때 파일명 대체(영상 ID → `_`) · 메인 결정
[변경 2026-12-01 · 원인: 외부 동작 · spec-reviewer 예측: 있음] 오디오 원본 webm → mka 저장(사용자 승인, A7 실측)

## F7 진행 표시와 로그
조건: S7-1~5, Q1
입력: 진행 중 항목의 yt-dlp 출력 줄.
출력: 항목 행에 진행 바, `42% · 3.1MB/s · 남은 0:37`, 재생목록·채널이면 `2/5`, 단계(다운로드 중 / 변환 중 / 저장 중) — `[download]` 진행 줄이면 다운로드 중, 병합·오디오 추출·내장 등 후처리 줄(`[Merger]`·`[ExtractAudio]`·`[Embed…]`·`[Metadata]`·`[FixupM3u8]` 등)이 나오면 변환 중, yt-dlp 종료 뒤 공용 폴더로 옮기는 동안 저장 중. 메인 화면 하단 로그 영역(기본 접힘)에 원문 줄 누적, [복사]. 상태바 진행 알림(F10)에도 같은 % 와 제목.
예시: 줄 `[download]  42.0% of 50.00MiB at 3.10MiB/s ETA 00:37` → 42%, 3.1MB/s, 남은 0:37. / 예외: `[youtube] abc: Downloading webpage` → 진행 값 그대로, 로그에만.
예외: 진행 줄이 없으면 불확정 바. 속도 단위 KiB→KB, MiB→MB, GiB→GB, 소수 1자리. 남은 시간 1시간 미만 `m:ss`, 이상 `h:mm:ss`, `Unknown` 이면 생략. 로그는 최근 5,000줄만, 한 줄은 앞 2,000자까지(넘으면 자르고 끝에 `…`). 상태바 알림 갱신은 1초에 1회 이하(마지막 값은 단계 전환·종료 때 한 번 더 반영).
[변경 2026-12-01 · 원인: 경계값 · spec-reviewer 예측: 없음] 로그 한 줄 길이 상한 추가·알림 마지막 값 반영 · 메인 결정
상태 변화: 없음(메모리만).
화면: prototype/main.html `row-progress-bar`·`row-progress-text`·`row-stage`·`row-playlist-count`·`log-panel`·`log-text`·`btn-log-copy`, 상태바 `notif-progress`(F10)
완료 기준: 진행 줄 예시가 올바른 수치·단계로 해석되고 해석 실패 줄이 화면을 멈추지 않는다.
인터페이스: core rules `ProgressParser.parseLine`·`LogBuffer` · `QueueView` 의 진행·단계·로그 스냅샷
배치: core rules/ProgressParser·rules/LogBuffer · app ui/main/QueueRow·LogPanel · ~280 (테스트 ~160)
테스트: T7.1 진행 줄 파싱(%, 단위, ETA, n/m) / T7.2 이상한 줄 무시 / T7.5 단계 전환(다운로드→변환→저장) / T7.3 로그 5,000줄 상한 / T7.4 알림 갱신 1초 제한
[변경 2026-12-05 · 원인: 사용자 요청 · spec-reviewer 예측: 없음] 로그 영역에 [지우기](`btn-log-clear`, "지우기"/"Clear") 추가 — 누르면 버퍼를 즉시 비우고 이후 줄은 다시 쌓인다(확인 창 없음, 진행 중 항목에 영향 없음). 항목이 시작될 때마다(재시도 포함) 머리줄 `── <표시 이름> ──` 을 먼저 넣는다(표시 이름 = 그 시점 항목 제목, 모르면 URL. 머리줄도 2,000자·5,000줄 상한에 포함). [지우기]는 줄이 있을 때만 활성, 엔진 진입은 기존 명령 경로(`post`/`command`)에 명령 하나 추가. 불변: 진행 해석·5,000줄 상한·[복사](머리줄은 복사 내용에 포함)·F14 tail(로그 버퍼와 독립). 완료 기준: T7.6·T7.7 통과. 테스트 T7.6 [지우기] 뒤 비고 새 줄은 쌓임 / T7.7 항목 시작·재시도 때 머리줄 1개 · 사용자 답
- 확정: 정책 2026-12-05
- 상태: 완료 2026-12-05 (변경분)

## F8 다운로드 기록
조건: S9-1~5, Q3
입력: 끝난 항목(완료·실패, 건너뜀 제외). 조작: 행 탭 [열기](기본 앱으로) / 행 메뉴 [공유]·[다시 큐에]·[삭제], [전체 삭제](확인창).
출력: 기록 탭(최신 위): 제목, URL, 포맷, 완료 시각(로컬), 결과(성공/실패), 저장 위치(공용 폴더 경로). 최대 500개. 재생목록 항목은 저장 위치가 폴더이고 [열기] 대신 파일 앱으로 폴더 열기(못 열면 "파일 앱에서 <그 항목의 저장 위치> 를 열어 주세요" 토스트). 실패 행은 결과 자리에 실패 사유(F5 문구)를 보여 주고 저장 위치는 없으며, 탭해도 열지 않고 행 메뉴는 [다시 큐에]·[삭제]만([공유] 없음). [전체 삭제] 확인창: 제목 "기록을 모두 지울까요?", 본문 "받은 파일은 지우지 않아요.", [취소]·[삭제].
예시: 501번째 추가 → 가장 오래된 1개 삭제. / 예외: [열기] 했는데 파일이 지워짐 → 행에 "파일을 찾을 수 없음", 앱을 열지 않음.
예외: 기록 파일 손상 → 빈 기록으로 시작, 손상 파일은 `history.json.bak`, 로그에 기록. 열 수 있는 앱 없음 → 토스트 "이 파일을 열 앱이 없어요". [다시 큐에] → 그 URL·포맷과 현재 옵션으로 F3 규칙. 저장 실패 → 토스트 "기록을 저장하지 못했어요", 화면 기록은 프로세스 종료 전까지 유지.
상태 변화: 앱 전용 폴더 `history.json` 쓰기. 삭제는 기록만, 파일은 건드리지 않음.
화면: prototype/history.html `history-list`·`history-empty`·`btn-history-clear-all`·`history-row-success`·`history-row-playlist`·`history-row-failed`·`history-failed-reason`·`history-row-missing`·`history-missing-label`·`history-title`·`history-url`·`history-format`·`history-time`·`history-result`·`history-location`·`btn-history-menu`·`history-menu`·`menu-share`·`menu-requeue`·`menu-delete`·`dialog-clear-all`·`btn-clear-cancel`·`btn-clear-confirm`·`toast-no-app`·`toast-open-folder`·`toast-history-save-failed`, 공통 `nav-queue`·`nav-history` (행 id 는 대표, 실제는 반복 템플릿)
완료 기준: 재시작 후 기록이 유지되고 500개 상한을 지키며 손상 파일로도 앱이 뜬다. 지워진 파일은 "파일을 찾을 수 없음"으로 표시된다.
인터페이스: core `Engine.history*`(목록·삭제·전체 삭제·다시 큐에) · rules `HistoryRules.push` · port `TextStore`·`MediaSaver.isAlive` · app `system/Opener`
배치: core rules/HistoryRules·engine/HistoryService · platform FileTextStore·MediaStoreSaver · app ui/history/HistoryScreen·HistoryRow·HistoryViewModel·system/Opener · ~600 (테스트 ~160)
테스트: T8.1 500개 상한 / T8.2 손상 파일 → 빈 기록 + .bak / T8.3 삭제가 파일을 안 지움 / T8.4 파일 없음 판정
[변경 2026-12-01 · 원인: 구현 누락("이미 있음" 항목 uri 없음) · spec-reviewer 예측: 없음] port `MediaSaver.find`(이미 있는 파일 uri) 추가, [다시 큐에]는 `Engine.enqueue(format=기록 포맷)` · 메인 결정

## F9 설정
조건: S11-1~5, Q3
입력(키 · 기본값): 기본 포맷 최고화질 mp4 · 자막 끔 / 언어 `ko`(영문자·하이픈 2~10자) · 썸네일 끔 · 구조화 폴더 끔 · 최대 N 5(1~999) · 단일 영상만 끔 · 알림 켬 · yt-dlp 마지막 확인 시각 없음. 메인 화면 옵션은 설정 '다운로드 기본값'과 같은 값(어느 쪽에서 바꿔도 즉시 저장).
출력: 앱 전용 폴더 `settings.json`. 변경 즉시 저장, 재시작 후 유지. 설정 화면에 도구(F1·F2)·알림 허용 안내(F10)·앱 정보(F12) 영역.
예시: 최대 N 20 → 재시작 후 20. / 예외: 최대 N 0 → 저장 안 하고 입력칸 아래 "1~999 사이로 입력해 주세요".
예외: 범위 밖 값 → 저장 거부 + 입력칸 문구(최대 N "1~999 사이로 입력해 주세요", 자막 언어 "영문자·하이픈 2~10자로 입력해 주세요"). 설정의 기본 포맷을 음원으로 바꿔도 자막 기본값은 그대로 둔다(영상 포맷 항목에 쓰임). 파일 손상·없음 → 전부 기본값, 손상 파일은 `settings.json.bak`. 일부 키만 없음·범위 밖 → 그 키만 기본값. 저장 실패 → 토스트 "설정을 저장하지 못했어요", 이전 값 유지.
상태 변화: `settings.json` 쓰기.
화면: prototype/settings.html `btn-settings-back`·`set-default-format`·`set-subs`·`set-subs-lang`·`set-subs-lang-error`·`set-thumb`·`set-structured`·`set-max-n`·`set-max-n-error`·`set-single`·`toast-settings-save-failed`
완료 기준: 모든 키가 재시작 후 유지되고 손상 파일·범위 밖 값에서 기본값·거부가 동작한다.
인터페이스: core `Engine.updateSettings` · `settings: StateFlow<Settings>` · rules `SettingsRules.validate/mergeDefaults`
배치: core rules/SettingsRules·engine/SettingsService · platform FileTextStore · app ui/settings/SettingsScreen·SettingsViewModel · ~560 (테스트 ~180)
테스트: T9.1 기본값 / T9.2 왕복 저장 / T9.3 손상 파일 / T9.4 범위 검사

## F10 백그라운드 실행과 알림
조건: S8-1~5, S10-1~5, Q4
입력: 큐에 진행 항목이 생김 / 대기·진행 항목이 0개가 됨(완료·실패·건너뜀 행만 남은 경우 포함), 알림 설정(F9), 알림 권한(Android 13+ POST_NOTIFICATIONS). 진행 알림의 [중지].
출력: ① 진행 중엔 포그라운드 서비스 상태바 알림 "다운로드 중 · <제목> 42%"(+ "외 N개 대기") + [중지]. 앱을 닫거나 최근 앱에서 지워도 계속. 대기·진행 항목이 0개가 되거나 중지 상태가 되면 서비스 종료·알림 제거. ② 알림 켬이면 완료 "다운로드 완료: <제목>"(탭하면 단일 영상은 파일 열기, 재생목록은 앱 기록 탭), 실패 "다운로드 실패: <제목>", 큐 종료 "모든 다운로드가 끝났어요 (완료 N · 실패 N)" — 직전 큐 종료 이후 완료·실패 둘 다 0이면 큐 종료 알림 생략.
예시: 공유로 1개 추가 후 앱 전환 → 상태바 진행 알림 → 완료 알림 1개 + 큐 종료 알림 1개, 진행 알림 사라짐. / 예외: 진행 알림 [중지] → F5 [전체 중지]와 같음, 진행 알림 사라짐.
예외: 알림 설정 끔 → ②만 보내지 않음(① 진행 알림은 항상). 첫 다운로드 시작 때 Android 13+ 이고 권한 미결정이면 권한 요청 1회. 권한 거부 [사용자 답 2026-12-01] → 백그라운드 다운로드는 그대로 계속(상태바 진행 알림·[중지]는 보이지 않으므로 진행·중지는 앱 화면에서). 메인 화면과 설정에 "알림이 꺼져 있어요. 진행 상황을 상태바에서 보려면 허용해 주세요" + [허용하기](시스템 설정 열기) 표시. 시스템의 포그라운드 서비스 시간 한도에 걸려 서비스가 멈춰야 하면 → 진행 중 항목은 다운로드 단계 실패와 같게(부분 파일 유지) 실패 "시스템 제한으로 중단됐어요", 큐는 중지 상태, 서비스 종료. 시스템이 앱 프로세스를 강제 종료 → 큐는 사라지고 다음 실행 때 진행 중이던 항목은 기록에 남지 않는다(앱 전용 폴더 임시 파일은 다음 시작 때 삭제).
상태 변화: 포그라운드 서비스 시작·종료, OS 알림, 권한 요청.
가정: (A5) 포그라운드 서비스 유형은 specialUse(시간 한도 없음, 사용자 결정 2026-12-01 · design/baseline.md D7). 시간 한도 처리 경로는 정책 변화·dataSync 전환 대비로 유지.
화면: prototype/main.html `banner-notif-off`·`btn-notif-allow`·`notif-progress`·`notif-progress-title`·`notif-progress-more`·`notif-progress-bar`·`btn-notif-stop`, settings.html `set-notif`·`set-notif-perm-off`·`btn-set-notif-allow`
완료 기준: 다운로드 중 앱을 최근 앱에서 지워도 다운로드가 끝까지 진행되고(판정 기기: 사용자 arm64 실기기 + x86_64 에뮬레이터, 제조사 배터리 최적화로 죽는 경우는 Q4 의 시스템 강제 종료로 본다), 대기·진행 항목이 0개가 되면 진행 알림이 사라진다. 3종 알림 문구가 맞고 설정 끔이면 ②가 나가지 않는다. 권한 거부여도 다운로드가 끝난다.
인터페이스: core rules `NotificationRules` · `Engine.onSystemLimit`·`events: SharedFlow` · app `service/DownloadService`(specialUse)·`ServiceController`·`Notifier`
배치: core rules/NotificationRules·engine/QueueEngine(onSystemLimit) · app service/DownloadService·ServiceController·Notifier·ui/main/Banners · 매니페스트 · ~500 (테스트 ~140)
테스트: T10.1 이벤트별 문구 / T10.2 끔이면 ② 미발송(가짜 알림기) / T10.3 큐 비면 서비스 종료 / T10.4 [중지] = 전체 중지 / T10.5 다음 시작 시 남은 임시 파일 삭제 / T10.6 시간 한도 도달 → 항목 실패·큐 중지

## F11 다국어와 테마
조건: C8
입력: 기기 언어, 기기 다크 모드.
출력: 기기 언어가 한국어면 ko, 그 외는 en 문구. 다크 모드는 시스템을 따라 실시간 전환. 설정 항목 없음.
예시: 기기 언어 English → [큐에 추가] 가 [Add to Queue]. / 예외: 기기 언어 日本語 → en.
예외: 번역 키 누락 → 빌드 실패로 막는다(ko·en 키 집합 검사).
상태 변화: 없음.
화면: 모든 prototype 화면(라이트/다크 토글로 확인)
완료 기준: ko·en 문자열 리소스 키 집합이 같다(테스트·린트로 검사). 다크 모드 전환이 재시작 없이 반영된다.
인터페이스: app `ui/Texts`(코드 → 문자열 id) · res `values/`·`values-ko/`
배치: app res/values/strings.xml·res/values-ko/strings.xml·ui/Texts·ui/theme/Theme · ~420 (테스트 ~50)
테스트: T11.1 ko/en 키 집합 일치

## F12 앱 새 버전 확인
조건: S12-1~5, C4
입력: 앱 시작 시 GitHub gloriouslegacy/ytDownloaderAndriod Releases 최신 태그(1회), 설정 > 앱 정보 [업데이트 확인].
출력: 최신 > 현재(semver, `v` 접두 허용)이면 메인 화면 배너 "새 버전 vX.Y.Z 있음" + [릴리스 페이지 열기](브라우저). 수동 확인에서 최신이면 "최신 버전이에요", 새 버전이 있으면 그 자리에 "새 버전 vX.Y.Z 있어요" + [릴리스 페이지 열기].
예시: 현재 1.0.0, 최신 v1.2.0 → 배너. / 예외: 오프라인 → 시작 시 로그만, 수동이면 "업데이트를 확인하지 못했어요".
예외: 태그가 semver 아님·프리릴리스 → 무시. 앱 안에서 APK 를 받거나 설치하지 않는다.
상태 변화: 외부 HTTP 1회, 브라우저 열기.
화면: prototype/main.html `banner-app-update`·`btn-open-release`, settings.html `app-version`·`btn-app-update-check`·`app-update-msg`·`btn-app-open-release`
완료 기준: 버전 비교가 맞고 실패해도 시작 흐름을 막지 않는다.
인터페이스: core `Engine.appUpdate: AppUpdateCheck`(프로퍼티, `check(manual)`·시작 시 1회) · rules `Versions.isNewer` · port `Http.getJson`
배치: core rules/Versions·engine/AppUpdateCheck · app ui/main/Banners·ui/settings/AppInfoSection · ~200 (테스트 ~90)
테스트: T12.1 버전 비교(1.0.0<1.2.0, v 접두, 1.10.0>1.9.0) / T12.2 프리릴리스 무시 / T12.3 실패 시 오류 반환만
[변경 2026-12-01 · 원인: 구현 제약(detekt 함수 수) · spec-reviewer 예측: 없음] 인터페이스 `Engine.checkApp` → `Engine.appUpdate` 프로퍼티(사용자 승인)
[변경 2026-12-05 · 원인: 사용자 요청 · spec-reviewer 예측: 없음] APK 직접 내려받기 — 최신 릴리스의 assets 에서 기기 ABI(`Build.SUPPORTED_ABIS` 순서)에 맞는 `ytDownloader_<VERSION>_<abi>.apk`(VERSION = 태그에서 `v` 뺀 값)를 찾으면 배너·설정의 버튼이 [APK 내려받기]("APK 내려받기"/"Download APK")가 되고 누르면 그 asset 의 `browser_download_url` 을 브라우저로 연다(브라우저가 받고, 설치는 사용자가 브라우저·알림에서). 못 찾거나 URL 이 `https://github.com/gloriouslegacy/ytDownloaderAndriod/releases/download/` 로 시작하지 않으면 지금처럼 [릴리스 페이지 열기]. 앱 안에서 APK 를 받거나 설치하지 않는다는 예외 칸은 그대로(REQUEST_INSTALL_PACKAGES 없음). testTag 는 기존 id(`btn-open-release`·`btn-app-open-release`) 유지. 인터페이스: rules `UpdateAsset.pick(version, assets, abis): String?`(순수) · AppUpdateCheck 의 최신 정보에 assets(name·url) 추가(`check(manual)` 시그니처 불변) · app 이 `Build.SUPPORTED_ABIS` 로 `UpdateAsset.pick` 을 직접 부른다. 화면 문구는 목업과 다를 수 있음(이 줄 기준). 가정: URL 은 앞부분만 검사(태그 경로와 이름의 버전 일치는 보지 않음 — asset 은 저장소 소유자만 올림), assets 추가로 응답이 커져도 1MiB 상한 안. 불변: 버전 비교·프리릴리스 무시·시작 시 1회·실패 시 로그만. 완료 기준: T12.4 통과. 예시: version `1.2.0`, assets `ytDownloader_1.2.0_arm64-v8a.apk`→`https://github.com/gloriouslegacy/ytDownloaderAndriod/releases/download/v1.2.0/ytDownloader_1.2.0_arm64-v8a.apk`, abis `[arm64-v8a, armeabi-v7a]` → 그 URL. / 예외: abis `[armeabi-v7a]` → null([릴리스 페이지 열기]). 테스트 T12.4 asset 고르기(abis 목록 앞쪽 우선 — `[x86_64, arm64-v8a]` 면 x86_64 asset, 맞는 ABI 없음 → null, 다른 버전 이름 → null, 다른 호스트·경로 URL → null) · 사용자 답
- 확정: 정책 2026-12-05
- 상태: 완료 2026-12-05 (변경분)

## F13 릴리스 빌드
조건: C1, C4, C5
입력: `v*` 태그 푸시(또는 수동 실행) — 구현 완료 뒤 최종 1~2회만(C5). 레포 secrets 의 릴리스 keystore·비밀번호.
출력: GitHub Release 에 서명 APK 2개 `ytDownloader_<VERSION>_arm64-v8a.apk`·`ytDownloader_<VERSION>_x86_64.apk`, 릴리스 노트와 README 에 설치 안내(출처를 알 수 없는 앱 설치 허용).
예시: 태그 v1.0.0 → Release v1.0.0 에 APK 2개. / 예외: 태그와 앱 versionName 불일치 → 워크플로 실패, Release 만들지 않음.
예외: 빌드·서명 실패, secrets 없음 → Release 만들지 않음, 워크플로 실패. 수동 실행은 Release 를 만들지 않고 APK 를 워크플로 아티팩트로만 올린다. `<VERSION>` 은 `v` 없는 versionName. 두 APK 모두 같은 keystore 로 서명하고 versionCode 가 이전 릴리스의 같은 ABI APK 보다 커서, 이전 버전 위에 업데이트 설치가 된다.
상태 변화: GitHub Release 생성.
완료 기준: 워크플로 1회로 APK 2개가 올라가고, arm64 실기기에 설치되며, 다음 버전 APK 가 데이터 유지한 채 위에 설치된다(수동 확인).
인터페이스: `.github/workflows/release.yml` · `app/build.gradle.kts`(ABI split·versionCode = 기본×10 + ABI 코드(1=arm64, 2=x86_64)·서명)
산출물: 레포
배치: .github/workflows/release.yml·app/build.gradle.kts·README.md · ~200
[변경 2026-12-01 · 원인: 사용자 요청 · spec-reviewer 예측: 없음] README.md 는 빈 파일로 둔다(설치 안내는 릴리스 노트에만, 사용자 답)
[변경 2026-12-01 · 원인: 사용자 요청 · spec-reviewer 예측: 없음] 위 변경 철회 — README 에 설치 안내 복원 + MIT 라이선스 절, 루트 `LICENSE`(MIT) 추가(사용자 답)
[변경 2026-12-01 · 원인: 의존 라이선스(youtubedl-android GPL-3.0) · spec-reviewer 예측: 없음] 라이선스 MIT → GPL-3.0(저장소·APK 전체, 사용자 답)
[변경 2026-12-01 · 원인: 사용자 요청 · spec-reviewer 예측: 없음] 출력에 초보자용 설치 매뉴얼 `ytDownloader_<VERSION>_install-guide.html` 추가(원본 `docs/guide/install.html`, `__VERSION__` 을 워크플로가 치환, Release·수동 실행 아티팩트 모두 첨부, 사용자 답)
테스트: T13.1 워크플로 성공 / 수동 점검 목록: 포맷 7종 실제 다운로드(QuickJS 경유), 공유 진입, 앱 닫은 뒤 완료, 알림, 공용 폴더 노출, 업데이트 설치

## F14 로그 정책 (Logcat)
조건: design/baseline.md D10
입력: engine·platform·app 이 `Logger` 로 보내는 이벤트, 실패로 끝난 항목의 yt-dlp 출력 줄.
출력: 릴리스 빌드는 Info·Warn·Error 만 Logcat 에 쓰고 Debug 는 버린다. 디버그 빌드는 전부. D10 측정 이벤트 중 지금 Debug 인 것(성공 저장 `media.save ms`, 종료 코드 0)은 Info 로 올린다. 필드 `file`(작업 폴더 파일 경로)은 빌드 종류와 무관하게 마지막 조각의 파일 이름을 `***` 로 가리고 폴더와 확장자(마지막 점 뒤)만 남긴다. 항목이 실패(F5 `Failed`)로 끝나면 그 시도의 yt-dlp 원문 중 `[download]` 진행 줄을 뺀 마지막 50줄을 Warn 이벤트 `ytdlp_tail item=<id> attempt=<n> i=<k> line=<원문>` 으로 한 줄씩 남긴다(가림 없음, F7 의 한 줄 2,000자 상한 적용).
예시: `file=/data/user/0/<앱>/no_backup/work/12/My Title.mp4` → `file=/data/user/0/<앱>/no_backup/work/12/***.mp4`. / `Title.f137.mp4.part` → `***.part`. / 실패 시도의 (진행 줄 뺀) 출력이 12줄 → `ytdlp_tail` 12개(i=1..12), 300줄 → 마지막 50줄.
예외: 확장자 없는 이름 → `폴더/***`, 폴더 없는 이름 → `***.<확장자>`, 빈 값 → 그대로. `rel`(MediaStore 상대 폴더, 끝 `/`, 파일 이름 없음)은 그대로. 완료·건너뜀·사용자가 중지·삭제한 항목은 원문을 Logcat 에 쓰지 않는다. 재생목록 항목은 그 시도 전체 출력 기준. 인자 마스킹 `YtDlpArgs.maskForLog` 는 대상 목록이 생길 때(쿠키 도입) 연결한다 — 이번 범위 밖.
가정: `ytdlp_tail` 원문·예외 문자열(`detail`·`error` 필드)·폴더 이름(업로더·재생목록)에는 파일 이름·제목이 남을 수 있다(사용자가 원문 그대로를 고름, Logcat 은 adb 로만 보임). LogcatLogger 의 기존 제어문자 이스케이프는 유지하고, Logcat 한 항목 바이트 상한을 넘는 긴 줄은 잘릴 수 있다(허용).
불변: 이벤트 이름·`event key=value` 형식·태그 `ytd`(D10), 디버그 빌드는 모든 레벨 출력.
- 확정: 정책 2026-12-05
- 상태: 완료 2026-12-05
상태 변화: 없음(Logcat 만).
완료 기준: T14.1~T14.4 통과(릴리스 설정 로거가 Debug 를 버리고, `file` 값에 파일 이름이 남지 않으며, 실패 항목의 마지막 50줄이 Warn 으로 남는다).
인터페이스: core rules `LogRedact.path(String): String`(순수) · engine 실패 종료 처리에서 `ytdlp_tail` 기록(기존 진행 줄 뺀 notes 버퍼 사용) · platform 레벨 필터(LogcatLogger 를 감싸는 필터 또는 최저 레벨 인자 — JVM 에서 가짜 위임 대상으로 시험 가능한 꼴, 값은 app 이 `BuildConfig.DEBUG` 로 정해 넘김)
배치: core rules/LogRedact·engine/DownloadJob·SaveStep · platform LogcatLogger·PlatformPorts · app App.kt · ~90 (테스트 ~90)
테스트: T14.1 경로 가림(폴더·확장자 유지, 점 여럿, 확장자 없음, 폴더 없음, 빈 값) / T14.2 실패 시도 tail(50줄 미만·초과, 진행 줄 제외) / T14.3 완료·건너뜀·중지 항목은 tail 없음 / T14.4 최저 레벨 Info 면 Debug 버림(가짜 위임 대상)
[변경 2026-12-05 · 원인: 사용자 요청 · spec-reviewer 예측: 없음] 신설(baseline D10 "실패 시 마지막 50줄" 구현 + 릴리스 레벨·경로 가림), 사용자 답

## F15 앱 아이콘
조건: 사용자 요청(2026-12-05), Mac 버전과 같은 모양
입력: 없음(정적 리소스).
출력: 런처 아이콘 = 적응형 아이콘. 배경 단색 `#3A6EA5`, 전경 흰색 다운로드 화살표(세로 막대 + 아래 꺾쇠 + 밑줄, 끝이 둥근 선 — `ytDownloaderMac/src-tauri/icons/icon.svg` 좌표: 막대 y270→600, 꺾쇠 (372,470)-(512,610)-(652,470), 밑줄 y740, 선 굵기 72)를 벡터로 그린다(화살표 외접원 지름이 66dp 이하가 되게 축소, 약 0.1dp/단위, 108dp 캔버스 가운데). 흑백 레이어(Android 13+ 테마 아이콘)는 같은 전경 벡터. 매니페스트 `android:icon`·`android:roundIcon` 지정.
예시: 원형 마스크 런처 → 파란 원 안 흰 화살표. / 테마 아이콘 켬 → 시스템 색의 흑백 화살표. / 예외: 사각·물방울 마스크 → 밑줄의 둥근 끝까지 안전 영역 안이라 잘리지 않음.
예외: 전경은 108dp 캔버스의 안전 영역(지름 66dp) 안에 둔다. 비트맵 PNG 는 만들지 않는다(minSdk 29 라 적응형만). 알림 작은 아이콘은 지금처럼 시스템 아이콘(변경 없음).
상태 변화: 없음.
완료 기준: 디버그 APK 를 설치하면 런처에 파란 배경·흰 화살표 아이콘이 잘리지 않고 보이고, 테마 아이콘 켬에서 흑백으로 보인다(에뮬레이터 스크린샷).
인터페이스: res `mipmap-anydpi-v26/ic_launcher.xml`·`ic_launcher_round.xml`, `drawable/ic_launcher_foreground.xml`, `values/ic_launcher_colors.xml`(색 `ic_launcher_background`), `AndroidManifest.xml`
배치: app/src/main/res · app/src/main/AndroidManifest.xml · ~60
테스트: T15.1 `assembleDebug`·`lint` 통과 / 수동: 에뮬레이터 런처 스크린샷(기본·테마 아이콘)
[변경 2026-12-05 · 원인: 사용자 요청 · spec-reviewer 예측: 없음] 신설, Mac 아이콘을 벡터로 다시 그림(사용자 답)
[변경 2026-12-07 · 원인: 요구 변경 · spec-reviewer 예측: 없음] 배경 색 `#3A6EA5` → `#2869D0`(사용자 답 2026-12-08, 12-07 의 `#E65100` 대체), 구현은 F16
- 확정: 정책 2026-12-05
- 상태: 완료 2026-12-05

## 변경 위험 (spec-reviewer 2026-12-01)
F4/F5 출력 높음 공유 [시작] × 중지 상태 모순 → 사용자 답: 공유 [시작]은 큐 재개(F4)
F1 가정 높음 Android 10+ 실행 파일 제약(W^X)·QuickJS 정적 빌드 실행 여부 → spike 로 실측(A1·A2)
F6 가정 높음 yt-dlp 배포물의 EJS 포함·런타임 이름 `quickjs`·모바일에서 QuickJS 처리 시간 → spike 로 실측(A3), 1개 영상 JS 처리가 30초를 넘으면 반환
F5 예외 중간 재시도 이어받기 범위 → 사용자 답: 다운로드 단계 실패만 부분 파일 유지(F5)
F10 예외 중간 알림 권한 거부 시 진행 알림 안 보임 → 사용자 답: 다운로드 계속, 앱 화면 안내(F10)
F10 가정 중간 Android 15 포그라운드 서비스 시간 한도 → 항목 실패·큐 중지로 명시(메인 결정)
F10 입력 중간 "큐가 빔" 모호 → 대기·진행 0개로 명시(메인 결정)
F2 예외 중간 최신 yt-dlp 가 번들 Python 보다 높은 버전 요구 → 새 앱 버전 필요 안내(메인 결정), spike 에서 번들 Python 버전 기록
F5 완료 기준 중간 라이브러리 종료가 ffmpeg·qjs 자식까지 끝내는지 → spike 로 실측
F6 출력 중간 MediaStore 파일명 정리 → 치환 문자 집합을 MediaStore 와 맞춤·폴더명도 같은 규칙(메인 결정)
F6 출력 중간 오디오 원본·FLAC 커버 내장 → 시도 후 안 되면 커버 없이 성공(메인 결정), A6 spike
F6 출력 중간 채널 루트 URL 의 최대 N 이 탭마다 적용될 가능성 → A4 실측
F13 출력 중간 ABI 별 versionCode·수동 실행·버전 표기 → F13 에 명시(메인 결정)
F8/F10 입력 낮음 실패 행·재생목록 완료 알림 탭 동작 → 명시(메인 결정)
F3/F4 예외 낮음 64KB 단위·잘린 URL → 64KiB 바이트, 걸친 토큰 버림(메인 결정)
F7 출력 낮음 단계 전환 조건 없음 → 줄 종류 기준으로 명시(메인 결정)

## 변경 위험 (spec-reviewer 2026-12-05)
F14 예시·완료 기준 높음 `rel` 은 폴더 값(끝 `/`)이라 가림 대상 불명 → 가림은 `file` 만, `rel` 그대로(메인 결정, 재검토 1회)
F14 출력 중간 D10 측정 이벤트 일부가 Debug 라 릴리스에서 사라짐 → Info 로 올림(메인 결정)
F14 출력 중간 tail 에 `[download]` 진행 줄 포함 여부 → 진행 줄 제외, 기존 notes 버퍼 사용(메인 결정)
F14 출력 중간 tail·detail 필드에 파일 이름 남음 → 가정 칸에 명시(사용자가 원문 그대로를 고름)
F14 출력 중간 가림이 디버그에도 적용되는지 → 빌드 무관 항상(메인 결정)
F7·F14 불변 중간 불변 줄 없음 → 추가
