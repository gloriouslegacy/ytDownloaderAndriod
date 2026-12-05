# 세션 메모 (갱신 2026-12-05 · 태그 v1.0.1)
## 끝낸 것
- v1.0.0 Release(2026-12-01), 사용자 동작 확인
- 단계 6(2026-12-05): F7 로그 [지우기]·항목 머리줄, F14 로그 정책(릴리스 Info 이상·`file` 가림·실패 tail 50줄·D10 측정 Info), F15 적응형 아이콘 — 리뷰 통과, 전체 테스트·lint·빌드 통과
- v1.0.1 Release 게시(https://github.com/gloriouslegacy/ytDownloaderAndriod/releases/tag/v1.0.1): APK 2개 + install-guide, 서명 SHA-256 2490ad13…bfdc7(v1.0.0 과 같음), arm64 versionCode 21, 릴리스 노트에 바뀐 점 추가
- 진행 방식 `docs/guides/run-policy.md`(전부 보고하고 계속, compact 조용히)
## 열린 것
- 실기기에서 v1.0.1 덮어 설치·아이콘·[지우기] 확인은 사용자 몫(에뮬레이터 아이콘만 확인)
- 낮음: lint ObsoleteSdkInt(mipmap-anydpi-v26), prototype/main.html 에 `btn-log-clear` 없음, LogRedactTest `.hidden` 케이스, app MainViewModelTest 가 core 로그 이름 `logs.clear` 에 묶임, 워크플로 setup-java@v4 deprecated 경고(v5 로)
- 이전 낮음: 메뉴·다이얼로그 testTag uiautomator 미노출, VM 단위 테스트 testFixtures, staged 정리 포트, WorkDir 파일 1개 삭제, history load 백업, 실패 사유 대체 원문 길이 상한, `.bak` 정리 없음
- `.claude/worktrees/agent-*` 옛 worktree 46개(정리하려면 사용자 승인), `.claude/settings.json` 미추적
## 다음에
- 다음 릴리스: app/build.gradle.kts versionCode +1·versionName → `v*` 태그. 워크플로 노트는 설치 안내만이라 바뀐 점은 `gh release edit --notes-file` 로 덧붙임
