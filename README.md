# Sound Chat

소리로 주고받는 텍스트 메시지.

**dev._.yoon / 데브윤**

Sound Chat은 스피커와 마이크를 이용하여 텍스트 메시지를
음향 신호로 전송하고 수신하는 Android 앱입니다.

인터넷, Wi-Fi, 블루투스, 별도의 서버 연결 없이
두 기기 사이에서 메시지를 주고받을 수 있습니다.

## 1. 앱 정보

| 항목 | 내용 |
|---|---|
| 앱 이름 | Sound Chat |
| 개발자 | dev._.yoon / 데브윤 |
| 패키지 | com.suin.soundchat |
| 버전 | 1.0.1 |
| versionCode | 2 |
| 최소 Android 버전 | Android 8.0 (API 26) |
| 대상 SDK | API 34 |
| 컴파일 SDK | API 34 |
| 개발 언어 | Kotlin |
| UI | Jetpack Compose / Material 3 |
| 최대 메시지 길이 | Unicode 코드 포인트 60개 |
| 네트워크 연결 | 불필요 |
| 사용 권한 | RECORD_AUDIO |

## 2. 사용 방법

### 받는 기기

1. Sound Chat을 실행합니다.
2. 상단의 '받기' 탭을 선택합니다.
3. '수신 대기 시작' 버튼을 누릅니다.
4. 최초 실행 시 마이크 권한을 허용합니다.
5. 보내는 기기에서 재생하는 소리를 기다립니다.

### 보내는 기기

1. Sound Chat을 실행합니다.
2. 상단의 '보내기' 탭을 선택합니다.
3. 전송할 메시지를 입력합니다.
4. 가청 Chime 또는 고주파 모드를 선택합니다.
5. 받는 기기와 30cm 이내의 거리를 유지합니다.
6. '소리로 전송' 버튼을 누릅니다.
7. 전송 진행률이 100%가 될 때까지 기다립니다.

### 수신 메시지 확인

수신에 성공하면 받는 기기의 메시지 목록에 새로운
메시지 버블이 표시됩니다.

각 메시지 버블에는 다음 정보가 표시됩니다.

- 수신 시각
- 전송 모드
- 수신한 메시지 내용
- 복사 버튼

'복사' 버튼을 누르면 메시지가 클립보드에 복사됩니다.

'대화 지우기' 버튼을 누르면 현재 수신한 메시지 목록이
모두 삭제됩니다.

수신을 종료하려면 '수신 중지' 버튼을 누릅니다.

## 3. 전송 모드

### 가청 Chime

사람의 귀에 들리는 주파수 대역을 사용합니다.

일반적인 스마트폰 스피커와 마이크에서 비교적 안정적으로
동작하므로 기본 전송 모드로 권장합니다.

### 고주파

17.6~19.4kHz의 고주파 신호를 사용합니다.

가청 Chime보다 귀에 덜 들릴 수 있지만, 기기의 스피커와
마이크 특성에 따라 수신 성능이 달라질 수 있습니다.

고주파 모드에서 수신이 어렵다면 두 기기를 가까이 배치하거나
가청 Chime 모드로 변경해 주세요.

수신 측에서는 두 전송 모드를 자동으로 탐색합니다.

## 4. 모뎀 규격

Sound Chat은 16-MFSK(Multiple Frequency Shift Keying)
방식의 음향 모뎀을 사용합니다.

16개의 서로 다른 주파수를 이용하여 하나의 심볼에
4비트의 데이터를 표현합니다.

### 주파수 및 심볼 규격

| 항목 | 가청 Chime | 고주파 |
|---|---|---|
| 모드 키 | audible | high |
| 모드 ID | 1 | 2 |
| 변조 방식 | 16-MFSK | 16-MFSK |
| 실제 톤 주파수 | 1250~3950 Hz | 17600~19400 Hz |
| 주파수 간격 | 180 Hz | 120 Hz |
| 심볼 길이 | 26 ms | 32 ms |
| 심볼당 비트 | 4 bit | 4 bit |
| 톤 개수 | 16개 | 16개 |
| 기본 샘플레이트 | 48000 Hz | 48000 Hz |
| PCM 형식 | Float32 Mono | Float32 Mono |

