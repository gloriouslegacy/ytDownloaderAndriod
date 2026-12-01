# 세션 메모 (갱신 2026-12-01 · 커밋 d500c8b 기준)
## 끝낸 것 (최근)
- 단계 0 뼈대·자동 검사(ktlint·detekt·lint·ko/en 키) · 단계 1 spike S1~S10·P0(가정 8가지) · 단계 2 core 규칙 전부 · 단계 3 core 엔진(서비스·DownloadJob·QueueEngine·NotifyDriver·Engine·AppUpdateCheck)·platform(FileWorkDir·TextStore·Logger·MediaStoreSaver·Runner+Reaper·LibraryTools·JavaHttp·PlatformPorts) — 각 리뷰·보안 리뷰 후 재발주 반영. core 테스트 227·platform 29 PASS
- 공식 yt-dlp 2026.11.23 APK 동봉(SHA-256 공식 SUMS 일치, APK 안 res/raw 확인), webm 오디오 → mka(A7 사용자 결정), 재생목록 업로더=소유자 1폴더(U2)
## 열린 것
- P6 전 과정 스모크(에뮬레이터) 진행 중/결과 확인 필요 → docs/design/download-pipeline.md '결과 (P6 스모크)'
- F12 AppUpdateCheck 를 Engine 에 연결 안 함(Engine 함수 수 상한 — 기록 조작 묶기 등 필요)
- QueueEngine.kt 383줄·QueueEngineTest 390줄 → 분할 필요(예산 350)
- 후속: MediaSaver.exists 가 uri 반환(이미 있음 항목 [열기]), WorkDir 파일 1개 삭제 포트(긴 재생목록 공간), staged 파일 정리 포트, history load 예외 시 백업
- arm64 실기기·API 29 에뮬레이터 미확인(사용자 환경 필요)
## 다음에
- P6 결과 반영 → 단계 4 app 화면·서비스(F3·F4·F5/F7·F8·F9·F10·F11·F12 배너) 발주 시작
