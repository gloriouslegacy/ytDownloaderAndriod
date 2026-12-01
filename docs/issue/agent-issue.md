# 에이전트·게이트 이슈

- 2026-12-01 · gate-auditor · self_protect(.claude 쓰기) · ~24 · 오탐: `.claude/worktrees/agent-*` 안 implementer 작업이 `.claude` 쓰기로 판정 → 이번 세션부터 worktree 대신 메인 checkout 발주, 규칙 분리는 사용자 몫(제안)
- 2026-12-01 · gate-auditor · self_protect(스크래치패드 mkdir·unzip·curl -o 연쇄) · ~10 · 오탐 추정: 대상 경로 해석 실패 → 발주 Note 로 단일 호출·리터럴 경로
- 2026-12-01 · gate-auditor · self_protect(글롭·정규식 보수 판정, "게이트 스위치·설치기" 문구) · ~13 · 규칙 공백: 설치기 이름 없는 `*.xml`·awk·`$f` 조합 차단, 문구가 원인을 가림 → 문구 분리 제안
- 2026-12-01 · gate-auditor · readonly_agent · 2 · 오탐: reviewer `grep -E` `\|`·백틱 분해 실패 → reviewer 발주에 `grep -F -e` 분할