각 심볼의 주파수는 다음 식으로 결정됩니다.

- 가청 Chime: f(i) = 1250 + 180 × i
- 고주파: f(i) = 17600 + 120 × i

i의 범위는 0~15입니다.

### 프레임 구조

| 구성 요소 | 크기 |
|---|---|
| 프리앰블 | 16심볼 |
| 모드 ID | 1바이트 |
| UTF-8 데이터 길이 | 1바이트 |
| UTF-8 메시지 | 1~240바이트 |
| CRC-16 | 2바이트 |

프리앰블 심볼은 다음 순서로 구성됩니다.

```text
1, 14, 1, 14, 1, 14, 1, 14,
4, 11, 2, 13, 7, 3, 12, 8
```

프리앰블 이후의 각 바이트는 상위 4비트와 하위 4비트
순서로 두 개의 심볼로 변환됩니다.

```text
[PREAMBLE: 16 symbols]
[MODE ID: 2 symbols]
[LENGTH: 2 symbols]
[UTF-8 PAYLOAD: 2 × N symbols]
[CRC-16: 4 symbols]
```

N은 UTF-8 메시지의 바이트 수입니다.

전체 심볼 개수는 다음과 같습니다.

```text
24 + 2 × N
```

### 오류 검출

CRC-16/CCITT-FALSE를 사용합니다.

| 항목 | 값 |
|---|---|
| Polynomial | 0x1021 |
| Initial value | 0xFFFF |
| RefIn | false |
| RefOut | false |
| XorOut | 0x0000 |
| 바이트 순서 | Big Endian |
| 검증 문자열 | 123456789 |
| 검증 결과 | 0x29B1 |

CRC 계산 범위는 모드 ID, 데이터 길이, UTF-8 메시지입니다.

수신한 프레임의 CRC가 일치하지 않으면 메시지를 표시하지
않고 체크섬 오류를 안내합니다.

### 메시지 길이

메시지는 최대 60개의 Unicode 코드 포인트를 지원합니다.

UTF-8 인코딩 결과는 최대 240바이트입니다.

- 영문 ASCII 문자: 일반적으로 1바이트
- 한글 완성형 문자: 일반적으로 3바이트
- 일부 이모지: 4바이트

복합 이모지는 여러 Unicode 코드 포인트로 구성될 수
있습니다.

### 예상 전송 시간

48kHz 샘플레이트 기준입니다.

| 메시지 | UTF-8 크기 | 가청 Chime | 고주파 |
|---|---:|---:|---:|
| 영문 ASCII 60자 | 60 B | 3.744초 | 4.608초 |
| 한글 완성형 60자 | 180 B | 9.984초 | 12.288초 |
| 최대 240바이트 | 240 B | 13.104초 | 16.128초 |

전송 시간에는 프리앰블, 헤더, 메시지 데이터 및 CRC가
모두 포함됩니다.

실제 재생 시작 지연 및 수신 처리 시간은 포함하지 않습니다.

## 5. 웹앱 호환성

웹 버전 Sound Chat:

https://sound-chat.pages.dev

Android 앱은 웹앱의 모뎀 구현과 동일한 프레임 구조,
주파수, 심볼 길이, UTF-8 인코딩 및 CRC 규격을 사용합니다.

따라서 다음과 같은 조합으로 음향 메시지를 주고받을 수
있도록 설계되었습니다.

- Android 앱 → Android 앱
- Android 앱 → 웹앱
- 웹앱 → Android 앱
- 웹앱 → 웹앱

웹앱을 처음 불러올 때는 인터넷 연결이 필요할 수 있지만,
음향 메시지 자체는 서버를 경유하지 않습니다.

실제 기기 간 호환성은 스피커, 마이크, 브라우저의 오디오
처리 및 주변 환경에 따라 달라질 수 있습니다.

## 6. 프라이버시

