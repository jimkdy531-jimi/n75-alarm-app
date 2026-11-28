# 버스 알람 (Bus Alarm) — v2.0.2

버스 기사님을 위한 안드로이드 알람 앱. **N75뿐 아니라 모든 노선**에 쓸 수 있습니다.
출근 모닝콜(출발 N분 전)과 회차·교대 알람(회차 N초 전)을 `AlarmManager.setAlarmClock` 으로 걸어
화면이 꺼져 있어도 정시에 울립니다.

- 패키지: `com.kimdongyun.n75alarm` (v1.0.0 과 같아 **덮어쓰기 업데이트** 가능)
- 버전: versionCode 4 / versionName 2.0.2
- Android 8.0(API 26) ~ 14(API 34)
- 서명: `handoffs/…/keystore/n75-release.p12` (CN=N75 Alarm) — GitHub 시크릿 `N75_KEYSTORE_BASE64`, `N75_KEYSTORE_PASSWORD`

## 구조

| 파일 | 내용 |
|---|---|
| `Model.kt` | Route / ShiftSlot / RosterDay / AppData, JSON 직렬화(`AppJson`), v1 schedule.json 변환, `Store` |
| `AlarmScheduler.kt` | 알람 후보 계산·예약·취소, 전역 스위치, 테스트/스누즈(cancelSnooze 포함) |
| `AutoRepeat.kt` | 출근 모닝콜 자동 재알림 규칙(출발 전까지 N분 간격, 모를 때 최대 12회) |
| `MainActivity.kt` | 메인(제목 + 노선 배지 세로 배치, 오늘/다음 근무 카드, 스위치, 테스트, 14일 근무표) |
| `RosterActivity.kt` | 달력 근무표 편집, 순번 자동 배정, JSON 내보내기/가져오기, N75 새로고침 |
| `RouteListActivity.kt` | 노선 목록·추가·삭제·사용 선택 |
| `RouteEditActivity.kt` | 노선 정보, 알림 시점, 번수(출발·회차 여러 개) 편집 |
| `AlarmActivity.kt` / `AlarmService.kt` | 잠금화면 전체화면 알람, 알람음·진동, 5분 타임아웃 시 자동 재알림 예약 |
| `app/src/test/…/ModelTest.kt` | v1 승무표와 1초 단위 대조, JSON 왕복, 다중 회차 시각 테스트 |
| `app/src/test/…/AutoRepeatLogicTest.kt` | 자동 재알림 규칙(출발 전 중단·회차 제외·최대 12회) |
| `app/src/test/…/AutoRepeatServiceTest.kt` | 5분 타임아웃 뒤 예약, 출발 후 중단, 직접 끄기 시 취소, 회차·테스트 제외 |

## 데이터 (v2 JSON)

```json
{
  "schemaVersion": 2,
  "activeRouteId": "route-n75",
  "routes": [{
    "id": "route-n75", "number": "N75", "name": "N75 심야버스 승무표", "memo": "",
    "morningLeadMin": 120, "turnLeadSec": 90, "autoStopSec": 15,
    "slots": [{"id": "s-1번", "name": "1번", "bus": "7960", "depart": "23:00",
               "departDayOffset": 0, "turns": ["01:35"]}]
  }],
  "roster": {"2026-11-26": {"route": "route-n75", "slot": "s-1번", "bus": "7960"}}
}
```

- 회차 시각은 출발 이후로 해석합니다(출발보다 이른 시계 시각이면 다음 날). `HH:mm:ss` 도 지원.
- 근무표에 없는 날짜는 휴무.
- v1 `schedule.json`(schemaVersion 1)은 가져오기·새로고침 시 현재 설정에 병합됩니다(다른 노선 보존).

## 빌드

```bash
export JAVA_HOME=…/jdk ANDROID_HOME=…/sdk
export KEYSTORE_PATH=…/n75-release.p12 KEYSTORE_PASSWORD=… KEY_ALIAS=n75release KEY_PASSWORD=…
gradle :app:testReleaseUnitTest :app:assembleRelease
```

CI: `.github/workflows/build-apk.yml` → `ci/build.sh`(테스트 + assembleRelease) → `ci/publish.sh`(Release `v2.0.2` 에 `Bus-Alarm-v2.0.2.apk` 업로드).
