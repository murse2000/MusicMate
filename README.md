# YoutubeMusicMate for Android

Android 10 이상, ARM64 및 x86-64 기기에서 사용할 수 있습니다. React 기반 [Liquid Glass UI](https://github.com/bilalgursen/liquid-glass)의 카드, 버튼, 하단 탭과 WebGL 효과가 앱에 포함되어 있습니다. WebGL을 사용할 수 없는 기기에서는 같은 화면의 CSS 스타일이 표시됩니다.

16 KB 메모리 페이지 기기에서는 포함된 FFmpeg 라이브러리의 호환성 문제로 MP3 변환이 실패할 수 있습니다. [상위 프로젝트 이슈](https://github.com/yausername/youtubedl-android/issues/365)

1. **다운로드** 탭의 **영상 링크**에 주소를 입력하거나, YouTube 또는 YouTube Music의 **공유** 메뉴에서 **YoutubeMusicMate**를 선택합니다.
2. **영상 정보 조회**를 누른 후 곡명·가수·앨범을 확인하거나 편집합니다.
3. **MP3로 저장**을 누릅니다. 기본 위치는 `Download/YoutubeMusicMate`이며, **저장 폴더**에서 변경할 수 있습니다.
4. **저장 완료** 카드의 재생 버튼을 누르거나 **재생목록** 탭에서 곡을 선택하면 **홈**에서 재생됩니다.

**홈**에서는 커버가 화면 상단을 채우고 재생 컨트롤 배경으로 이어집니다. 곡명, 가수와 앨범을 확인하고 재생 위치, 음량, 셔플과 반복을 조작할 수 있습니다. 시간 정보가 있는 곡을 재생하면 커버 위에 현재 가사 한 줄이 자동으로 표시됩니다. 단어 시각이 포함된 LRC는 그 줄 안에서 단어도 차례로 강조합니다.

가사는 MP3의 일반 가사와 LRCLIB의 시간 가사를 사용합니다. 시간 정보가 없는 곡은 **가사**를 눌러 일반 가사를 읽거나 **LRC**를 눌러 시간 가사 파일을 가져올 수 있습니다.

**재생목록**에서는 전체 곡과 즐겨찾기를 검색하고 가수·앨범별로 찾아볼 수 있습니다. **스마트** 목록은 가사 없는 곡, 현재 음질·음량 설정과 다른 곡, 최근 7일 추가, 한 번도 안 들은 곡, 10회 이상 재생한 곡을 자동으로 모아 보여 주며 목록에서 바로 재생할 수 있습니다. **다중 선택**으로 여러 곡을 고른 뒤 즐겨찾기 추가·해제, 플레이리스트 추가, 가수·앨범 태그 일괄 수정, 다시 변환, 삭제를 할 수 있습니다. 곡 메뉴에서는 **다음에 재생**으로 대기열에 끼워 넣거나 태그·커버를 바꿀 수 있습니다. **새 플레이리스트**에서 곡을 고르고 순서를 정합니다. **MP3 추가**로 기기의 다른 MP3도 등록할 수 있습니다. 백업 가져오기 전에는 추가·갱신·중복 규모를 미리 보여 주고 가져오기 직전 자동 백업을 만듭니다. M3U/M3U8 파일을 재생목록으로 가져오거나 전체 곡·플레이리스트를 M3U로 내보낼 수 있습니다. 재생목록에서 곡을 제거해도 파일은 저장 위치에 남습니다.

음원은 기기에서 고음질 VBR MP3로 변환합니다. ID3v2.3 태그에는 곡 정보, 가져올 수 있는 영상 표지, 일치하는 LRCLIB 일반 가사가 들어갑니다. 가사가 없어도 MP3는 저장됩니다. 지원 범위는 개별 영상입니다. 영상 접근은 YouTube의 응답과 네트워크에 따라 달라질 수 있습니다. Android가 앱을 종료하면 진행 중인 작업도 종료됩니다.

**설정** 탭에서는 차량 화면 배경색과 배경 효과, **취침 타이머**(10·20·30·60분 사용자 지정 1~240분, 이 곡이 끝나면 정지, 마지막 15초 볼륨 페이드아웃), 다운로드 음질·음량 정규화·**Wi-Fi에서만 다운로드**, **이퀄라이저**(플랫·저음 강조·보컬·록), 기존 곡 일괄 변환, **저장공간 관리**(전체 용량, 추정 음질별 분포, 용량 큰 곡, 고비트레이트 곡 128 kbps 일괄 변환), 자동 백업, **WebDAV 클라우드 백업**, **앨범아트 일괄 보완**, **저장 폴더 이전**, 라이브러리 정리, 월별 청취 리포트와 **연말 결산 공유 카드**를 사용할 수 있습니다. **다운로드** 탭에서는 대기열을 일시정지/재개하고 대기 항목 순서를 바꾸거나 실패한 항목을 다시 시도할 수 있습니다. **홈**에서는 대기열을 플레이리스트로 저장하거나 A-B 구간 반복·가사 오프셋을 조절할 수 있고, 홈 화면 위젯과 빠른 설정 타일에서 재생을 제어할 수 있습니다.

## Android Auto 플레이어

휴대전화를 Android Auto에 연결하고 차량 화면의 앱 목록에서 **YoutubeMusicMate**를 선택합니다. 저장한 곡은 **전체 곡**, **즐겨찾기**, **플레이리스트**에서 재생할 수 있습니다. **둘러보기**에서는 최근 추가한 곡을 최대 50개까지 보고, 최근 재생·자주 듣는 곡, 스마트 목록(가사 없는 곡, 음질·음량 설정이 다른 곡, 최근 7일 추가, 한 번도 안 들은 곡, 10회 이상 재생), 가수별·앨범별로 찾아볼 수 있습니다. 차량 재생 화면의 하트 버튼으로 현재 곡을 즐겨찾기에 추가하거나 해제하면 휴대전화에도 반영됩니다. 차량 화면 구성에 따라 하트 버튼은 더보기 메뉴에 표시될 수 있습니다.

Android Auto의 Google 어시스턴트/Gemini 음성 명령은 별도 API 키 없이 표준 미디어 음성 검색 경로로 연결됩니다. 곡·가수·앨범을 찾거나 “퇴근길 플레이리스트 틀어 줘”처럼 이름을 말해 저장된 플레이리스트를 재생할 수 있고, “최근 재생 틀어줘”, “자주 듣는 곡 틀어줘”, “즐겨찾기 틀어줘”, “최근 추가한 곡 틀어줘”, “가사 없는 곡 틀어줘”, “10회 이상 재생 틀어줘”, “전체 곡 틀어줘” 같은 모음 명령도 지원합니다. “셔플해서 틀어줘”, “랜덤으로 재생해줘”, “아무거나 틀어줘”는 전체 곡을 섞어 재생하고, “계속 재생해줘”는 마지막 대기열과 위치를 이어서 재생합니다. 현재 곡에 대한 좋아요(평점) 요청은 즐겨찾기 추가·해제로 반영됩니다. 임의의 대화형 질문은 지원하지 않습니다. 플레이리스트 이름과 곡 정보는 띄어쓰기 차이를 허용합니다. 앱이 차량에 정사각형 표지를 전달하며 차량 화면의 크기와 배치는 Android Auto가 결정합니다. 싱크 가사, MP3 내려받기와 재생목록 편집은 휴대전화 앱에서 이용할 수 있습니다.

APK로 직접 설치한 앱이 차량 화면에 표시되지 않으면, 휴대전화의 Android Auto 개발자 설정에서 **알 수 없는 소스**를 허용해야 할 수 있습니다. [Android Auto 테스트 앱 표시 안내](https://developer.android.com/training/cars/testing#allow-unknown-sources)

0.1.0에서 사용하던 기본 다운로드 폴더의 MP3는 업데이트 후 재생목록에 들어옵니다. 0.1.0에서 별도로 선택한 폴더에 저장한 MP3는 **MP3 추가**로 등록할 수 있습니다.

## 자동 업데이트

앱을 실행하면 이 저장소의 최신 GitHub 릴리스를 자동으로 확인합니다. 새 버전이 있으면 변경 내역을 보여 주고 APK를 자동으로 내려받아 설치 화면을 실행합니다. 설치 자체는 Android 정책상 시스템 설치 확인 화면에서 직접 눌러야 합니다. 처음 한 번은 설정에서 이 앱의 설치 허용을 켜야 할 수 있습니다. **나중에**를 누르면 그 버전은 다시 알리지 않습니다.

## 갤럭시 워치 (Wear OS) 연동

`wear` 모듈은 Galaxy Watch4 이상(Wear OS 3+)용 리모컨 앱입니다. 워치에서 재생/일시정지, 이전·다음 곡, 셔플·반복, 즐겨찾기, 차플리 저장, 음량 조절, 곡 검색·재생, 대기열 확인, 취침 타이머(10/20/30/60분·이 곡 끝나면·끄기), 빠른 재생(전체 곡·최근 재생·자주 듣는 곡·즐겨찾기·셔플 전체), 플레이리스트 실행을 제어할 수 있습니다. 폰 앱이 Wear Data Layer로 재생 상태를 워치에 공유하고, 워치 명령을 `WearCommandService`가 받아 재생을 제어합니다. Wear OS 타일에서 현재 곡과 이전/재생·일시정지/다음 버튼을 제공하며, 워치 앱을 실행하면 GitHub의 워치용 새 버전을 확인해 업데이트 버튼을 표시합니다.

- 폰에는 최신 릴리스의 `YoutubeMusicMate-Android-v*.apk`, 워치에는 별도 사전 릴리스(`watch-v*` 태그)의 `MusicMate-Watch-WearOS-v*.apk`를 각각 설치합니다. (같은 패키지명 `com.murse2000.youtubemusicmate`, 워치는 폰과 다른 기기)
- 워치 개발자 옵션에서 ADB 디버깅(Wi-Fi)을 켜고 `adb connect <워치 IP>:<포트>` 후 `adb install MusicMate-Watch-WearOS-v*.apk`로 설치합니다. 설치 후 워치 앱 목록에서 **MusicMate**를 실행하세요. 워치 앱의 업데이트 버튼을 쓰려면 워치에서 이 앱의 알 수 없는 앱 설치를 허용해야 합니다.
- 폰 앱 서비스가 꺼져 있으면 빠른 재생·타일 명령이 폰의 MusicMate를 원격으로 실행하거나 폰 앱을 열어 연결합니다.

## 개발 빌드

JDK 17, Android SDK Platform 36, Node.js 22.12 이상과 npm이 필요합니다. `ANDROID_HOME`을 설정하거나 `local.properties`에 `sdk.dir`을 지정하세요.

Windows PowerShell에서 이 디렉터리에서 실행합니다.

```powershell
npm.cmd --prefix ui ci
.\gradlew.bat :app:assembleDebug :wear:assembleDebug
```

macOS 또는 Linux에서는 같은 디렉터리에서 다음 명령을 실행합니다.

```sh
npm --prefix ui ci
sh ./gradlew :app:assembleDebug :wear:assembleDebug
```

폰 결과는 `app/build/outputs/apk/debug/app-debug.apk`, 워치 결과는 `wear/build/outputs/apk/debug/wear-debug.apk`입니다. Gradle이 UI를 빌드한 후 해시가 고정된 공식 yt-dlp 릴리스를 패키징합니다. Android Studio에서는 npm 의존성을 설치한 후 이 디렉터리를 프로젝트로 열 수 있습니다.

## 사용한 구성 요소

- Liquid Glass UI의 [MIT 라이선스](ui/src/vendor/liquid-glass/LICENSE)와 복사한 공식 컴포넌트는 `ui/src/vendor/liquid-glass/`에 있습니다.
- [youtubedl-android](https://github.com/yausername/youtubedl-android)로 Python, QuickJS와 FFmpeg를 포함합니다.
- [yt-dlp](https://github.com/yt-dlp/yt-dlp/releases/tag/2026.12.06)와 [LRCLIB](https://lrclib.net/docs)를 사용합니다.
- [AndroidX Media3](https://developer.android.com/media/media3/session/serve-content) 재생 서비스를 휴대전화와 Android Auto가 함께 사용합니다.
- `ui/src/record.png`는 내장 ImageGen으로 만든 배경입니다.

<details>
<summary>배경 이미지 생성 프롬프트</summary>

> Portrait 2:3 abstract background artwork for a Korean YouTube-to-MP3 Android app with translucent Liquid Glass interface. Premium dark audiophile editorial photograph, a single real translucent peach pink and coral colored vinyl record close-up, with polished concentric vinyl grooves and soft bright pink specular crescent across the upper-middle right, subtle raspberry and dark plum with near-black lighting. The disc is large (60 percent image width) and centered slightly right at y=27%, partly cropped at right edge, with the center label a muted dark plum without lettering. Fade naturally into almost solid black-plum (#120e18) by the lower 48% of the image; the lower background carries text and needs no objects or highlights. Uppermost area also dark for legible app title. Create depth and visible texture for a translucent overlay to refract. No people. No letters, logos, words, controls, buttons, device frames, or UI. Crisp physical texture, soft subtle grain, sophisticated restrained color.

</details>
