# 세션 메모 (갱신 2026-12-01 · 커밋 022916b 기준)
## 끝낸 것
- 단계 3 잔여·단계 4 전부 구현·리뷰(0004 app-plan.md 확정, 발주 목록 그대로). 높음 결함 3건(staged 해시 바인딩·FGS 종료 경합·로그 복사 크기) 재발주로 해소
- 에뮬레이터 E1~E8 통과, 단계 5 수동 점검(포맷 7종·구조화 재생목록·[열기]·알림 3종·알림 끔·권한 거부·최근 앱 제거·전체 중지 잔존 0·이어받기) 통과. 빈 실패 사유 결함 → 022916b 수정
- F13: release.yml(v* 태그·versionName 1.0.0 검사·apksigner·설치 매뉴얼 html 첨부), keystore `~/.android-release/`(레포 밖, credentials.txt), GitHub secrets 4개 등록. 라이선스 GPL-3.0(youtubedl-android GPL), README 설치 안내, docs/guide/install.html
## 열린 것
- v1.0.0 태그 푸시는 사용자 확인 대기(아직 main push 안 함). Actions 는 최종 1~2회만(C5)
- 업데이트 설치 점검: 워크플로 APK 설치 후 versionCode 올린 로컬 서명 빌드 덮어 설치(0004 Q3), arm64 실기기는 릴리스 뒤 사용자
- 낮음 후속: 메뉴·다이얼로그 testTag 가 uiautomator 에 안 보임(별도 창), VM 단위 테스트(core testFixtures), staged 정리 포트, WorkDir 파일 1개 삭제, history load 백업
## 다음에
- 사용자 승인 → `git push origin main` → `git tag v1.0.0 && git push origin v1.0.0` → Actions 결과·Release 자산 4개 확인 → 업데이트 설치 점검
