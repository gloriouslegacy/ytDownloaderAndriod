# 세션 메모 (갱신 2026-12-01 · 커밋 630982e 기준, 태그 v1.0.0)
## 끝낸 것
- 단계 0~5 완료, v1.0.0 Release 게시(https://github.com/gloriouslegacy/ytDownloaderAndriod/releases/tag/v1.0.0): APK 2개(keystore SHA-256 2490ad13…bfdc7) + install-guide.html
- 에뮬레이터 E1~E8·수동 점검 전부 통과, 업데이트 덮어 설치(12→22) 데이터 유지 확인. 사용자 확인: 영상·음원 다운로드와 재생 동작
- keystore 는 레포 밖 `~/.android-release/`(credentials.txt), GitHub secrets 4개. 라이선스 GPL-3.0
## 열린 것
- 문제 보고 오면 패치 릴리스(versionCode 2 이상)
- 낮음 후속: 메뉴·다이얼로그 testTag 가 uiautomator 에 안 보임(별도 창), VM 단위 테스트(core testFixtures), staged 정리 포트, WorkDir 파일 1개 삭제, history load 백업, 실패 사유 대체 원문 길이 상한
- `.claude/worktrees/agent-*` 옛 worktree 46개 남음(정리하려면 사용자 승인)
## 다음에
- 다음 릴리스: app/build.gradle.kts 의 versionCode(기본값) +1·versionName 올림 → `v*` 태그. versionCode 명령줄 주입은 ABI 규칙에 덮여 안 먹음