Sound Chat Android 앱은 모든 메시지를 기기 내부에서
처리합니다.

- INTERNET 권한을 선언하지 않습니다.
- RECORD_AUDIO 권한만 사용합니다.
- 메시지를 외부 서버로 전송하지 않습니다.
- 사용자 계정이나 회원가입이 필요하지 않습니다.
- 광고 및 분석 SDK를 사용하지 않습니다.
- 마이크 입력을 파일로 저장하지 않습니다.
- 수신 메시지를 데이터베이스나 파일에 저장하지 않습니다.
- 송수신 데이터와 대화 목록은 로컬 메모리에서만 관리합니다.
- 앱 프로세스가 종료되면 메모리의 대화 내용은 사라집니다.

사용자가 직접 복사한 메시지는 Android 시스템 클립보드에
남을 수 있습니다.

## 7. 개발 환경

| 항목 | 버전 |
|---|---|
| JDK | 17 |
| Gradle | 8.7 |
| Android Gradle Plugin | 8.5.2 |
| Kotlin | 1.9.24 |
| Compose Compiler | 1.5.14 |
| Compose BOM | 2024.06.00 |
| Android SDK | 34 |
| Coroutines | 1.8.1 |
| JUnit | 4.13.2 |

Android Studio에서 프로젝트 루트 폴더를 열고 Gradle
동기화를 진행합니다.

Android SDK Platform 34가 설치되어 있어야 합니다.

## 8. 빌드 및 테스트

### Gradle Wrapper 준비

이 프로젝트에는 Gradle Wrapper 실행 파일과 바이너리가
포함되어 있지 않습니다.

Gradle 8.7이 설치된 환경에서 다음 명령으로 Wrapper를
생성할 수 있습니다.

```bash
gradle wrapper --gradle-version 8.7
```

필요한 경우 프로젝트 루트의 local.properties 파일에
Android SDK 경로를 설정합니다.

### Linux / macOS

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

### Windows

```bat
gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

### Gradle 직접 실행

Wrapper를 생성하지 않고 설치된 Gradle을 사용할 수도
있습니다.

```bash
gradle :app:testDebugUnitTest :app:assembleDebug
```

### APK 출력 경로

```text
app/build/outputs/apk/debug/app-debug.apk
```

### APK 설치

USB 디버깅이 활성화된 Android 기기를 연결한 뒤 실행합니다.

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### 단위 테스트만 실행

```bash
./gradlew :app:testDebugUnitTest
```

### 테스트 결과 보고서

```text
app/build/reports/tests/testDebugUnitTest/index.html
```

### 테스트 범위

ModemTest:

- CRC-16 표준 검증 벡터
- 프레임 구조
- 영문 메시지 라운드트립
- 한글 메시지 라운드트립
- 이모지 혼합 메시지 라운드트립
- 고주파 모드 라운드트립
- 선행 무음 처리
- 메시지 길이 제한
- CRC 오류 검출
- 잘못된 UTF-8 검출
- 잘못된 헤더 및 길이 검출
- 가우시안 노이즈 환경에서의 복조
- 순수 노이즈에서의 동기화 실패 처리
- 불완전한 프레임 처리
- 모드 규격 및 전송 시간
- 샘플레이트 제한
- 바이트의 심볼 변환

AudioAnalyzerTest:

- 48kHz에서 1250Hz 주파수 검출
- 48kHz에서 17600Hz 주파수 검출
- 44.1kHz에서 3000Hz 주파수 검출
- 무음 및 미세 신호 처리
- 짧은 샘플의 제로 패딩
- 빈 샘플 처리
- 최근 샘플 선택
- offset 및 size 범위 처리
- 입력 진폭에 따른 신호 레벨 변화

단위 테스트는 합성 PCM 데이터를 이용합니다.

실제 스피커와 마이크를 통한 음향 전송은 별도의 실기기
테스트가 필요합니다.

현재 제공된 소스의 Gradle 빌드 및 JUnit 테스트는
이 응답 환경에서 실제로 실행하지 않았습니다.

## 9. 프로젝트 구조

```text
sound-chat-android/
├── .gitignore
├── README.md
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
└── app/
    ├── build.gradle.kts
    ├── proguard-rules.pro
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── java/com/suin/soundchat/
        │   │   ├── MainActivity.kt
        │   │   ├── modem/
        │   │   │   └── Modem.kt
        │   │   ├── audio/
        │   │   │   ├── AudioAnalyzer.kt
        │   │   │   ├── TonePlayer.kt
        │   │   │   └── ToneReceiver.kt
        │   │   ├── core/
        │   │   │   └── SoundChatController.kt
        │   │   └── ui/
        │   │       ├── Theme.kt
        │   │       ├── Waveform.kt
        │   │       └── SoundChatScreen.kt
        │   └── res/
        │       ├── drawable/
        │       │   └── ic_launcher.xml
        │       └── values/
        │           ├── colors.xml
        │           ├── strings.xml
        │           └── themes.xml
        └── test/
            └── java/com/suin/soundchat/
                ├── modem/
                │   └── ModemTest.kt
                └── audio/
                    └── AudioAnalyzerTest.kt
