# 세션 메모 (갱신 2026-12-05 · 태그 v1.0.2)
## 끝낸 것
- v1.0.0(12-01) → v1.0.1(12-05: 로그 [지우기]·머리줄, F14 로그 정책, F15 적응형 아이콘) → v1.0.2(12-05: 배너 버튼 대비 수정, F12 APK 직접 내려받기)
- v1.0.2 Release: https://github.com/gloriouslegacy/ytDownloaderAndriod/releases/tag/v1.0.2 · 서명 SHA-256 2490ad13…bfdc7 동일 · arm64 versionCode 31 · latest API asset URL 이 `UpdateAsset.DOWNLOAD_PREFIX` 와 일치 확인 · 노트에 바뀐 점 추가
- 진행 방식 `docs/guides/run-policy.md`(전부 보고하고 계속, compact 조용히)
## 열린 것
- 실기기 확인은 사용자 몫: v1.0.2 덮어 설치, 배너 버튼 대비(사용자 기기 dynamic color 팔레트), 아이콘. APK 내려받기 버튼은 v1.0.3 이 나와야 실제로 보임
- 낮음: UpdateAssetTest 에 `ytDownloaderAndriodX`·대소문자 우회 케이스 없음, lint ObsoleteSdkInt(mipmap-anydpi-v26), prototype 에 `btn-log-clear`·APK 문구 없음, LogRedactTest `.hidden`, MainViewModelTest 가 core 로그 이름 `logs.clear` 에 묶임, 워크플로 setup-java@v4 deprecated
- 이전 낮음: 메뉴·다이얼로그 testTag uiautomator 미노출, VM 단위 테스트 testFixtures, staged 정리 포트, WorkDir 파일 1개 삭제, history load 백업, 실패 사유 대체 원문 길이 상한, `.bak` 정리 없음
- `.claude/worktrees/agent-*` 옛 worktree 46개(정리하려면 사용자 승인), `.claude/settings.json` 미추적
## 다음에
- 다음 릴리스: app/build.gradle.kts versionCode +1·versionName → `v*` 태그. 워크플로 노트는 설치 안내만이라 바뀐 점은 `gh release edit --notes-file` 로 덧붙임
