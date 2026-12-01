# 발주 교훈
- worktree 가 `.claude/worktrees/` 아래라 셸 mkdir·mv·cp·여러 줄 `-m` 커밋이 게이트에 막힘(self_protect 오탐 ~24건) → 발주는 메인 checkout 에서, 병렬은 파일이 겹치지 않을 때만
- `pgrep -f qemu-system` 이 자기 셸을 잡아 에뮬레이터 사용 중으로 오탐 → `ps -eo comm | grep -x qemu-system-x86_64` 로 확인하라고 발주에 적기
- 에뮬레이터 AVD 하나를 여러 발주가 동시에 쓰면 서로 `adb emu kill` 함 → 에뮬레이터 발주는 한 번에 하나, 대기 규칙을 Note 에
- 서브 진행 로그 시각을 어림으로 적는 일이 반복 → 발주 진행 로그 줄에 "실제 `date +%H:%M`" 를 명시
- detekt TooManyFunctions(11) 때문에 엔진 클래스가 명령을 `post(QueueInput)`/`command()` 하나로 합침 → 공개 함수 추가 발주 전 클래스 함수 수 확인
- 병렬 발주의 리뷰 결함은 같은 파일을 고치는 진행 중 발주에 SendMessage 로 얹어 충돌 회피
- 게이트 오탐 회피: 테스트 결과는 `*.xml` 글롭+awk 합산 대신 gradle 요약 줄로, 스크래치 `mkdir`·`unzip`·`curl -o` 는 한 호출씩 리터럴 경로, `> log 2>&1; echo $?` 연쇄 피하기
- 기존 코드 파일은 Write 전체 재작성 금지(full_rewrite 게이트) → 발주에 "기존 파일은 Edit 로만"
- reviewer·읽기 전용 서브는 `grep -E` 의 `\|`·백틱이 분해 실패로 막힘 → `grep -F -e` 를 나눠 쓰거나 Grep 도구
