# 세션 메모 (갱신 2026-12-01 · 커밋 c4a87ee 기준)
## 끝낸 것 (최근)
- 단계 0~2 완료, 단계 3 core 엔진·platform 구현 완료 — 각 리뷰·보안 리뷰 후 재발주 반영. core 테스트 227·platform JVM 29 PASS
- P6 전 과정 스모크 통과(emu36, 37초): 준비→mp4 다운로드→Movies/ytDownloader 저장→기록→작업 폴더 비움→재추가 시 이미 있음, AUDIO 는 opus 로 Music/ytDownloader 저장 (download-pipeline.md '결과 (P6 스모크)')
- 공식 yt-dlp 2026.11.23 APK 동봉(SUMS 일치), webm 오디오 → mka(A7), 재생목록 업로더=소유자 1폴더(U2)
## 열린 것
- yt-dlp 자동 업데이트가 첫 항목 실행 중이면 교체 거절(Denied) → 매 시작마다 3MB 재다운로드. 메인 결정안: 검증된 staged 를 보관했다가 큐가 비면(Drained) 교체
- F12 AppUpdateCheck Engine 미연결(Engine 함수 수 상한), QueueEngine.kt 383줄 분할 필요, ProcessReaper 3초 고정 대기 개선 발주 진행 중(reapfast)
- 후속 포트: MediaSaver.exists 의 uri 반환(이미 있음 항목 [열기]), WorkDir 파일 1개 삭제, staged 정리, history load 예외 시 백업
- arm64 실기기·API 29 미확인
## 다음에
- 위 열린 것 정리 → 단계 4 app 화면·서비스 발주
