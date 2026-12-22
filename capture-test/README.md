# 캡처 테스트

예약한 시간에 화면을 켜고 → 앱을 열고 → 버튼을 누르고 → 스크롤하며 캡처해
`Pictures/<폴더>`에 저장하는 것이 실제 태블릿에서 되는지 확인하는 앱입니다.
Nautilus와는 별개의 프로젝트이고, 안드로이드 11 이상에서 동작합니다.

## 빌드

```
cd capture-test
gradle assembleDebug testDebugUnitTest
```

## 구조

| 파일 | 하는 일 |
|---|---|
| `MainActivity.kt` | 설정, 예약, 실행 기록 화면 |
| `Alarm.kt` | 예약과 알람 수신 |
| `WakeActivity.kt` | 화면을 켜고 밀어서 잠금을 푸는 빈 화면 |
| `CaptureService.kt` | 접근성 서비스. 클릭, 스크롤, 캡처, 저장 |
| `Stitcher.kt` | 겹치는 부분을 찾아 이어 붙일 위치 계산 |

## 한계

- PIN·패턴 잠금은 풀지 못합니다.
- 캡처를 막은 앱은 검게 나옵니다.
- 예약은 한 번만 실행되고, 재부팅하면 사라집니다.
