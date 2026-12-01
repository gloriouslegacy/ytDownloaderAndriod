# docs/

루트에는 `mem.md`·`map.md`(자동 생성, 수정 금지)·`structure.md`·`roadmap.md`·`CLAUDE.md` 만 둔다. 나머지는 하위 폴더로.

| 폴더 | 내용 |
|---|---|
| `requirements/` | 요구사항(S·Q·C·V 번호) |
| `spec/` | 기능명세(F·T 번호), 끝에 변경 위험 절 |
| `design/` | 설계 결정(ADR 양식, 번호 0001~) |
| `guide/` | 사용자용 안내(`install.html` — 릴리스 워크플로가 `__VERSION__` 을 치환해 Release 에 첨부) |
| `changelog/` | 일자별 변경 내역 |
| `issue/` | 발주 대장(훅 작성)·agent-issue·lessons(메인 전용) |
| `archive/` | 날짜 붙은 스냅샷 |

규칙: `.md` 500줄 이하. 결정이 바뀌면 이전 내용을 고치지 않고 새 절·새 ADR 을 쓰고 이전 것을 "대체됨"으로 표시. 명세 F 의 입력·출력·예외·완료 기준·화면을 구현 시작 뒤 바꾸면 F 끝에 `[변경 YYYY-MM-DD · 원인 · spec-reviewer 예측]` 한 줄. `guide/install.html` 은 외부 리소스 없는 단일 파일, APK 파일명은 `ytDownloader___VERSION___<abi>.apk` 자리표시로 쓴다.
