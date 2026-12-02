# Nautilus

습관 기록 전용 앱(안드로이드 + 웹).

[Tosker](https://github.com/yuchoi-bb/Tosker)의 습관 기록 부분만 떼어 낸 것이고,
**코드도 데이터도 Tosker와 그대로 공유합니다.**

## 코드를 어떻게 공유하나

습관 기록 코드의 원본은 **Tosker의 `shared/`** 한 곳뿐입니다.
이 저장소의 `shared/`는 그것을 그대로 가져온 것이고,
빌드와 배포 직전에 매번 다시 가져오므로 두 앱이 서로 다른 코드로 만들어지지 않습니다.

| 파일 | 하는 일 |
|---|---|
| `shared/android/com/tosker/habit/Habit.kt` | 모델과 표시값 |
| `shared/android/com/tosker/habit/HabitStore.kt` | 기기에 남기는 것 |
| `shared/android/com/tosker/habit/HabitController.kt` | 격자·일기 동작 전부 |
| `shared/android/com/tosker/habit/HabitGridDialog.kt` | 격자 화면 |
| `shared/android/com/tosker/habit/HabitReminder.kt` | 저녁 8시 3분 알림 |
| `shared/web/tasks-api.js` | Google Tasks REST |
| `shared/web/habit.js` | 웹 격자·일기 |
| `shared/web/habit.css` | 웹 격자 스타일 |

Nautilus에만 있는 것은 로그인·목록 선택 같은 껍데기뿐입니다(`app/src/main/java/com/nautilus`, `web/app.js`).

## 데이터를 어떻게 공유하나

기록은 전부 **Google Tasks 목록**에 들어갑니다. Tosker에서 쓰던 목록(예: `HP`)을
Nautilus에서도 고르면 같은 기록을 보고 씁니다. 따로 옮길 것이 없습니다.

- 한 것(V) = 완료 + 그 날짜
- 안 한 것(X) = 미완료 + 메모에 `[tosker:skip]`
- 빈칸 = 기록 없음

## 처음 한 번 설정

### 안드로이드

APK는 Tosker와 **같은 debug keystore**로 서명됩니다.

```
SHA-1: DF:76:1B:99:2A:BB:C9:CE:79:61:72:71:99:47:8F:83:62:BA:59:39
```

패키지명이 `com.nautilus`로 다르므로, Tosker와 **같은 Google Cloud 프로젝트**에
Android OAuth 클라이언트를 하나 더 만들어야 합니다.

1. Google Cloud Console → API 및 서비스 → 사용자 인증 정보
2. 사용자 인증 정보 만들기 → OAuth 클라이언트 ID → **Android**
3. 패키지 이름 `com.nautilus`, SHA-1은 위 값

### 웹

GitHub Pages 주소가 Tosker 웹과 같은 원본(`https://yuchoi-bb.github.io`)이라
**Tosker 웹에서 쓰던 웹 클라이언트 ID를 그대로** 넣으면 됩니다.

## 새 버전 내보내기

`release.txt`를 고쳐서 `main`에 올리면 APK가 빌드되고 릴리즈가 만들어집니다.
