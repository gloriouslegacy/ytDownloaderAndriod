# 세션 메모 (갱신 2026-12-08 00:50 · 최신 태그 v1.0.2)
## 하는 중 — 화면 재설계 F16~F20 → v1.1.0 릴리스(사용자 승인 2026-12-08 "문제 없으면 릴리스까지", 한도로 멈추면 리셋 뒤 계속 · 주간 한도 리셋 04:00)
- 명세 `docs/spec/ui-redesign.md` · 방향 `docs/design/ui.md` · 로드맵 단계 8. 구현 끝, 전체 gradle PASS(app 51·platform 41·core 260), 전부 미커밋
- 끝남: 시트 빠른 넘기기, 포맷 칩 한 행, 파랑 `#2869D0`, 아이콘 화살표 축소, 가로 키보드, `app/CLAUDE.md`·lessons·명세 예외 줄
## 남은 순서
1. 마지막 검토 finalRev(reviewer) 결과 확인. 결과가 없으면 다시 발주. `만듦`·`드러냄` 높음·중간은 implementer 로 고치고 전체 gradle 다시
2. `docs/spec/ui-redesign.md` F16~F20 상태 5줄과 로드맵 단계 8 상태를 완료로
3. `app/build.gradle.kts` versionCode 4 · versionName 1.1.0 → 커밋·푸시(main, `.claude/settings.json`·`.orca` 제외) → 태그 `v1.1.0` → Actions 1회
4. 서명·APK 2개·html 확인 → `gh release edit v1.1.0 --notes-file` 로 "바뀐 점 (1.0.2 → 1.1.0)"을 설치 안내 앞에 추가(v1.0.2 노트 형식) → 예약 작업 9f7bede9 삭제(CronDelete)
## 열린 것
- 확인 못 함: Android 10~11 화면(API 29 이미지 없음, 색은 단위 테스트), 높이 360dp 폰의 가로 키보드, 흑백 테마 아이콘
- 도구 교체 중 [다시 큐에] 거부 때 안내 없음. 큐 수천 개면 로그 갱신마다 행 전체 계산
- 실기기 확인은 사용자 몫: 덮어 설치, 아이콘, dynamic color, v1.0.2 에서 [APK 내려받기]가 v1.1.0 을 받는지
- 이전 낮음: UpdateAssetTest 우회 케이스, lint ObsoleteSdkInt, VM 테스트 testFixtures, staged 정리 포트, history load 백업, `.bak` 정리, setup-java@v4 deprecated
- `.claude/worktrees/agent-*` 옛 worktree 46개(정리하려면 사용자 승인), `.claude/settings.json` 미추적(커밋하지 않음)