```

### 주요 파일 역할

| 파일 | 역할 |
|---|---|
| MainActivity.kt | Activity 및 앱 생명주기 관리 |
| Modem.kt | 프레임 인코딩, 변조, 복조, CRC 검증 |
| AudioAnalyzer.kt | FFT 기반 주파수 및 신호 레벨 분석 |
| TonePlayer.kt | AudioTrack 기반 PCM 재생 |
| ToneReceiver.kt | AudioRecord 기반 PCM 수집 및 복조 |
| SoundChatController.kt | 송수신 제어 및 UI 상태 관리 |
| Theme.kt | 다크 테마 및 색상 토큰 |
| Waveform.kt | 송수신 오실로스코프 파형 |
| SoundChatScreen.kt | 보내기 및 받기 화면 |
| ModemTest.kt | 모뎀 단위 테스트 |
| AudioAnalyzerTest.kt | 오디오 분석 단위 테스트 |

## 10. 한계 및 주의사항

### 음향 전송 환경

실제 스피커에서 마이크로 전달되는 음향 신호는 다음과 같은
요인에 의해 왜곡되거나 손실될 수 있습니다.

- 기기별 스피커 및 마이크의 주파수 응답
- 두 기기 사이의 거리와 방향
- 주변 소음 및 다른 음향 신호
- 실내 반향 및 울림
- 자동 이득 조절(AGC)
- 소음 제거 및 오디오 후처리
- 출력 음량 및 입력 감도

수신이 실패하면 조용한 환경에서 두 기기를 가까이 배치한
뒤 다시 전송해 주세요.

### 고주파 모드

고주파 모드는 모든 기기에서 안정적으로 동작하는 것을
보장하지 않습니다.

48kHz와 44.1kHz 샘플레이트에서는 두 모드를 모두
처리할 수 있지만, 실제 오디오 하드웨어가 해당 주파수
대역을 충분히 지원해야 합니다.

고주파 모드는 가까운 거리에서 먼저 시도하고,
실패할 경우 가청 Chime 모드를 사용해 주세요.

### 보안

음향 신호는 암호화되지 않습니다.

CRC-16은 데이터 전송 오류를 검출하기 위한 기능이며,
암호화나 송신자 인증 기능이 아닙니다.

주변의 다른 기기에서도 동일한 규격으로 메시지를 수신할
수 있으므로 비밀번호, 인증번호, 개인정보 등 민감한
정보의 전송에는 사용하지 않는 것을 권장합니다.

### 전송 확인

Sound Chat은 단방향 음향 메시지 전송 방식입니다.

보내는 기기의 전송 완료 표시는 PCM 재생이 끝났음을
의미하며, 상대 기기의 수신 성공을 보장하지 않습니다.

수신 성공 여부는 받는 기기의 메시지 목록에서 확인해 주세요.

---

**Sound Chat · v1.0.1**

소리로 주고받는 텍스트 메시지.

**dev._.yoon / 데브윤**
