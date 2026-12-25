# Nautilus

습관 기록 전용 앱(안드로이드 + 웹). 다른 앱과 코드도 데이터도 나누지 않습니다.

## 기록은 어디에 있나

처음 로그인하면 앱이 내 Google 드라이브에 **`Nautilus` 스프레드시트**를 만들고, 그 뒤로 거기에만 읽고 씁니다.
폰과 웹에서 같은 Google 계정으로 로그인하면 같은 시트를 봅니다.

| 탭 | 열 | 비고 |
|---|---|---|
| `습관` | 이름 | 줄 차례가 곧 화면 차례 |
| `기록` | 날짜, 습관, 상태 | `V` = 한 것, `X` = 안 한 것, 비어 있으면 빈칸 |
| `일기` | 날짜, 내용 | 날짜마다 하나, 내용은 여러 줄 가능 |

- 권한은 `drive.file` 하나입니다. **앱이 직접 만든 파일만** 볼 수 있고 드라이브의 다른 파일은 보이지 않습니다.
- 시트에서 직접 고쳐도 됩니다. 파일 이름이나 폴더는 바꿔도 되지만, 탭 이름과 열 차례는 그대로 두세요.
- 시트를 휴지통에 넣으면 다음에 열 때 빈 시트를 새로 만듭니다.

## 코드

| 위치 | 하는 일 |
|---|---|
| `app/src/main/java/com/nautilus/sheet` | 시트 찾기·만들기·읽고 쓰기 (안드로이드) |
| `app/src/main/java/com/nautilus/habit` | 격자·일기 화면과 동작, 저녁 8시 3분 알림 |
| `web/sheet-store.js` | 시트 찾기·만들기·읽고 쓰기 (웹) |
| `web/habit.js` | 격자·일기 화면 (웹) |

`HabitSheet.kt`와 `sheet-store.js`는 같은 시트를 쓰므로, 시트 모양을 바꿀 때는 둘을 같이 고쳐야 합니다.

테스트:

```
gradle testDebugUnitTest
node --test tests/web/*.test.mjs
```

## 처음 한 번 설정

[Google Cloud Console](https://console.cloud.google.com)에서 합니다.
안드로이드와 웹 클라이언트는 **같은 프로젝트**에 있어야 합니다. 프로젝트가 다르면 서로 만든 시트를 보지 못합니다.

1. API 및 서비스 → 라이브러리에서 **Google Drive API**와 **Google Sheets API**를 사용 설정
2. 사용자 인증 정보 → OAuth 클라이언트 ID 만들기 → **Android**
   - 패키지 이름: `com.nautilus`
   - SHA-1: `DF:76:1B:99:2A:BB:C9:CE:79:61:72:71:99:47:8F:83:62:BA:59:39`
3. 사용자 인증 정보 → OAuth 클라이언트 ID 만들기 → **웹 애플리케이션**
   - 승인된 JavaScript 원본: `https://yuchoi-bb.github.io`
   - 만들어진 클라이언트 ID를 웹 첫 화면에 넣습니다.

## 새 버전 내보내기

`release.txt`를 고쳐서 `main`에 올리면 APK가 빌드되고 릴리즈가 만들어집니다.
