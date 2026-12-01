# .github/
역할: 릴리스 워크플로(F13)가 바뀔 때 수정된다
공개 진입점: `workflows/release.yml` — `v*` 태그 푸시 또는 수동 실행
의존: 들어오는 것 GitHub Actions · 나가는 것 `./gradlew` 빌드, 레포 secrets(릴리스 keystore·비밀번호), `docs/guide/install.html`(설치 매뉴얼 원본)
| 파일 | 역할 |
|---|---|
| workflows/release.yml | ABI 별 서명 APK 2개 + 설치 매뉴얼 html(`__VERSION__` 치환) → 태그면 GitHub Release, 수동이면 아티팩트만 |
규칙: 워크플로는 구현이 끝난 뒤 최종 1~2회만 실행한다(C5, 개발 중 CI·PR 검사 워크플로 추가 금지). keystore·비밀번호는 secrets 에만, 로그에 찍지 않는다. 태그와 versionName 이 다르면 실패
ADR: docs/design/baseline.md (D14), docs/spec/android-app.md F13
