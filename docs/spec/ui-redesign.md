# 화면 재설계 기능명세 (F16~F20)

요구사항: docs/requirements/android-app.md(S3·S4·S5·S7·S9·S11, C8). 작성 2026-12-07 (메인). 디자인 기준 docs/design/ui.md, 목업 승인 2026-12-07 [사용자 답]. F 번호는 docs/spec/android-app.md(F1~F15)에서 이어진다.
공통 불변: 엔진·규칙(core)·저장 형식·알림·공유 진입·F1~F14 의 동작과 예외 문구. 아래에 적은 것만 바뀐다. 화면 동작이 F3·F4·F5·F7·F8·F9·F15 설명과 다르면 이 파일이 앞선다. 목업과 다르면 이 파일이 앞선다.
공통 시트: 추가·로그·공유·포맷 시트는 처음부터 전부 펼쳐진다(반만 펼침 없음). 내용이 길면 시트 안에서 스크롤하고 맨 아래 버튼은 늘 보인다. 키보드가 떠도 입력 중인 칸과 맨 아래 버튼이 보인다. 예외(2026-12-08): 추가 시트는 쓸 높이가 240dp 보다 낮으면(가로 + 키보드) 제목 줄·본문·버튼이 함께 스크롤하고 URL 칸은 한 줄이며 입력 중인 칸이 보인다. 매니페스트 `windowSoftInputMode=adjustResize`.
공통 testTag: 기존 prototype/{main,share-sheet,history,settings}.html 의 id 유지(`history-url` 만 제외). 새 id 는 이 파일의 이름이 기준이고 목업 이름은 쓰지 않는다. 시트·메뉴 창 안에도 `testTagsAsResourceId` 를 켠다.
공통 포맷 칩: 항상 한 행(사용자 요청 2026-12-08). 360dp·글자 1.0 ko/en 에서 스크롤 없이 다 보이고, 글자를 키웠거나 더 좁으면 가로 스크롤(고른 칩은 보임).
공통 문구: 새 문구는 ko/en 을 함께 넣는다. 표의 en 값이 확정 문구다.

| 키 | ko | en |
|---|---|---|
| queue_clear_done (값 변경) | 끝난 항목 지우기 | Clear finished |
| queue_summary (값 변경) | %1$d개 대기, %2$d개 진행, %3$d개 실패 | %1$d waiting, %2$d running, %3$d failed |
| queue_failed | 실패 | Failed |
| queue_empty_title | 큐가 비어 있어요 | Queue is empty |
| queue_empty_body | 링크를 추가하거나 다른 앱에서 공유해 주세요 | Add a link or share one from another app |
| main_add_link | 링크 추가 | Add link |
| common_more | 더보기 | More options |
| common_close | 닫기 | Close |
| common_expand / common_collapse | 펼치기 / 접기 | Expand / Collapse |
| opt_sum_subs_off / opt_sum_subs_on | 자막 끔 / 자막 %1$s | No subtitles / Subtitles %1$s |
| opt_sum_max_n | 재생목록 %1$d개까지 | Up to %1$d per playlist |
| queue_playlist | 재생목록 | Playlist |
| opt_structured_desc | 업로더와 재생목록별 폴더에 저장해요 | Saves into uploader and playlist folders |
| opt_max_n_desc | 앞에서부터 이 개수만 받아요 | Downloads only this many from the start |
| opt_single_desc | 영상 링크에 붙은 재생목록은 받지 않아요 | Ignores the playlist attached to a video link |

