# ytDownloader (Android)

YouTube 등 yt-dlp 가 지원하는 사이트의 영상·오디오를 휴대폰에 내려받는 Android 앱이에요. 앱 안에서 URL 을 넣거나 다른 앱의 공유 메뉴로 보내면 큐에 담아 순서대로 내려받고, 결과는 공용 폴더 `ytDownloader` 에 저장돼요. [ytDownloader (Mac)](https://github.com/gloriouslegacy/ytDownloaderMac) 의 Android 판이에요.

- Android 10(API 29) 이상
- 엔진: [youtubedl-android](https://github.com/JunkFood02/youtubedl-android)(yt-dlp·ffmpeg·QuickJS 포함)

## 설치

Google Play 에는 없고, [Releases](https://github.com/gloriouslegacy/ytDownloaderAndriod/releases) 에서 APK 를 직접 받아 설치해요. 처음이라면 Releases 에 함께 올라가는 `ytDownloader_<버전>_install-guide.html`(단계별 설치 매뉴얼, 원본 `docs/guide/install.html`)을 내려받아 열어 보세요.

### 1. 기기에 맞는 APK 고르기

| 파일 | 대상 |
|---|---|
| `ytDownloader_<버전>_arm64-v8a.apk` | 대부분의 휴대폰·태블릿 |
| `ytDownloader_<버전>_x86_64.apk` | x86_64 에뮬레이터, 일부 크롬북·PC |

모르겠으면 arm64-v8a 를 먼저 설치해 보세요. 기기와 맞지 않으면 "앱이 설치되지 않았어요" 같은 오류가 나요. CPU 종류(ABI)는 기기 정보 앱이나 설정 > 휴대전화 정보에서 확인할 수 있어요.

### 2. 출처를 알 수 없는 앱 설치 허용

처음 설치할 때 APK 를 연 앱(브라우저·파일 앱)에 설치 권한을 허용해 주세요.
설정 > 애플리케이션 > (브라우저 또는 파일 앱) > **출처를 알 수 없는 앱 설치** 를 켜요. 기기마다 메뉴 이름이 조금 달라요. 설치가 끝나면 다시 꺼도 돼요.

### 3. 업데이트

새 버전도 Releases 에서 받아, 지금 설치된 것과 **같은 ABI** 의 APK 를 그 위에 설치하면 돼요. 설정·기록은 유지돼요. 앱을 지우고 다시 설치하면 데이터가 지워지니 주의해 주세요.

## Install (English)

Download the APK matching your device from Releases (`arm64-v8a` for most phones, `x86_64` for emulators), allow "Install unknown apps" for the browser or file manager you open it with, and install. To update, install the newer APK of the same ABI over the existing app; your data is kept.

## 빌드

JDK 17 과 Android SDK 가 필요해요.

```sh
./gradlew assembleDebug     # 디버그 APK 2개(ABI 별)
./gradlew assembleRelease   # 서명 환경 변수가 없으면 무서명 release APK
```

서명된 release APK 는 환경 변수 `RELEASE_KEYSTORE_PATH`·`RELEASE_KEYSTORE_PASSWORD`·`RELEASE_KEY_ALIAS`·`RELEASE_KEY_PASSWORD` 를 모두 주고 `assembleRelease` 하면 나와요. GitHub 에서는 `v*` 태그를 푸시하면 `.github/workflows/release.yml` 이 서명 APK 2개를 Release 에 올려요.

## 라이선스

이 저장소와 배포 APK 는 [GNU General Public License v3.0](LICENSE)(GPL-3.0) 을 따라요. 앱에 함께 들어가는 youtubedl-android 가 GPL-3.0 이어서 전체를 같은 조건으로 배포해요. yt-dlp·Python·ffmpeg·QuickJS 등 외부 구성요소는 각자의 라이선스도 함께 따라요.
