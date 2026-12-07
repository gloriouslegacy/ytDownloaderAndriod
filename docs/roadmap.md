# 로드맵 (2026-12-01)

진행(2026-12-01 20:45): 단계 0~5 완료 — v1.0.0 Release 게시(APK 2개 + 설치 매뉴얼 html, Actions 2회: 1회차 setup-android@v3 고장으로 실패 → 수정 후 태그 재지정 성공). 에뮬레이터 수동 점검·업데이트 덮어 설치(versionCode 12→22, 데이터 유지) 통과. 사용자 확인: 영상·음원 다운로드와 재생 동작(릴리스 뒤)

근거: docs/spec/android-app.md(F1~F13) · docs/design/baseline.md(0001) · docs/design/spike-runtime.md(0002). 단계 완료 기준은 묶인 F 의 완료 기준이다. 발주 1건 = 완료 기준 1개, 수정 파일 5개 이하.

## 단계 0 뼈대와 자동 검사 (`gradle/`·`core/`·`platform/`·`app/`)
- 범위: 3모듈 Gradle 구성, `libs.versions.toml`(Kotlin·AGP·Compose BOM 최신 안정판 고정, youtubedl-android 0.18.1), 매니페스트(minSdk 29·targetSdk 36·extractNativeLibs·abiFilters 2개·ABI split·versionCode 규칙), D11 검사(모듈 의존·internal·detekt ForbiddenImport·LongMethod·ktlint·Lint 번역 error·ko/en 키 집합 테스트 자리)
- 완료 기준: `./gradlew assembleDebug` 로 APK 2개(arm64-v8a·x86_64) · `./gradlew :core:test ktlintCheck detekt lint` 통과 · `:core` 에서 `java.io.File` import 시 detekt 실패 확인 (spike S0)

## 단계 1 실행 환경 spike (`platform/` androidTest) — 가정 A1~A7
- 범위: spike-runtime.md S1~S10 순서대로. 결과는 spike-runtime.md `## 결과 (spike 후 기록)` 절과 명세 가정 칸에 반영
- 완료 기준: S1~S5 통과(또는 대안 R1~R4 결정), S6~S10 결과 기록, A7(오디오 원본 MediaStore) 결과에 따른 사용자 결정 완료
- 막힘 조건: S2·S3 실패나 JS 처리 30초 초과 → 사용자와 스택 재검토(C2·C3)
- 필요한 사용자 환경: API 29 x86_64 에뮬레이터 이미지, arm64 실기기(USB 디버깅)

## 단계 2 core 규칙 (`core/rules`·`core/model`, 단계 1 과 병행 가능)
- 범위: F3(UrlIntake) · F4(ShareText) · F5(QueueMachine·FailureMapper) · F6(YtDlpArgs·FileNames·Placement) · F7(ProgressParser·LogBuffer) · F8(HistoryRules) · F9(SettingsRules) · F10(NotificationRules) · F12·F2(Versions)
- 완료 기준: 해당 T 전부 `./gradlew :core:test` PASS (T3.1~3.5, T4.1·4.3, T5.1~5.6 의 규칙 부분, T6.1~6.6, T7.1~7.5, T8.1, T9.1·9.4, T10.1·10.2, T12.1~12.2, T2.2)

## 단계 3 core 엔진 + platform 구현 (`core/engine`·`core/port`·`platform/`)
- 착수 전: architect 가 `design/download-pipeline.md`(F5·F6·F7 — 이미 있음 판정 시점·`-P temp:/home:`·이어받기·MediaStore 이동)를 spike 결과로 작성, 사용자 승인
- 범위: F1 · F2 · F5 · F6 · F8 · F9 · F12 의 엔진 흐름과 포트 실제 구현
- 완료 기준: 해당 F 완료 기준 중 JVM 가짜 포트로 확인 가능한 것 PASS(T1.1~1.4, T2.1~2.4, T5.1~5.6, T6.7, T8.2~8.4, T9.2·9.3, T10.3~10.6, T12.3) + `:platform:connectedDebugAndroidTest` 스모크(도구 준비·단일 영상 다운로드·MediaStore 저장·취소 후 잔존 0)

## 단계 4 app 화면·서비스 (`app/`)
- 범위: F3 · F4 · F5/F7 화면 · F8 · F9 · F10 서비스·알림 · F11 문구·테마 · F12 배너. 요소 `testTag` = prototype id
- 완료 기준: T11.1·Texts 매핑 누락 테스트 PASS, F3·F4·F8·F9·F10·F11·F12 완료 기준의 화면 부분을 에뮬레이터에서 확인, `./gradlew lint` 통과

## 단계 5 수동 점검과 릴리스 (`.github/`·레포)
- 범위: F13 워크플로·README 설치 안내, 수동 점검 목록(포맷 7종 실제 다운로드·공유 진입·앱 닫은 뒤 완료·알림·공용 폴더 노출·업데이트 설치)
- 완료 기준: F13 완료 기준. GitHub Actions 는 이 단계에서 최종 1~2회만 실행(C5)

## 단계 6 로그 정책·앱 아이콘 (2026-12-05, 패치 릴리스 후보)
- 범위: F7 변경([지우기]·항목 머리줄) · F14 로그 정책(릴리스 Info 이상·`file` 가림·실패 tail 50줄) · F15 적응형 앱 아이콘
- 완료 기준: T7.6·T7.7·T14.1~T14.4·T15.1 PASS, 에뮬레이터 런처 아이콘 스크린샷 확인
- 상태: 완료(2026-12-05) — v1.0.1 Release 게시(versionCode 2 → ABI 21·22, 같은 keystore, Actions 1회 성공)

## 단계 7 배너 대비·APK 직접 내려받기 (2026-12-05, v1.0.2)
- 범위: 배너 버튼 색 대비 버그 수정(LocalContentColor) · F12 변경(기기 ABI 에 맞는 APK 를 브라우저로 직접 내려받기, 앱 안 설치 없음)
- 완료 기준: T12.4 PASS, 배너 라이트·다크 스크린샷 확인
- 상태: 완료(2026-12-05) — v1.0.2 태그(versionCode 3)

## 단계 8 화면 재설계 (2026-12-07, docs/spec/ui-redesign.md)
- 범위: F16 테마·제목줄·아이콘(먼저) → F17 메인 화면 → F18 공유 시트 · F19 기록 · F20 설정(F16 뒤 병행)
- 완료 기준: F16~F20 완료 기준, 에뮬레이터 밝게·어둡게 360dp 확인
- 상태: 완료 2026-12-08 (v1.1.0)