## F16 공통 테마·제목줄·아이콘
조건: C8, 사용자 요청(2026-12-07)
입력: 기기 다크 모드, Android 버전.
출력: 시스템 ActionBar 없음(앱 제목 한 줄만). 상태바는 앱 배경색, 내비게이션 바는 하단 탭 색(탭이 없는 화면은 배경색)으로 이어지고 아이콘 색이 밝게·어둡게에 맞는다(3버튼 모드의 시스템 반투명 막은 허용). Android 12+ 는 dynamic color, Android 10~11 은 ui.md 색 표이고, 표에 없는 역할도 Material 기본 보라가 남지 않게 채운다: secondary·tertiary 와 그 container 는 primary·primaryContainer 값, background 는 surface 값, surfaceContainer 계열 5단계는 표의 surface~surfaceContainer 사이 또는 조금 더 진한 무채색, errorContainer / 글자는 밝게 `#FFDAD6`/`#410002`·어둡게 `#93000A`/`#FFDAD6`, surfaceTint 는 primary, on 색은 짝이 되는 값, surfaceVariant·inverse 계열은 무채색(inversePrimary 는 반대 테마의 primary). 런처 아이콘 배경 `#2869D0`(전경·흑백 레이어 그대로). 화면 아이콘은 모두 Material Symbols Outlined 벡터 drawable 24dp(글자 기호 0개).
예시: 밝은 테마로 실행 → 검은 제목줄 없이 "ytDownloader" 한 번만 보임. / 예외: 어두운 테마로 시작 → 첫 화면이 뜨기 전 흰 창이 번쩍이지 않음(`values-night` 창 테마).
예외: 공유 시트(ShareActivity)의 반투명 창은 그대로 둔다. 화면 잘림(노치)·제스처 바·키보드 영역이 내용을 가리지 않는다.
상태 변화: 없음.
화면: prototype/main-a.html·history-a.html·settings-a.html 의 상단 바, `nav-queue`·`nav-history`·`btn-settings`
완료 기준: 에뮬레이터 API 36 밝게·어둡게 스크린샷에서 제목이 한 번만 보이고 상태바 글자가 읽힌다. Android 10~11 색 값이 ui.md 표와 같다(단위 테스트). 런처 아이콘이 파랑이다.
인터페이스: res `values/themes.xml`·`values-night/themes.xml`(`Theme.YtDownloader`) · app `ui/common/AppTopBar`(제목·뒤로·오른쪽 동작 칸, 화면마다 자기 상단 바를 그림) · `ui/common/FormatPicker`(F17·F18 공용) · `ui/common/ExpandableReason`(F17·F19 공용)
배치: app AndroidManifest.xml·MainActivity·ui/Nav·ui/common/*·ui/theme/Theme·res, 세 화면에 AppTopBar 끼우기까지 · ~350 (테스트 ~40)
테스트: T16.1 폴백 색 표 일치 + 위에 적은 나머지 역할에 Material 기본 보라 값이 없음 / T16.2 ko/en 키 집합 일치(기존 T11.1) / T16.3 `assembleDebug`·`lint` 통과
- 확정: 정책 2026-12-07
- 상태: 완료

## F17 메인 화면(큐)
조건: S3, S5, S7, 사용자 요청(2026-12-07)
입력: FAB [링크 추가], 추가 시트의 URL 칸·[붙여넣기] 아이콘·포맷·옵션·[큐에 추가], 상단 더보기 메뉴 [끝난 항목 지우기]·[로그], [전체 중지]/[재개], 행 버튼.
출력:
- 목록 순서: 받는 중(1개, 크게) → 대기 → 실패·건너뜀 → "완료" 제목 아래 완료·이미 있음. 묶음 안은 큐 순서 그대로. 실행 순서는 바뀌지 않는다.
- 받는 중: 제목 2줄, 큰 퍼센트, 진행 바, 속도, 남은 시간, 단계, 포맷, 재생목록이면 `2/5`, [건너뛰기].
- 요약 줄: 항목이 1개 이상이거나 중지 상태일 때. 오른쪽은 중지 상태면 항상 [재개](큐가 비어도), 아니고 대기·진행이 있으면 [전체 중지], 둘 다 아니면 버튼 없음.
- 추가 시트: URL 칸(4줄), 영상/음원 전환 + 칩, 옵션 요약 한 줄(누르면 펼침), 맨 아래 고정된 전체 폭 [큐에 추가]. 요약은 저장된 설정값으로 만들고(입력 중인 틀린 값은 쓰지 않음) 자막, 재생목록 개수 순이며 켜진 썸네일·구조화 폴더·단일 영상만 이름을 쉼표로 덧붙인다(단일 영상만이 켜져도 재생목록 개수는 보임).
- 추가 뒤 스낵바는 넣지 않는다(목업과 다름, 목록에 바로 보임).
- 로그 시트: 로그 줄, [복사]·[지우기](둘 다 줄이 있을 때만 활성). 배너(F1·F10·F12)는 요약 줄 위.
예시: 링크 2줄을 붙여넣고 [큐에 추가] → 시트가 닫히고 목록에 2개. / 예외: "hello" 한 줄 섞임 → 유효한 줄은 추가되고 시트는 열린 채 "hello"와 F3 경고가 남음.
예외: 경고가 하나라도 있으면 시트를 닫지 않는다. 추가 시트에는 그 시트의 [큐에 추가] 경고만 보이고, 시트를 닫으면 경고를 지운다. 기록 [다시 큐에]의 경고는 같은 F3 문구의 토스트로 보인다. 도구 준비 전·준비 중·교체 중·실패면 [큐에 추가] 비활성이고, 준비 전·준비 중·교체 중엔 버튼 위에 "도구를 준비하는 중이에요", 준비 실패면 F1 배너와 같은 사유. 시트를 그냥 닫으면 입력한 글은 남는다(메인 Activity 가 살아 있는 동안). 영상/음원 전환은 그쪽에서 마지막으로 선택돼 있던 포맷(전환 직전 값을 기억, 화면이 떠 있는 동안)을 고르고, 없으면 mp3·최고화질(F9 저장). 이미 고른 쪽을 누르면 변화 없음. 목록 맨 위를 보고 있으면 항목이 끝나거나 배너가 생겨도 맨 위를 유지한다. 진행 값이 없으면 퍼센트 없이 불확정 바. 실패 사유는 최대 2줄, 넘치면 펼침 아이콘(누르는 영역 48dp)으로 전체. 실패 행은 "실패" 글자와 아이콘을 함께. [끝난 항목 지우기]는 완료·이미 있음·실패·건너뜀이 하나도 없으면 비활성(동작은 기존 clearDone). 큐가 비면 빈 화면 문구(중지 상태면 요약 줄도). FAB 은 목록 맨 위에서만 펼쳐지고 내리면 아이콘만, 끝까지 내리면 마지막 행이 FAB 위로 올라온다.
상태 변화: F3·F5·F7·F9 와 같음.
화면: prototype/main-a.html(요소 id 는 main.html 과 같음) + 새 id `btn-add-link`·`add-sheet`·`btn-more`·`menu-log`·`queue-empty`·`row-progress-percent`·`options-summary`·`format-kind-video`·`format-kind-audio`·`btn-sheet-close`. 로그 시트는 기존 `log-panel`. `btn-clear-done` 은 메뉴 안.
완료 기준: T17.1~T17.4 PASS, 에뮬레이터에서 추가·경고·중지 상태 재개·로그 열기가 위대로 되고, 키보드를 띄운 채 URL 칸과 [큐에 추가]가 보이며, 맨 위를 볼 때 항목이 끝나도 맨 위가 유지되고, 360dp 폭 밝게·어둡게에서 잘림이 없다.
인터페이스: app `MainUiState`(묶음 목록·요약 줄·지우기 가능 여부) · `MainMessage.Added`(경고 없이 추가됨 → 시트 닫기) · core 변경 없음
배치: app ui/main/MainScreen·MainUiState·MainViewModel·QueueList·QueueRow·RunningItem(새)·AddSheet(InputSection 대체)·LogSheet(LogPanel 대체) · ~750 (테스트 ~150)
테스트: T17.1 묶음 순서(묶음 안 큐 순서) / T17.2 요약 줄·[재개]·[전체 중지] 표시 조건(빈 큐 + 중지 포함) / T17.3 경고 없을 때만 Added / T17.4 옵션 요약·영상/음원 전환 포맷
- 확정: 정책 2026-12-07
- 상태: 완료

## F18 공유 시트
조건: S4, 사용자 요청(2026-12-07)
입력: F4 와 같음.
출력: 제목 "URL N개를 찾았어요", 그 아래 작은 앱 이름, URL 최대 3개(한 줄씩, 넘치면 …) + "외 N개", F17 과 같은 영상/음원 전환 + 칩, 맨 아래 [취소]와 넓은 [시작].
예시: URL 5개 공유 → 3개 + "외 2개". / 예외: 도구 준비 중 → 버튼 위 "도구를 준비하는 중이에요", [시작] 비활성.
예외: F4 와 같음. 전환해도 F9 기본 포맷은 바뀌지 않는다.
상태 변화: F4 와 같음.
화면: prototype/share-sheet-a.html (요소 id 는 share-sheet.html 과 같음)
완료 기준: F4 완료 기준과 T4.2 가 그대로 PASS 하고, 에뮬레이터에서 제목, 앱 이름, URL, 전환·칩, 버튼 순서로 나오고 [시작]이 처음부터 보인다. 새 id `share-format-kind-video`·`share-format-kind-audio`.
인터페이스: app `ShareSheet` · `ui/common/FormatPicker`
배치: app share/ShareSheet · ~130
테스트: T18.1 기존 ShareUiTest PASS
- 확정: 정책 2026-12-07
- 상태: 완료

## F19 기록 화면
조건: S9, 사용자 답(2026-12-07: URL 줄 빼기)
입력: F8 과 같음. [전체 삭제]는 상단 더보기 메뉴로 옮긴다(확인창 그대로).
출력: 카드 없이 구분선 행. 제목(2줄), 결과·포맷·시각, 성공이면 저장 위치(2줄), 실패면 아이콘 + "실패"와 사유. URL 줄은 보이지 않는다(저장은 계속, [다시 큐에] 그대로). 제목을 모르면 지금처럼 제목 자리에 URL.
예시: 성공 3줄 행. / 예외: 긴 영어 원문 사유 → 2줄 + 펼침 아이콘, 누르면 전체.
예외: 실패 행을 탭해도 파일을 열지 않는다(F8). 사유가 넘칠 때만 펼침. 파일이 없으면 "파일을 찾을 수 없음"을 저장 위치 위에. 기록이 없으면 아이콘과 "기록이 없어요", 더보기 버튼 숨김.
상태 변화: F8 과 같음(`history.json` 형식 불변).
화면: prototype/history-a.html 에서 `history-url` 을 뺀 것. 새 id `btn-history-more`
완료 기준: 기존 HistoryUiTest PASS, 에뮬레이터에서 긴 사유 실패 행이 전체 폭 2줄로 보이고 펼쳐지며 [전체 삭제] 확인창이 뜬다. 큐에 있는 URL 을 [다시 큐에] 하면 F3 중복 문구 토스트가 나오고 추가 시트엔 경고가 없다. 재생목록 행은 결과 줄에 "재생목록"(queue_playlist).
인터페이스: app `HistoryScreen`·`HistoryRow` · `ui/common/ExpandableReason`
배치: app ui/history/HistoryScreen·HistoryRow·HistoryViewModel·HistoryUiState · ~280
테스트: T19.1 기존 HistoryUiTest PASS / T19.2 testTag 목록에서 `history-url` 제외
- 확정: 정책 2026-12-07
- 상태: 완료

## F20 설정 화면
조건: S11, 사용자 요청(2026-12-07)
입력: F9 와 같음. 기본 포맷은 행을 누르면 시트에서 고른다.
출력: 다운로드 기본값, 알림, 도구, 앱 정보 네 구역(카드 없음). 구조화 폴더·최대 N개·단일 영상만에 위 표의 설명 한 줄. 자막 언어는 자막 바로 아래 들여쓰기, 자막이 꺼져도 고칠 수 있다. 업데이트·다시 준비·내려받기 버튼은 모두 테두리 버튼. 기본 포맷 행의 값은 "최고화질"처럼 포맷 이름만. 새 id `set-format-sheet`.
예시: 기본 포맷 행 → 시트에서 mp3 → 시트 닫히고 값이 mp3. / 예외: 최대 N 0 → 입력칸 아래 F9 문구.
예외: F1·F2·F9·F10·F12 와 같음.
상태 변화: F9 와 같음(`settings.json` 형식 불변).
화면: prototype/settings-a.html (요소 id 는 settings.html 과 같음)
완료 기준: 기존 SettingsUiTest PASS, 에뮬레이터에서 모든 값 변경·오류 문구·포맷 시트가 동작하고, 키보드를 띄운 채 입력 중인 칸이 보이며, 360dp 폭에서 잘림이 없다.
인터페이스: app `SettingsScreen`·`ToolsSection`·`AppInfoSection`
배치: app ui/settings/SettingsScreen·DefaultsSection(새, SettingsScreen 에서 분리)·ToolsSection·AppInfoSection · ~450
테스트: T20.1 기존 SettingsUiTest PASS
- 확정: 정책 2026-12-07
- 상태: 완료

## 변경 위험 (spec-reviewer 2026-12-07)
F17·F19 예외 높음 [다시 큐에] 경고가 닫힌 시트에 숨음 → 토스트로(메인 결정)
F17·F18 출력 높음 시트가 반만 펼쳐져 맨 아래 버튼이 안 보임 → 처음부터 전부 펼침(메인 결정)
F17 출력 높음 목록 key 추적으로 화면이 따라 내려감 → 맨 위 유지, 에뮬레이터 확인(메인 결정)
F16 출력 높음 색 표 밖 역할에 기본 보라가 남음 → 나머지 역할 값 명시, T16.1(메인 결정)
F16 완료 기준 중간 API 29~30 이미지가 없어 Android 10~11 의 색·키보드는 화면으로 확인 못 함 → 단위 테스트와 adjustResize, 사용자에게 보고
F17 예외 중간 영상/음원 전환이 화질을 잊음 → 목업처럼 마지막에 고른 포맷 기억(메인 결정)
