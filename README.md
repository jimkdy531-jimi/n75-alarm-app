# N75 알람

김동윤 님의 심야버스 **N75** 전용 안드로이드 알람 앱.
출근 모닝콜(출발 2시간 전)과 회차출발 알람(90초 전)을 화면이 꺼져 있어도 정확히 울려 줍니다.

- 패키지: `com.kimdongyun.n75alarm`
- 최소 사양: Android 8.0(API 26) 이상, Galaxy A16(Android 14) 확인 대상
- 빌드: GitHub Actions (`.github/workflows/build-apk.yml`) → Release `v1.0.0`

## 받는 곳

```
https://github.com/jimkdy531-jimi/n75-alarm-app/releases/latest/download/N75-Alarm-v1.0.0.apk
```

## 승무표 갱신

`schedule.json` 을 고쳐 `main` 에 올리면 앱의 [🔄 승무표 새로고침]으로 반영됩니다.
앱에 내장된 사본(`app/src/main/assets/schedule.json`)도 같이 바꾸려면 같은 내용을 두 곳에 둡니다.

`schedule.json` 형식:

```json
{
  "days": [
    {
      "date": "2026-11-26", "weekday": "목", "duty": true,
      "shift": 1, "bus": "7960",
      "departAt": "2026-11-26T23:00:00+09:00",
      "turnAt": "2026-11-27T01:35:00+09:00",
      "morningCallAt": "2026-11-26T21:00:00+09:00",
      "turnAlarmAt": "2026-11-27T01:33:30+09:00"
    },
    { "date": "2026-11-27", "weekday": "금", "duty": false, "note": "휴무" }
  ]
}
```

- `morningCallAt` = `departAt` − 2시간
- `turnAlarmAt` = `turnAt` − 90초

## 서명

업데이트 설치가 되도록 릴리스 키스토어로 서명합니다. 키스토어는 git 에 올리지 않고
GitHub Secrets(`N75_KEYSTORE_BASE64`, `N75_KEYSTORE_PASSWORD`)로만 전달됩니다.
(키 별칭은 `n75release` 고정, 키 비밀번호는 키스토어 비밀번호와 같습니다.)

## 빌드 (GitHub Actions)

워크플로 파일은 `ci/github-workflow-build-apk.yml` 이 원본입니다. 저장소의
`.github/workflows/build-apk.yml` 로 같은 내용을 두면 push/dispatch 마다 빌드되어
Release `v1.0.0` 에 APK 를 덮어씁니다. 빌드 로직은 `ci/build.sh`(서명·SDK·gradle),
배포는 `ci/publish.sh`(Release 업로드)에 있습니다.

로컬 빌드:

```bash
KEYSTORE_PATH=/path/to/n75-release.p12 KEYSTORE_PASSWORD=... KEY_ALIAS=n75release \
  gradle :app:assembleRelease
```
