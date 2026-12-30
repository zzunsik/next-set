# 휴식 타이머의 백그라운드 동작과 Live Updates

조사일: 2026-11-18. 이슈 [#16](https://github.com/zzunsik/next-set/issues/16).

휴식 타이머는 앱이 화면에 없어도 돌고(REST-06) 끝나기 5초 전부터 1초마다 신호를 낸다(REST-04). 구현 전에 Android가 백그라운드 실행, 소리, 알림을 버전마다 어떻게 제한하는지 공식 문서로 확인했다. 대상은 minSdk 26(Android 8.0)부터 targetSdk 37(Android 17)까지다. 기기와 에뮬레이터 실험은 하지 않았다. 실험으로만 알 수 있는 것은 "확인하지 못한 것"에 모았다.

알림 권한을 묻는 방식, 방해 금지 모드의 동작, 알림에 보여 줄 내용, '알람 및 리마인더' 권한을 받지 않는다는 것은 2026-11-18 협의에서 정했다.

근거는 세 종류로 나눠 적었다.

- **문서**: 공식 문서에 적힌 내용이다. 링크를 함께 단다.
- **추론**: 문서 내용에서 끌어낸 판단이다. 문서에 그대로 적혀 있지 않다.
- **제3자**: 공식 문서가 아닌 글에서 읽었다.

## 결론

| 질문 | 결론 |
|---|---|
| 화면 밖에서 1초 간격 신호를 내는 방법(확인 항목 7) | 휴식 동안만 도는 포그라운드 서비스(종류 `specialUse`)가 부분 wake lock을 잡고 소리와 진동을 직접 낸다 |
| 정확한 알람 권한 | 필요 없다. `SCHEDULE_EXACT_ALARM`과 `USE_EXACT_ALARM` 모두 선언하지 않는다 |
| 승격된 알림의 버튼(확인 항목 8) | 붙인다. 버튼은 최대 3개다. 처음에는 시간 줄이기, 시간 늘리기, 건너뛰기였고 #158에서 시간 늘리기, 건너뛰기, 세트 완료로 바꿨다. 화면에 실제로 어떻게 보이는지는 에뮬레이터로 확인해야 한다 |
| 알림에 보여 줄 내용 | 남은 시간, 다음 세트(값까지), 버튼 3개(시간 늘리기, 건너뛰기, 세트 완료). 시간은 10초씩 바뀐다(#210). 시간 줄이기는 앱 안의 휴식 바에만 있다(#158) |
| 알림 권한을 묻는 때 | 앱이 먼저 묻지 않는다. 휴식 바의 '알림 켜기'를 눌렀을 때만 묻는다. 거절하면 버튼을 숨기고 앱 설정 화면에서만 안내한다 |
| 알림 권한이 없으면 | 타이머와 소리·진동은 동작하고 알림과 상태바 칩만 보이지 않는다(추론, 실기기 확인 필요) |
| 방해 금지 모드 | 켜져 있으면 소리와 진동을 내지 않는다. 휴식 바와 알림 표시는 그대로다 |
| 요구사항대로 되지 않는 경우 | 기기가 알림을 승격하지 않는 경우와 휴식 중에 앱이 강제로 꺼지는 경우다. 둘 다 받아들이고 요구사항 문구를 고쳤다. "요구사항에 대한 결론"에 적었다 |

## 화면 밖에서 1초 간격 신호 내기

### 포그라운드 서비스가 필요한 이유

- 액티비티가 화면에서 내려간 앱은 캐시 상태가 되고 시스템이 언제든 종료한다. Android 14부터는 캐시 상태가 된 직후 백그라운드 작업이 막힌다(문서: [프로세스 수명 주기][process], [Android 14 변경][a14-all]).
- 포그라운드 서비스를 돌리는 프로세스는 "보이는 프로세스"로 취급된다. 포그라운드 프로세스를 살리는 데 꼭 필요할 때만 종료된다(문서: [프로세스 수명 주기][process]).
- Android 17부터 백그라운드에서 소리를 내려면 조건이 붙는다(문서: [백그라운드 오디오 강화][bg-audio]).
  - Android 17에서 도는 모든 앱: 보이는 액티비티가 있거나 `shortService`가 아닌 포그라운드 서비스를 돌리고 있어야 한다.
  - targetSdk 37인 앱: 그 포그라운드 서비스에 사용 중(while-in-use, WIU) 권한이 있어야 한다. 앱이 화면에 보이는 동안 시작했거나 사용자 조작에 응답해 시작한 서비스가 이 권한을 받는다. 정확한 알람 권한이 있고 `USAGE_ALARM` 소리를 내는 앱만 예외다.
  - 조건이 안 맞으면 재생이 예외 없이 조용히 실패한다.
- 진동은 앱이 포그라운드에 있어야 울린다. 백그라운드 앱은 벨소리, 알림, 알람 가운데 하나로 용도를 지정해야 한다(문서: [Vibrator][ref-vib]).
- 화면이 꺼지면 기기는 곧 절전(suspend) 상태로 들어가 CPU가 멈춘다. 화면이 꺼진 동안 CPU를 깨워 두려면 부분 wake lock을 잡는다. 공식 문서는 wake lock을 포그라운드 서비스 안에서 잡으라고 적는다(문서: [기기를 깨워 두는 방법][awake], [wake lock 권장 사항][wl-bp]).

위 조건을 함께 만족하는 방법은 앱이 화면에 보이는 동안 시작한 포그라운드 서비스다.

### 방식 비교

| 방식 | 판정 | 이유 |
|---|---|---|
| A. 휴식 동안 포그라운드 서비스를 돌리고, 서비스가 wake lock을 잡은 채 시각을 재서 신호를 직접 낸다 | 채택 | 버전 26~37 전체에서 같은 코드로 동작한다. 정확한 알람 권한이 필요 없다 |
| B. 서비스 없이 신호 시각마다 정확한 알람을 건다 | 버림 | API 31부터 정확한 알람 권한이 필요하다. Doze 중 `setExactAndAllowWhileIdle()` 알람은 앱마다 9분에 한 번만 울린다(문서: [Doze][doze]). Android 17에서는 포그라운드 서비스 없이 백그라운드 소리가 막힌다(문서: [백그라운드 오디오 강화][bg-audio]) |
| C. 끝나기 10초 전에 정확한 알람으로 `shortService`를 띄운다 | 버림 | Android 17에서 `shortService`는 백그라운드 소리 조건에서 빠진다. 알람으로 백그라운드에서 시작한 서비스는 보통 WIU 권한을 받지 못한다(문서: [백그라운드 오디오 강화][bg-audio]) |
| D. 알림 채널의 소리와 진동에 맡긴다 | 버림 | 채널을 만든 뒤에는 앱이 동작을 바꾸지 못하고 사용자가 정한다(문서: [알림 채널][channels]). 알림을 1초에 여러 번 갱신하면 시스템이 갱신을 버린다(문서: [알림 만들기][build-notif]). 벨소리 모드와 방해 금지 모드에 따라 신호를 나누는 REST-05를 앱이 통제하지 못한다(추론) |

### 서비스 종류 후보(Android 14 이상)

targetSdk 34 이상인 앱은 포그라운드 서비스마다 종류를 선언하고 종류에 맞는 권한을 요청해야 한다(문서: [포그라운드 서비스 종류][fgs-types]).

| 종류 | 권한 | 시작 전 조건 | 실행 시간 제한 | 그 밖의 제한 | 판정 |
|---|---|---|---|---|---|
| `specialUse` | `FOREGROUND_SERVICE_SPECIAL_USE` | 없음 | 없음 | 다른 종류에 해당하지 않는 용도에 쓴다. `<service>` 안에 `<property>`로 용도를 적는다. Play Console에 올리면 이 용도를 심사한다 | 채택 |
| `health` | `FOREGROUND_SERVICE_HEALTH` | `HIGH_SAMPLING_RATE_SENSORS`를 선언하거나 `ACTIVITY_RECOGNITION`, 심박 등 런타임 권한을 하나 이상 받아야 한다 | 없음 | 설명은 "운동 추적 앱 같은 피트니스 범주의 장시간 작업"이다 | 버림. 이 앱은 센서와 활동 인식을 쓰지 않는다. 쓰지 않는 권한을 받아야 한다 |
| `mediaPlayback` | `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | 없음 | 없음 | 설명은 "백그라운드에서 오디오나 비디오 재생을 이어 간다"이다. targetSdk 35 이상은 `BOOT_COMPLETED`에서 시작하지 못한다 | 버림. 신호음은 미디어 재생이 아니다. Android 17에서 `specialUse`로 소리가 나지 않으면 다시 본다 |
| `shortService` | 없음(`FOREGROUND_SERVICE`만) | 없음 | 약 3분. 넘기면 ANR | sticky 불가, 다른 포그라운드 서비스 시작 불가. Android 17에서 백그라운드 소리 조건에서 빠진다 | 버림. 휴식이 3분을 넘는다 |
| `systemExempted` | `FOREGROUND_SERVICE_SYSTEM_EXEMPTED` | `SCHEDULE_EXACT_ALARM`이나 `USE_EXACT_ALARM` 보유 등. 조건이 안 맞으면 `ForegroundServiceTypeNotAllowedException` | 없음 | 시스템 앱과 특정 시스템 통합용 | 버림. 정확한 알람 권한을 받지 않는다 |
| `dataSync` | `FOREGROUND_SERVICE_DATA_SYNC` | 없음 | targetSdk 35 이상은 24시간에 6시간 | 데이터 전송용 | 버림. 용도가 다르다 |

표의 내용은 모두 [포그라운드 서비스 종류][fgs-types]와 [포그라운드 서비스 시간 제한][fgs-timeout]에 적힌 것이다(문서). 판정은 이 문서의 판단이다.

Play 스토어 출시는 v1 범위 밖이다. 나중에 Play에 올리면 Play Console의 앱 콘텐츠 페이지에 포그라운드 서비스 종류를 신고해야 하고 `specialUse`는 `<property>`에 적은 용도를 심사받는다(문서: [포그라운드 서비스 종류][fgs-types]).

### 시작 조건

| 조건 | 적용 버전 | 근거 |
|---|---|---|
| `startForegroundService()`로 시작한 뒤 5초 안에 `startForeground()`를 부른다 | API 26 이상 | 문서: [Android 8.0 백그라운드 실행 제한][a8-bg] |
| `FOREGROUND_SERVICE` 권한을 선언한다. 없으면 `SecurityException` | targetSdk 28 이상 | 문서: [포그라운드 서비스 변경 이력][fgs-changes] |
| 앱이 백그라운드에 있으면 포그라운드 서비스를 시작하지 못한다. 예외 목록이 있다. 어기면 `ForegroundServiceStartNotAllowedException` | targetSdk 31 이상 | 문서: [백그라운드 시작 제한][fgs-bg] |
| 종류를 매니페스트에 선언하고 종류별 권한을 요청한다 | targetSdk 34 이상 | 문서: [포그라운드 서비스 종류][fgs-types] |
| 알림을 함께 넘긴다. 우선순위는 `PRIORITY_LOW` 이상 | 전체 | 문서: [포그라운드 서비스 시작][fgs-launch] |
| 알림 권한 없이도 포그라운드 서비스는 시작된다 | API 33 이상 | 문서: [알림 권한][notif-perm] |

이 앱은 세트 완료를 앱 화면에서 누르는 순간에만 휴식을 시작한다(REST-01). 그때 앱이 화면에 보이므로 백그라운드 시작 제한에 걸리지 않고 서비스가 WIU 권한을 받는다(추론). 공식 문서도 백그라운드에서 소리를 낼 가능성이 있으면 앱이 포그라운드에 있을 때 서비스를 시작하라고 적는다(문서: [백그라운드 오디오 강화][bg-audio]).

`ServiceCompat.startForeground()`에 넘기는 종류 값은 API 34 이상에서만 `FOREGROUND_SERVICE_TYPE_SPECIAL_USE`로 하고 그 아래에서는 0으로 한다. API 29~33에서 허용되는 종류 목록에 `specialUse`가 없다(문서: [ServiceCompat][ref-svccompat]).

## 끝나는 시각 맞추기

### 방법

- 휴식을 시작할 때 끝나는 시각을 `SystemClock.elapsedRealtime()` 기준으로 정한다. 서비스는 다음 신호 시각까지 남은 시간을 매번 다시 계산해 기다린다. 한 번 밀린 오차가 다음 신호로 쌓이지 않는다(추론).
- 공식 문서는 앱이 살아 있는 동안 시간을 잴 때는 알람보다 `Handler`를 쓰라고 적는다. `Handler`의 `postDelayed()`는 기기가 깨어 있던 시간(uptime)만 센다(문서: [알람 예약][alarms]). CPU가 잠들면 멈추므로 wake lock이 필요하다(추론).
- wake lock은 `PARTIAL_WAKE_LOCK`을 쓴다. 화면이 꺼져도 CPU가 돈다(문서: [PowerManager][ref-pm]). 휴식을 시작할 때 잡고 끝나거나 건너뛰면 놓는다. 놓지 못하는 경우에 대비해 제한 시간을 건다.

### 정확한 알람 권한

| 권한 | 받는 방법 | 조건 | 근거 |
|---|---|---|---|
| `SCHEDULE_EXACT_ALARM` (API 31) | 사용자가 설정의 "알람 및 리마인더"에서 켠다. 사용자와 시스템이 회수한다 | targetSdk 33 이상 앱을 Android 14 이상에 새로 설치하면 기본으로 꺼져 있다. 회수되면 앱이 멈추고 걸어 둔 정확한 알람이 모두 취소된다 | 문서: [알람 예약][alarms], [Android 14 변경][a14-all] |
| `USE_EXACT_ALARM` (API 33) | 설치할 때 자동으로 받는다. 사용자가 회수하지 못한다 | 정확한 알람이 핵심 기능인 앱만 쓴다. 문서가 드는 예는 알람 시계와 캘린더 앱이다. Play는 정책에 맞는 앱만 이 권한을 넣어 게시하게 한다 | 문서: [Manifest.permission][ref-perm], [정확한 알람 기본 거부][a14-exact] |

결론: 둘 다 받지 않는다. 타이머가 서비스 안에서 돌기 때문이다. `USE_EXACT_ALARM`은 이 앱의 성격에 맞지 않고 `SCHEDULE_EXACT_ALARM`은 사용자가 설정 화면까지 가서 켜야 한다. 앱이 꺼진 뒤에도 끝을 알리는 용도로도 받지 않기로 했다(2026-11-18 협의).

참고로 `OnAlarmListener`를 받는 `setExact()`는 `SCHEDULE_EXACT_ALARM` 없이 쓴다(문서: [알람 예약][alarms]). 휴식 내내 wake lock을 잡지 않고 끝나기 10초쯤 전에 CPU를 깨우는 데 쓸 만하다. v1에서는 쓰지 않는다. 공식 문서가 wake lock 로직을 단순하게 두라고 권하고(문서: [wake lock 권장 사항][wl-bp]) 휴식이 몇 분으로 짧기 때문이다.

## 앱 프로세스가 죽었을 때

### 죽는 경우

| 경우 | 일어나는 일 | 근거 |
|---|---|---|
| 메모리 부족 | 포그라운드 서비스를 돌리는 동안에는 드물다 | 문서: [프로세스 수명 주기][process] |
| 사용자가 알림 창의 작업 관리자에서 중지(Android 13 이상) | 앱 전체가 메모리에서 내려가고 서비스 알림이 지워진다. 앱은 콜백을 받지 못한다. 걸어 둔 알람은 그대로 울린다 | 문서: [사용자가 앱을 중지할 때][fgs-user-stop] |
| 사용자가 설정에서 강제 종료 | Android 15부터 앱의 PendingIntent가 모두 취소된다 | 문서: [Android 15 변경][a15-all] |
| 사용자가 배터리 사용을 "제한됨"으로 설정 | 포그라운드 서비스를 시작하지 못하고 돌던 서비스는 포그라운드에서 내려간다. 알람도 울리지 않는다. 사용자가 앱을 열어 쓰는 동안에는 잠시 풀린다 | 문서: [Android 13 변경][a13-all], [백그라운드 최적화][bg-opt] |
| 최근 앱 목록에서 앱을 밀어 없앰 | 서비스가 `onTaskRemoved()`를 받는다. 그 뒤 서비스가 이어지는지는 문서에 없다 | 문서: [Service][ref-service] |
| 제조사의 자체 절전 기능 | 공식 문서에 없다 | 확인하지 못함 |

### 타이머의 운명

- 타이머의 실체는 "끝나는 시각" 값 하나다. 이 값을 저장해 두면 프로세스가 죽어도 남는다. 운동 기록을 바로 저장하는 NF-09, 앱이 꺼져도 운동을 이어 가는 LOG-13과 같은 저장소를 쓴다(추론).
- 신호와 알림은 프로세스가 살아 있어야 나온다. 프로세스가 죽으면 그 휴식의 남은 신호는 나오지 않는다(추론).
- 서비스가 멈추면 서비스 알림도 지워진다(문서: [포그라운드 서비스 중지][fgs-stop]).

### 되살리는 방법

| 방법 | 판정 | 이유 |
|---|---|---|
| 사용자가 앱을 다시 열면 저장한 끝나는 시각으로 화면을 복원한다. 시각이 지났으면 휴식이 끝난 상태로 보여 준다 | 채택 | 권한이 필요 없다. LOG-13의 복원과 한 흐름이다 |
| 서비스를 `START_STICKY`로 두어 시스템이 다시 만들게 한다 | 버림 | 시스템이 서비스를 다시 만든다는 것까지는 문서에 있다(문서: [Service][ref-service]). 다시 만들어진 서비스가 백그라운드에서 `startForeground()`를 부를 수 있는지, WIU 권한을 받는지는 문서에 없다. WIU가 없으면 Android 17에서 소리가 조용히 실패한다. 서비스는 `START_NOT_STICKY`로 둔다 |
| 끝나는 시각에 알람을 걸어 프로세스를 깨운다 | 버림 | 정확한 알람은 '알람 및 리마인더' 권한이 필요하고 이 권한은 받지 않기로 했다(2026-11-18 협의). 권한 없는 알람은 targetSdk 31 이상에서 전달 창이 10분으로 늘어나기도 한다(문서: [알람 예약][alarms]) |
| 재부팅 뒤 복원 | 버림 | 기기를 끄면 알람이 모두 취소되고 다시 걸려면 `RECEIVE_BOOT_COMPLETED`가 필요하다(문서: [알람 예약][alarms]). 몇 분짜리 휴식에는 의미가 없다 |

휴식 중에 앱이 강제로 꺼지면 그 휴식은 신호 없이 지나간다. 이 경우는 받아들이기로 했다(2026-11-18 협의, REST-06).

## 소리와 진동

### 신호 판정

아래 판정은 #214에서 바꿨다. 그 전에는 벨소리 모드를 따라 진동 모드에서는 진동만, 무음 모드에서는 아무것도 내지 않았다.

신호를 낼 때마다 방해 금지 상태를 먼저 읽고 그다음 벨소리 모드를 읽는다. 휴식 중에 사용자가 모드를 바꿔도 다음 신호부터 따른다. 방해 금지 상태는 `NotificationManager.getCurrentInterruptionFilter()`로, 벨소리 모드는 `AudioManager.getRingerMode()`로 읽는다(문서: [NotificationManager][ref-nm], [AudioManager][ref-am]).

| 순서 | 읽는 값 | 문서의 설명 | 이 앱의 신호(REST-05) |
|---|---|---|---|
| 1 | 방해 금지가 켜짐. 필터가 `INTERRUPTION_FILTER_PRIORITY`, `INTERRUPTION_FILTER_ALARMS`, `INTERRUPTION_FILTER_NONE` 가운데 하나 | 알림을 일부 또는 전부 막고 오디오 스트림을 일부 또는 전부 끄는 상태 | 없음. 벨소리 모드를 보지 않는다 |
| 2 | `RINGER_MODE_NORMAL` | 소리가 나고 진동도 울릴 수 있는 모드 | 소리 |
| 2 | `RINGER_MODE_VIBRATE` | 소리가 나지 않고 진동이 울리는 모드 | 소리와 진동 |
| 2 | `RINGER_MODE_SILENT` | 소리도 진동도 없는 모드 | 소리 |

필터가 `INTERRUPTION_FILTER_ALL`이면 방해 금지가 꺼진 상태다. 값을 읽지 못했을 때 돌아오는 `INTERRUPTION_FILTER_UNKNOWN`도 꺼진 것으로 본다. 신호가 없는 동안에도 앱 안의 휴식 바와 알림, 상태바 칩은 그대로 보인다.

### 소리

- 짧은 효과음은 `SoundPool`로 낸다. 미리 디코딩해 두어 지연이 짧다(문서: [SoundPool][ref-soundpool]). 파일을 싣지 않으려면 `ToneGenerator`의 내장 톤을 쓴다(문서: [ToneGenerator][ref-tonegen]). 어느 쪽이든 #26에서 들어 보고 정한다. (#26에서 `ToneGenerator`로 정했다가 #207에서 앱이 만든 PCM을 `AudioTrack`으로 내도록 바꿨다. 아래 "타이머 소리")
- `AudioAttributes`의 용도는 `USAGE_MEDIA`로 한다(#214. 처음에는 `USAGE_NOTIFICATION`이었다). 용도는 음량과 출력 경로를 정하는 데 쓰인다(문서: [AudioAttributes][ref-aa]). 아래 "미디어 소리로 내기(#214)"에 이유를 적었다.
- 효과음 파일을 넣는다면 직접 만든 것만 쓴다. 외부 파일은 라이선스를 확인한다(`AGENTS.md`).
- 소리를 재생하는 동안에는 오디오 시스템이 wake lock을 대신 잡는다(문서: [기기를 깨워 두는 방법][awake]). 재생 사이의 빈 시간에는 해당하지 않으므로 서비스의 wake lock이 따로 필요하다(추론).
- 오디오 포커스를 요청하지 않는다(#26, #214). 듣던 음악을 멈추거나 줄이지 않고 신호음이 겹쳐 난다. targetSdk 35 이상은 최상위 앱이거나 포그라운드 서비스를 돌리는 중이어야 포커스 요청이 받아들여진다(문서: [Android 15 변경][a15-target]).

### 진동

- `VIBRATE` 권한이 필요하다. 보호 수준은 normal이라 사용자에게 묻지 않는다(문서: [Manifest.permission][ref-perm]).
- 용도를 알림으로 지정한다. API 33 이상은 `vibrate(VibrationEffect, VibrationAttributes)`에 `USAGE_NOTIFICATION`을 넘긴다. `VibrationAttributes`는 API 30에, 이 오버로드는 API 33에 추가됐다(문서: [Vibrator][ref-vib], [VibrationAttributes][ref-va]). 그 아래 버전은 `AudioAttributes`를 받는 오버로드를 쓴다.
- 프로세스가 끝나면 시작한 진동도 멈춘다(문서: [Vibrator][ref-vib]).

### 방해 금지 모드

방해 금지가 켜져 있으면 소리와 진동을 내지 않는다. 무음 모드와 같게 다룬다(2026-11-18 협의, REST-05). 휴식 바와 알림 표시는 그대로다.

읽는 방법

- `NotificationManager.getCurrentInterruptionFilter()`가 지금의 필터를 돌려준다(API 23). 이 필터는 어떤 알림이 소리와 진동으로 사용자를 방해해도 되는지를 정하고 기기 전체에 적용된다(문서: [NotificationManager][ref-nm]).
- 돌려주는 값은 다섯 가지다(문서: [NotificationManager][ref-nm]).

| 값 | 문서의 설명 | 이 앱의 판정 |
|---|---|---|
| `INTERRUPTION_FILTER_ALL` | 평소 상태. 막는 알림이 없다 | 꺼짐 |
| `INTERRUPTION_FILTER_PRIORITY` | 우선순위 조건에 맞는 알림만 통과한다. 일부 오디오 스트림을 끈다 | 켜짐 |
| `INTERRUPTION_FILTER_ALARMS` | 알람 범주 알림만 통과한다. 일부 오디오 스트림을 끈다 | 켜짐 |
| `INTERRUPTION_FILTER_NONE` | 모든 알림을 막는다. 통화용을 뺀 모든 오디오 스트림과 진동을 끈다 | 켜짐 |
| `INTERRUPTION_FILTER_UNKNOWN` | 값을 읽지 못했을 때 돌아온다 | 꺼짐으로 본다 |

권한

- 레퍼런스의 `getCurrentInterruptionFilter()` 설명에는 권한 요구가 없다. 같은 클래스에서 방해 금지 접근 권한이 없으면 `SecurityException`을 던진다고 적힌 것은 `setInterruptionFilter()`, `setNotificationPolicy()`, 자동 규칙을 다루는 메서드처럼 상태를 바꾸거나 규칙을 읽고 쓰는 쪽이다(문서: [NotificationManager][ref-nm]). 읽기에는 권한이 필요 없다고 본다(추론, 에뮬레이터 확인 필요).
- `ACCESS_NOTIFICATION_POLICY`를 선언하지 않는다. 방해 금지 상태를 바꾸지 않기 때문이다.
- 필터가 바뀌면 `ACTION_INTERRUPTION_FILTER_CHANGED` 방송이 온다. 코드에서 등록한 리시버는 권한 없이 받는다(문서: [NotificationManager][ref-nm]). 이 앱은 신호마다 값을 읽으므로 방송을 받지 않는다.

그 밖에 확인한 것

- 방해 금지를 뚫는 진동 플래그 `FLAG_BYPASS_INTERRUPTION_POLICY`는 특권 앱만 쓴다. 일반 앱이 붙이면 무시된다(문서: [VibrationAttributes][ref-va]).
- targetSdk 35 이상인 앱은 방해 금지의 전역 상태를 바꾸지 못한다(문서: [Android 15 변경][a15-target]). 이 앱은 바꿀 일이 없다.
- 방해 금지 중에 어느 스트림이 꺼지는지는 사용자의 방해 금지 설정에 따라 달라진다. 앱이 신호를 아예 내지 않으므로 이 차이에 기대지 않는다.

## 알림 권한(POST_NOTIFICATIONS)

### 문서로 확인한 동작

Android 13(API 33) 이상에서 알림을 띄우려면 런타임 권한 `POST_NOTIFICATIONS`가 필요하다. 아래 표에서 근거를 따로 적지 않은 줄은 [알림 권한][notif-perm] 문서의 내용이다(문서).

| 상황 | 동작 |
|---|---|
| Android 13 이상에 새로 설치 | 알림이 꺼진 채 시작한다 |
| 묻는 시점 | targetSdk 33 이상인 앱은 허용 창을 띄울 시점을 스스로 정한다. 채널을 만든다고 창이 뜨지 않는다 |
| 문서가 권하는 시점 | 앱에 익숙해진 뒤, 그 알림이 왜 필요한지 드러나는 맥락에서, 사용자 조작에 이어서 묻는다. 예로 드는 것은 알림 종 버튼을 눌렀을 때다 |
| 창에서 "허용"을 누름 | 알림을 보낸다. 포그라운드 서비스 알림이 알림 창에 보인다 |
| 창에서 "허용 안함"을 누름 | 모든 알림 채널이 막힌다. 사용자가 시스템 설정에서 앱 알림을 전부 끈 것과 비슷한 상태다 |
| 선택 없이 창을 닫음 | 알림 권한의 상태가 바뀌지 않는다. 거절로 기록되지 않는다 |
| "허용 안함"을 두 번 누름 | 영구 거절로 본다. 앱이 다시 요청해도 시스템이 창을 띄우지 않는다(문서: [런타임 권한 요청][perm-req]) |
| 권한 없이 포그라운드 서비스를 시작 | 시작된다. 알림 권한은 포그라운드 서비스를 띄우는 데 필요하지 않다. 서비스를 시작할 때 알림을 함께 넘겨야 하는 것은 그대로다. 그 알림은 알림 창에 나오지 않고 작업 관리자에만 보인다 |
| 알림을 보낼 수 있는지 확인 | 보내기 전에 `areNotificationsEnabled()`를 부른다. 앱의 알림이 켜져 있는지를 돌려준다(문서: [NotificationManager][ref-nm]). 권한을 거절한 경우와 시스템 설정에서 끈 경우를 모두 이 값으로 가른다(추론) |
| Android 12L 이하 | `POST_NOTIFICATIONS`는 API 33에 추가됐다(문서: [Manifest.permission][ref-perm]). 그 아래 버전에는 앱이 띄울 허용 창이 없다. 알림은 처음부터 켜져 있고 사용자가 시스템 설정에서만 끈다(추론) |

사용자가 한 번 거절한 권한을 앱이 다시 요청할 때는 `shouldShowRequestPermissionRationale()`이 true를 돌려주고 문서는 그때 이유를 설명하는 화면을 먼저 보이라고 적는다(문서: [런타임 권한 요청][perm-req]). 문서는 거절을 받아들이고 다시 생각해 보라고 거듭 조르지 말라고도 적는다(문서: [런타임 권한 요청][perm-req]).

### 권한이 없을 때 동작하는 것과 안 하는 것

| 기능 | 권한이 없을 때 | 근거 |
|---|---|---|
| 앱 안의 휴식 바 | 동작 | 알림과 무관하다 |
| 타이머, 소리, 진동 | 동작 | 서비스가 직접 낸다. 포그라운드 서비스는 알림 권한 없이 시작된다(추론, 실기기 확인 필요) |
| 휴식 중 알림과 버튼 | 보이지 않음 | 문서 |
| 상태바 칩(Live Updates) | 보이지 않음 | `POST_PROMOTED_NOTIFICATIONS`는 `POST_NOTIFICATIONS`에 더해 필요한 권한이다(문서: [Manifest.permission][ref-perm]) |
| 휴식 종료 알림 | 보이지 않음 | 문서 |

### 묻는 방식

앱은 알림 권한을 먼저 묻지 않는다. 휴식 바의 '알림 켜기'를 눌렀을 때만 묻는다(2026-11-18 협의, REST-09). 문서가 권하는 "사용자 조작에 이어서 묻기"에 맞는다.

상태는 넷이다. 알림이 켜져 있는지는 `areNotificationsEnabled()`로, 거절한 적이 있는지는 앱의 설정 테이블 값 `notification_prompt_declined`(0 또는 1, 기본 0)로 가른다.

| 상태 | 조건 | 휴식 바 | 앱 설정 화면 | 알림과 상태바 칩 |
|---|---|---|---|---|
| 아직 묻지 않음 | Android 13 이상, 알림 꺼짐, `notification_prompt_declined`가 0 | 다음 세트 줄 오른쪽 끝에 '알림 켜기' 텍스트 버튼 | '알림 꺼짐' 표시와 켜는 버튼 | 없음 |
| 허용 | 알림 켜짐 | 버튼 없음 | 표시 없음 | 나옴 |
| 거절 | Android 13 이상, 알림 꺼짐, `notification_prompt_declined`가 1, 시스템이 아직 창을 띄워 줌 | 버튼 없음 | '알림 꺼짐' 표시와 켜는 버튼. 누르면 시스템의 허용 창이 다시 뜬다 | 없음 |
| 시스템이 더는 묻지 않음 | Android 13 이상에서 두 번 거절했거나, Android 12L 이하에서 사용자가 시스템 설정으로 알림을 끔 | 버튼 없음 | '알림 꺼짐' 표시와 켜는 버튼. 누르면 기기의 앱 알림 설정 화면으로 간다 | 없음 |

어느 상태에서나 앱 안의 휴식 바와 소리·진동 신호는 같다.

'알림 켜기'를 눌렀을 때

| 결과 | 처리 |
|---|---|
| "허용"을 누름 | 버튼이 사라진다. 그 휴식부터 알림과 상태바 표시가 나온다 |
| "허용 안함"을 누름 | 거절이다. `notification_prompt_declined`에 1을 적고 버튼을 숨긴다. 그 뒤로는 앱 설정 화면에서만 안내한다 |
| 선택 없이 창을 닫음 | 거절로 치지 않는다. 값을 바꾸지 않고 버튼을 그대로 둔다 |

창을 닫기만 한 경우를 거절로 치지 않는 이유는 둘이다. 시스템도 이 경우에 권한 상태를 바꾸지 않는다(문서: [알림 권한][notif-perm]). 사용자가 고르지 않았는데 앱이 거절로 적으면 버튼이 사라져 다시 켤 길이 설정 화면뿐이 된다.

구현할 때 정할 것과 확인할 것

- 앱은 요청 결과로 허용 여부만 받는다. "허용 안함"과 닫기를 가르려면 결과를 받은 뒤 `shouldShowRequestPermissionRationale()`을 본다. true면 "허용 안함"을 누른 것으로, false면 닫은 것으로 본다(추론). 문서는 한 번 거절한 권한에 `USER_SET`, 두 번 거절한 권한에 `USER_FIXED` 표시가 붙는다고만 적고 이 메서드의 반환값이 언제 바뀌는지는 적지 않는다(문서: [런타임 권한 요청][perm-req]). 에뮬레이터로 확인한다.
- 닫은 것으로 판정한 결과가 연달아 두 번 나오면 거절과 같게 처리한다. 시스템이 창을 띄우지 않고 곧바로 실패를 돌려주는 경우와 닫기를 앱이 가르지 못하기 때문이다. 버튼이 눌러도 반응 없는 채로 남는 일을 막는다(이 문서의 판단).
- 앱 설정 화면의 켜는 버튼은 먼저 허용 창을 요청하고 창이 뜨지 않는 상태면 `Settings.ACTION_APP_NOTIFICATION_SETTINGS`로 기기의 앱 알림 설정을 연다. 이 액션은 API 26에 추가됐고 `EXTRA_APP_PACKAGE`로 앱을 지정한다(문서: [Settings][ref-settings]).
- 앱이 화면으로 돌아올 때마다 `areNotificationsEnabled()`를 다시 읽는다. 사용자가 기기 설정에서 알림을 켜고 돌아오면 허용 상태가 된다.
- 허용한 뒤 사용자가 기기 설정에서 알림을 다시 끄면 `notification_prompt_declined`가 0인 채라 휴식 바에 버튼이 다시 보인다. v1은 그대로 둔다.

휴식 도중에 허용한 경우

- 서비스는 권한이 없을 때도 알림을 넘겨 시작해 둔 상태다. 허용 결과를 받으면 서비스가 같은 알림 ID로 알림을 한 번 더 보낸다. 그 휴식에 바로 알림과 상태바 표시가 붙는다(추론, 에뮬레이터 확인 필요).
- 허용만으로 서비스 알림이 저절로 나타나는지는 문서에 없다. 그래서 다시 보낸다.

Android 12L 이하

- 허용 창이 없으므로 휴식 바에 '알림 켜기'를 보이지 않는다. 알림은 처음부터 켜져 있다.
- 사용자가 시스템 설정에서 알림을 끈 경우는 사용자가 직접 고른 것이므로 "시스템이 더는 묻지 않음" 상태로 다룬다. 앱 설정 화면에서만 안내한다.

## Live Updates

### 승격 조건

알림이 아래를 모두 만족하면 시스템이 Live Update로 승격한다(문서: [Live Updates][live]).

- 표준 스타일, `BigTextStyle`, `CallStyle`, `ProgressStyle`, `MetricStyle` 가운데 하나다.
- 매니페스트에 `android.permission.POST_PROMOTED_NOTIFICATIONS`를 선언한다. 런타임 권한이 아니다.
- `setRequestPromotedOngoing(true)`로 승격을 요청한다.
- ongoing이다(`setOngoing(true)`).
- `contentTitle`이 있다.
- 커스텀 뷰(`RemoteViews`)가 없다.
- 그룹 요약이 아니다.
- `setColorized(true)`가 아니다.
- 채널 중요도가 `IMPORTANCE_MIN`이 아니다.

조건을 다 맞춰도 승격이 보장되지는 않는다.

- 사용자가 앱별 설정에서 승격을 끄면 승격되지 않는다. `NotificationManager.canPostPromotedNotifications()`로 확인하고 `Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS`로 설정 화면을 연다(문서: [NotificationManager][ref-nm], [Settings][ref-settings]).
- `hasPromotableCharacteristics()`가 true여도 승격을 보장하지 않는다(문서: [Notification][ref-notif]).
- 제조사가 승격 조건을 더 붙일 수 있다(문서: [Live Updates][live]).
- 실제로 승격됐는지는 시스템이 붙이는 `FLAG_PROMOTED_ONGOING`으로 읽는다. 앱이 직접 세우지 못한다(문서: [Notification][ref-notif]).

### 쓰임새가 맞는가

Live Update는 진행 중이고, 사용자가 시작했고, 시간에 민감한 활동에 쓴다. 문서는 사용자가 시작한 활동의 예로 운동 시작을 든다(문서: [Live Updates][live]). `MetricStyle` 문서는 지표의 예로 피트니스 정보와 타이머를 든다(문서: [MetricStyle][ref-metric]). 휴식 타이머는 시작과 끝이 뚜렷하고 세트 완료라는 사용자 조작으로 시작하므로 조건에 맞는다(추론). 문서가 휴식 타이머를 직접 예로 들지는 않는다.

### API가 추가된 버전

| API | 추가된 버전 | 근거 |
|---|---|---|
| `Notification.FLAG_PROMOTED_ONGOING`, `hasPromotableCharacteristics()` | API 36 | 문서: [Notification][ref-notif] |
| `NotificationManager.canPostPromotedNotifications()` | API 36 | 문서: [NotificationManager][ref-nm] |
| `Notification.Builder.setShortCriticalText()` | API 36 | 문서: [Notification.Builder][ref-builder] |
| `Notification.ProgressStyle` | API 36 | 문서: [ProgressStyle][ref-progress] |
| `Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS` | API 36 | 문서: [Settings][ref-settings] |
| `Notification.Builder.setRequestPromotedOngoing()`, `EXTRA_REQUEST_PROMOTED_ONGOING` | 36.1 | 문서: [Notification.Builder][ref-builder], [Notification][ref-notif] |
| `Manifest.permission.POST_PROMOTED_NOTIFICATIONS`(보호 수준 normal, appops) | 36.1 | 문서: [Manifest.permission][ref-perm] |
| `Notification.MetricStyle` | API 37 | 문서: [MetricStyle][ref-metric] |
| `NotificationCompat.Builder.setRequestPromotedOngoing()`, `setShortCriticalText()` | androidx.core 1.17.0 | 문서: [NotificationCompat.Builder][ref-compat] |
| `NotificationCompat`의 `MetricStyle` 지원 | androidx.core 1.19.0 | 문서: [androidx.core 릴리스 노트][core-rel] |

36.1은 Android 16의 첫 마이너 릴리스다(`VERSION_CODES_FULL.BAKLAVA_1`, 문서: [VERSION_CODES_FULL][ref-vcf]). 승격을 요청하는 플랫폼 API와 권한이 36.1에 추가됐으므로 Android 16의 첫 릴리스(36.0) 기기에서 칩이 나오는지는 문서로 확인하지 못했다. 이 저장소는 이미 androidx.core 1.19.1을 쓴다(`gradle/libs.versions.toml`).

앱 코드는 버전을 나눠 알림을 두 벌 만들지 않는다. `NotificationCompat`으로 알림 하나를 만들고 승격을 요청한다. 승격 여부는 기기가 정하고 승격되지 않으면 같은 알림이 일반 알림으로 보인다(추론).

### 상태바 칩에 카운트다운 띄우기

칩 내용은 아래 순서로 정해진다(문서: [NotificationCompat.Builder][ref-compat], [Live Updates][live]).

1. `setShortCriticalText()`로 넣은 글자. 가장 우선한다.
2. `MetricStyle`의 핵심 지표(플랫폼이 지원할 때).
3. `when` 시각. `setUsesChronometer(true)`면 크로노미터가 양수인 동안 칩에 타이머가 보인다. `setChronometerCountDown(true)`를 함께 쓰면 `when`까지 거꾸로 센다.

- `setWhen(끝나는 시각)`, `setUsesChronometer(true)`, `setChronometerCountDown(true)`를 쓴다. 카운트다운은 시스템이 세므로 앱이 알림을 1초마다 갱신하지 않는다. `setChronometerCountDown()`은 API 24에 추가됐다(문서: [Notification.Builder][ref-builder]).
- `setShortCriticalText()`는 쓰지 않는다. 넣으면 타이머보다 우선한다.
- 칩의 최대 너비는 96dp다. 글자가 7자 미만이면 전부 보인다. "1:30" 형태는 4자다(문서: [Live Updates][live]).
- `when`이 과거가 되면 칩에 글자가 보이지 않는다(문서: [Live Updates][live]).

### 알림 스타일

| 스타일 | 추가된 버전 | 휴식 타이머에 쓰면 | 판정 |
|---|---|---|---|
| 표준 | 전체 | 제목, 본문, 버튼, 머리의 카운트다운 | 채택 |
| `BigTextStyle` | 전체 | 본문이 길 때 여러 줄 | 본문이 한 줄을 넘으면 쓴다 |
| `ProgressStyle` | API 36 | 진행 막대가 생긴다. 막대는 앱이 알림을 갱신해야 움직인다. 배차, 배달, 내비게이션에 권하는 스타일이다(문서: [ProgressStyle][ref-progress]) | 버림. 막대를 움직이려고 알림을 계속 갱신해야 한다 |
| `MetricStyle` | API 37 | 지표를 3개까지 보여 준다 | v1에서는 버림. Android 17에서만 된다. 나중에 다시 본다 |
| `CallStyle` | 전체 | 통화용 | 해당 없음 |

커스텀 `RemoteViews`는 쓸 수 없다. 승격된 알림 카드는 처음부터 펼쳐져 있고 접히지 않는다(문서: [Live Updates][live]). #155에서 남은 시간을 크게 보이려고 커스텀 뷰를 넣어 승격을 포기했다(아래 "알림 모양과 끝 소리").

### 버튼(액션)

결론: 붙인다. 근거는 아래와 같다.

- Live Updates 문서의 조건 목록에 액션을 금지하는 항목이 없다. 같은 문서가 백그라운드 이벤트를 따라가는 Live Update에는 고정 해제(Unpin) 액션을 넣으라고 적는다(문서: [Live Updates][live]).
- 진행 중심 알림 문서의 구성 그림에 "액션 버튼(`addAction()`)"이 들어 있고 사용자 여정에 도움이 되는 액션을 넣으라고 권한다(문서: [진행 중심 알림][pcn]).
- `ProgressStyle` 레퍼런스의 예제 코드가 `addAction()`을 쓴다(문서: [ProgressStyle][ref-progress]).
- 공식 샘플 앱이 승격을 요청한 알림에 `addAction()`으로 버튼을 붙인다(문서: [Live Updates 샘플][sample]).
- 펼친 알림은 액션을 3개까지 보여 준다(문서: [Notification.Builder][ref-builder], [알림 만들기][build-notif]).
- 알림 디자인 가이드는 Google 시계 앱의 타이머 알림이 일시정지와 1분 추가 버튼을 주는 것을 좋은 예로 든다(문서: [알림 디자인 가이드][design-notif]).

버튼 구성은 시간 늘리기, 건너뛰기, 세트 완료 3개다(#158, 2026-12-08 소유자 결정. 처음에는 시간 줄이기, 시간 늘리기, 건너뛰기였다). 시간은 한 번에 10초씩 바뀐다(#210 전에는 15초). 시간 줄이기는 앱 안의 휴식 바에만 남긴다. 휴식 시간의 기본값은 2분이고 종목마다 값 하나를 따로 둔다(2026-11-18 협의, REST-02, REST-03). 세트 완료는 아래 "알림에서 세트 완료(#158)".

구현할 때 지킬 것

- 버튼의 `PendingIntent`에는 `FLAG_IMMUTABLE`을 붙인다. targetSdk 31 이상은 변경 가능 여부를 반드시 적어야 한다(문서: [Android 12 변경][a12-target]).
- 버튼을 받는 서비스나 브로드캐스트 리시버에서 액티비티를 열지 않는다. targetSdk 31 이상에서 막힌다(문서: [Android 12 변경][a12-target]). 이 버튼들은 화면을 열 필요가 없다.
- 휴식 중 알림의 버튼을 누를 때는 서비스가 이미 돌고 있으므로 새로 시작할 일이 없다. 시간이 바뀌면 `when`을 바꿔 알림을 한 번 갱신한다. 휴식 끝 알림의 '세트 완료'는 서비스가 멈춘 뒤라 새로 띄운다(아래 "알림에서 세트 완료(#158)").

승격된 카드에서 버튼 3개가 실제로 다 보이는지, 잠금 화면에서 잠금을 풀지 않고 눌리는지는 문서에 없다. 에뮬레이터로 확인한다.

### 휴식이 끝났을 때

Live Updates 문서에는 끝내는 절차가 따로 없다. 아래 문장을 근거로 절차를 정했다.

- Live Update는 진행 중인 활동만 나타낸다. 지나간 일에는 일반 알림을 쓴다(문서: [Live Updates][live]).
- 포그라운드 서비스를 멈추면 그 알림이 지워진다(문서: [포그라운드 서비스 중지][fgs-stop]).
- 더는 유효하지 않은 알림은 지운다(문서: [알림 디자인 가이드][design-notif]).

절차

1. 끝나는 순간의 신호를 낸다.
2. 서비스가 `stopForeground(STOP_FOREGROUND_REMOVE)`와 `stopSelf()`를 부른다. 휴식 중 알림이 지워진다. 칩은 그 알림의 축약 표시이므로 함께 사라진다고 본다(추론, 에뮬레이터 확인 필요). 시스템이 지우는 것에 기대지 않고 앱도 그 알림을 지운다(#69, 아래 "실기기에서 진행 알림이 남은 문제").
3. 다른 알림 ID로 휴식 끝 일반 알림을 띄운다. ongoing이 아니고 승격을 요청하지 않는다. 제목은 방금 끝낸 세트("벤치 프레스 2/5세트 완료 · 휴식 끝"), 본문은 다음 세트다. 저절로 지워지지 않는다(#171. 처음에는 `setTimeoutAfter()`로 5분 뒤 지웠다). 사용자가 밀어서 지우는 것은 막지 않는다. 아래 "휴식 끝 알림에서 이어 가기(#171)".
4. 사용자가 앱으로 돌아오거나, 다음 세트를 완료하거나(알림 버튼이든 앱이든), 운동을 끝내거나 버리면 종료 알림을 지운다. 끝 신호를 내는 사이 이 가운데 하나가 일어나면 종료 알림을 올리지 않는다. 휴식 상태를 보고 올리는 일과, 종료 알림을 지우며 휴식을 바꾸는 일은 잠금 하나로 차례를 지킨다(#225, `RestTimerController`). 전에는 새 휴식이 지운 뒤에 앞 휴식의 종료 알림이 올라와 남을 수 있었다.
5. 앱 안의 휴식 바에서 건너뛰면 신호와 종료 알림 없이 2번만 한다. 휴식 중 알림의 '건너뛰기'는 신호 없이 2번을 하고 3번과 같은 알림을 띄운다(#171). 앱이 떠 있으면(앱 위로 알림 창을 내림) 띄우지 않는다.

사용자가 휴식 중 알림이나 세트 타이머 알림을 직접 지운 경우

- Android 13부터 포그라운드 서비스 알림을, Android 14부터 ongoing 알림을 사용자가 밀어서 지울 수 있게 됐다. 잠금 화면에서는 지워지지 않는다(문서: [Android 13 변경][a13-all], [Android 14 변경][a14-all]).
- 알림을 지워도 서비스는 포그라운드 상태로 계속 돌고, 타이머와 신호도 이어진다(API 36.1 에뮬레이터에서 세트 타이머로 확인, #214).
- 사용자가 지운 Live Update는 다시 띄우지 않는다. `setDeleteIntent()`로 지운 것을 알아낸다(문서: [Live Updates][live]). 휴식 중 알림을 지우면 그 휴식이 끝날 때까지 알림을 갱신하지 않는다.
- 세트 타이머 알림도 같다(#214). 지우면 끝나기 1초 전에도, 끝난 뒤 서비스를 2초 더 두는 동안에도 다시 올리지 않는다. 처음에는 이 알림에 `setDeleteIntent()`가 없어 끝날 무렵 "0:00"으로 되살아났다.
- 새 휴식이나 새 세트 타이머가 시작되면 알림이 다시 보인다. 두 타이머는 알림 ID 하나를 번갈아 쓰지만 지운 것은 따로 기억한다. 한쪽을 지워도 그 뒤에 시작한 다른 쪽 타이머의 알림은 막지 않는다.
- 세트 타이머 알림을 지운 뒤 다른 세트를 완료해 휴식 알림이 떴고 그 휴식이 먼저 끝나면, 알림은 아직 도는 세트 타이머로 바뀐다. 앱이 포그라운드 서비스의 알림을 지우지 못할 수 있어서(추론), 바꾸지 않으면 끝난 휴식이 남는다.
- 그 휴식 알림도 지웠으면 바꾸지 않는다(#226). 세트 타이머가 도는 동안 휴식 알림을 지우면 세트 타이머 알림도 지운 것으로 기억한다. 세트 타이머 알림을 먼저 지우지 않았어도 같다. 휴식이 끝난 뒤에 도착한 지움은 세트 타이머에 적지 않는다.

## Android 8.0~15의 일반 알림

같은 알림이 승격만 되지 않은 모습이다. 따로 만들지 않는다.

| 요소 | 내용 | API |
|---|---|---|
| 채널 | "휴식 타이머" 하나. 중요도 `IMPORTANCE_LOW`(소리 없음). 신호는 서비스가 직접 내므로 채널은 조용해야 한다. 포그라운드 서비스 알림은 `PRIORITY_LOW` 이상이어야 한다 | 26 |
| 머리의 남은 시간 | `setWhen()`, `setUsesChronometer(true)`, `setChronometerCountDown(true)` | 24 |
| 제목과 본문 | 제목은 "휴식 중", 본문은 다음 세트(종목, 몇 번째 세트, 무게와 횟수). 디자인 가이드의 권장 길이는 제목 30자, 본문 40자 이내다 | 전체 |
| 버튼 | 시간 늘리기(10초), 건너뛰기, 세트 완료(시간 종목은 타이머 시작). #158 전에는 시간 줄이기, 시간 늘리기, 건너뛰기 | 전체 |
| ongoing | `setOngoing(true)` | 전체 |
| 바로 보이기 | `setForegroundServiceBehavior(FOREGROUND_SERVICE_IMMEDIATE)`. API 31부터 시스템이 서비스 알림 표시를 잠시 미루기도 한다 | 31 |
| 잠금 화면 | `VISIBILITY_PUBLIC`이면 내용이 잠금 화면에 다 보인다 | 전체 |
| 소리 한 번만 | `setOnlyAlertOnce(true)`. 갱신할 때 다시 울리지 않는다 | 전체 |

근거는 [알림 채널][channels], [알림 만들기][build-notif], [알림 디자인 가이드][design-notif], [Notification.Builder][ref-builder], [포그라운드 서비스 시작][fgs-launch]이다(문서). 알림에 남은 시간, 다음 세트, 버튼 3개를 보여 주는 것은 정해졌다(2026-11-18 협의, REST-07). 채널 구성과 문구는 이 문서의 제안이다.

휴식이 끝나면 위 "휴식이 끝났을 때"와 같은 절차로 종료 알림을 띄운다. REST-08이 이것으로 충족된다.

다음 세트의 종목과 무게는 잠금 화면에도 보인다.

## 배터리 최적화와 제조사 제한

| 항목 | 내용 | 이 앱의 대응 | 근거 |
|---|---|---|---|
| Doze | 전원이 뽑힌 채 화면이 꺼지고 한동안 움직이지 않으면 들어간다. wake lock을 무시하고 일반 알람을 미룬다. 기기를 움직이거나 화면을 켜면 풀린다 | 대응하지 않는다. 휴식은 몇 분이고 세트마다 기기를 만진다. Doze에 들어갈 만큼 가만히 두는 일은 드물다고 본다(추론) | 문서: [Doze][doze] |
| 배터리 최적화 예외 요청 | 예외를 받은 앱은 Doze 중에도 wake lock을 쓴다. Play 정책은 핵심 기능이 망가지는 경우에만 직접 요청을 허용한다. 문서의 허용 사례 표에 타이머는 없다 | 요청하지 않는다. `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`를 선언하지 않는다 | 문서: [Doze][doze] |
| 사용자가 배터리 사용을 "제한됨"으로 설정 | 포그라운드 서비스 시작 불가, 돌던 서비스는 포그라운드에서 내려감 | 대응하지 않는다. 사용자가 고른 설정이다 | 문서: [Android 13 변경][a13-all], [백그라운드 최적화][bg-opt] |
| 앱 대기 버킷 | 버킷에 따라 job과 알람 횟수가 줄어든다 | 휴식 타이머는 job과 알람을 쓰지 않아 해당 없다. 끝내기를 잊은 운동의 알람(#255)은 한 번 멈출 때 하나라 횟수 제한에 걸리는 일이 드물다고 본다(추론). "제한됨" 버킷은 알람이 하루 한 번이다 | 문서: [전원 관리 제한][power] |
| wake lock 과다 사용 | Android vitals는 부분 wake lock을 24시간에 2시간 이상 잡으면 과다로 본다. 백그라운드나 포그라운드 서비스 중에 잡은 시간만 센다 | 휴식 동안만 잡는다. 한 번 운동의 휴식을 다 더해도 2시간에 못 미친다고 본다(추론). Play에 올린 앱에만 적용되는 지표다 | 문서: [과도한 부분 wake lock][wl-vitals] |
| 제조사의 자체 절전 기능 | 공식 Android 문서에 내용이 없다. 제조사별 사례를 모아 둔 사이트가 있다 | v1은 따로 대응하지 않는다. 신호가 오지 않는다는 제보가 오면 기기별 안내를 검토한다 | 제3자: [Don't kill my app!][dkma] |
| 제조사의 Live Updates 조건 | 제조사가 승격 조건을 더 붙이기도 한다 | 승격되지 않으면 일반 알림으로 보인다 | 문서: [Live Updates][live] |

삼성 One UI 8이 Android 16의 Live Updates를 Now Bar에 연결한다는 보도와, 베타에서는 개발자 옵션을 켜야 모든 앱의 Live Update가 보였다는 보도가 있다(제3자: [SamMobile][sammobile], [Android Authority][aa-oneui8]). 정식 버전의 동작은 확인하지 못했다. 삼성 기기(Android 17)에서 승격은 됐지만 상태바 칩이 보이지 않았다. 아래 "삼성 기기에서 상태바 칩이 보이지 않은 문제"에 적었다(#70).

## 버전별 차이

minSdk 26부터 targetSdk 37까지, 이 기능에 닿는 변화만 적었다.

| Android(API) | 달라지는 점 | 이 앱에서 할 일 | 근거 |
|---|---|---|---|
| 8.0~8.1(26~27) | 알림 채널이 필수다. 백그라운드 서비스가 제한되고 `startForegroundService()` 뒤 5초 안에 `startForeground()`를 불러야 한다. `setTimeoutAfter()`가 추가됐다 | 채널을 만든다. 5초 규칙을 지킨다 | 문서: [Android 8.0 백그라운드 실행 제한][a8-bg], [알림 채널][channels] |
| 9(28) | `FOREGROUND_SERVICE` 권한이 필요하다 | 매니페스트에 선언한다 | 문서: [포그라운드 서비스 변경 이력][fgs-changes] |
| 10~11(29~30) | `startForeground()`가 서비스 종류를 받는다(29). `VibrationAttributes`가 추가됐다(30) | 종류 값은 0을 넘긴다 | 문서: [ServiceCompat][ref-svccompat], [VibrationAttributes][ref-va] |
| 12~12L(31~32) | 백그라운드에서 포그라운드 서비스를 시작하지 못한다. 정확한 알람에 `SCHEDULE_EXACT_ALARM`이 필요하다. PendingIntent의 변경 가능 여부를 적어야 한다. 알림 버튼에서 액티비티를 우회 실행하지 못한다. 서비스 알림 표시가 잠시 미뤄지기도 한다 | 앱이 보일 때만 서비스를 시작한다. `FLAG_IMMUTABLE`, `FOREGROUND_SERVICE_IMMEDIATE`를 쓴다 | 문서: [Android 12 변경][a12-target], [백그라운드 시작 제한][fgs-bg], [Notification.Builder][ref-builder] |
| 13(33) | `POST_NOTIFICATIONS` 런타임 권한이 생겼다. 사용자가 앱을 중지하는 작업 관리자가 생겼다. 포그라운드 서비스 알림을 사용자가 지울 수 있게 됐다. `USE_EXACT_ALARM`이 추가됐다. `vibrate(VibrationEffect, VibrationAttributes)`가 추가됐다 | 휴식 바의 '알림 켜기'를 눌렀을 때만 권한을 요청한다. 권한이 없어도 타이머와 신호가 돌게 한다 | 문서: [알림 권한][notif-perm], [Android 13 변경][a13-all], [Vibrator][ref-vib] |
| 14(34) | 포그라운드 서비스 종류 선언과 종류별 권한이 필수다. `SCHEDULE_EXACT_ALARM`이 새 설치에서 기본으로 꺼진다. ongoing 알림도 사용자가 지울 수 있게 됐다. 캐시 상태 앱의 백그라운드 작업이 막힌다 | `specialUse`와 그 권한을 선언한다. 지운 알림을 다시 띄우지 않는다 | 문서: [포그라운드 서비스 종류][fgs-types], [Android 14 변경][a14-all] |
| 15(35) | `dataSync` 등에 6시간 제한이 생겼다. `BOOT_COMPLETED`에서 일부 종류를 시작하지 못한다. 오디오 포커스를 요청하려면 최상위 앱이거나 포그라운드 서비스를 실행 중이어야 한다. 방해 금지의 전역 상태를 바꾸지 못한다. 강제 종료하면 PendingIntent가 취소된다 | 해당 종류를 쓰지 않는다. 오디오 포커스를 쓴다면 서비스 안에서 요청한다 | 문서: [Android 15 변경(대상 앱)][a15-target], [Android 15 변경][a15-all] |
| 16(36, 36.1) | 승격 알림 API와 `ProgressStyle`이 추가됐다(36). 승격 요청 API와 `POST_PROMOTED_NOTIFICATIONS`가 추가됐다(36.1). 포그라운드 서비스에서 시작한 job에도 할당량이 적용된다 | `NotificationCompat`으로 승격을 요청하고 권한을 선언한다. job은 쓰지 않는다 | 문서: [Live Updates][live], [Manifest.permission][ref-perm], [포그라운드 서비스 변경 이력][fgs-changes] |
| 17(37) | 백그라운드 소리에 `shortService`가 아닌 포그라운드 서비스가 필요하다. targetSdk 37이면 그 서비스에 WIU 권한이 있어야 한다. `MetricStyle`이 추가됐다 | 세트 완료 순간(앱이 보일 때)에 서비스를 시작한다 | 문서: [백그라운드 오디오 강화][bg-audio], [Android 17 변경][a17-all], [MetricStyle][ref-metric] |

## 구현 방식

### 한 줄 요약

세트를 완료하면 앱이 `specialUse` 포그라운드 서비스를 시작한다. 서비스는 부분 wake lock을 잡고 끝나는 시각까지 시간을 재며 소리를 직접 내고 진동 모드면 진동도 함께 낸다. 방해 금지가 켜져 있으면 내지 않는다. 남은 시간은 시스템이 세는 카운트다운 알림 하나로 보여 주고 같은 알림에 승격을 요청한다.

### 고른 이유

- 버전 26~37에서 한 가지 코드 경로로 동작한다. 버전에 따라 갈리는 것은 서비스 종류 값, 진동 API 오버로드, 권한 요청 여부 정도다.
- Android 17의 백그라운드 소리 조건을 만족한다. 앱이 보일 때 시작한 포그라운드 서비스이기 때문이다.
- 사용자에게 묻는 권한이 알림 하나뿐이고 그것도 사용자가 '알림 켜기'를 눌렀을 때만 묻는다. 정확한 알람, 배터리 최적화 예외, 센서 권한을 받지 않는다.
- 소리와 진동을 앱이 직접 고르므로 REST-05의 벨소리 모드별 진동과 방해 금지 모드를 그대로 구현한다.
- 알림을 1초마다 갱신하지 않는다. 카운트다운은 시스템이 그린다.
- 신호를 내는 곳이 서비스 한 곳이다. 앱이 화면에 있을 때와 없을 때 같은 코드가 신호를 낸다.

### 동작 순서

1. 사용자가 앱에서 세트를 완료한다. 앱이 끝나는 시각을 저장하고 `startForegroundService()`를 부른다.
2. 서비스가 5초 안에 `startForeground()`를 부른다. 알림은 ongoing, 카운트다운, 버튼 3개, 승격 요청을 담는다. 알림 권한이 없어도 같은 순서로 시작한다. 알림만 보이지 않는다.
3. 서비스가 부분 wake lock을 잡는다.
4. 서비스가 끝나기 10초 전, 5초 전부터 1초마다, 끝나는 순간에 신호를 낸다. 신호마다 방해 금지 상태를 읽고 꺼져 있으면 벨소리 모드를 읽는다.
5. 버튼이나 앱 안의 휴식 바에서 시간을 바꾸면 끝나는 시각을 다시 저장하고 알림의 `when`을 갱신한다.
6. 끝나거나 건너뛰면 wake lock을 놓고 서비스를 멈춘다. 끝난 경우에만 종료 알림을 띄운다.
7. 앱이 화면에 보이는 동안에도 같은 서비스가 돈다. 앱 안의 휴식 바는 저장된 끝나는 시각을 보고 그린다.

### 권한과 매니페스트 선언

| 선언 | 추가된 버전 | 보호 수준 | 쓰는 곳 |
|---|---|---|---|
| `android.permission.FOREGROUND_SERVICE` | API 28 | normal | 포그라운드 서비스 |
| `android.permission.FOREGROUND_SERVICE_SPECIAL_USE` | API 34 | normal, appop, instant | 서비스 종류 `specialUse` |
| `android.permission.POST_NOTIFICATIONS` | API 33 | dangerous(런타임) | 알림 |
| `android.permission.POST_PROMOTED_NOTIFICATIONS` | 36.1 | normal, appops | Live Updates |
| `android.permission.WAKE_LOCK` | API 1 | normal | 부분 wake lock |
| `android.permission.VIBRATE` | API 1 | normal | 진동 |

보호 수준과 추가된 버전은 [Manifest.permission][ref-perm]에서 확인했다(문서). 사용자에게 묻는 것은 `POST_NOTIFICATIONS` 하나다. 휴식 바의 '알림 켜기'를 눌렀을 때만 묻는다.

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<uses-permission android:name="android.permission.POST_PROMOTED_NOTIFICATIONS" />
<uses-permission android:name="android.permission.WAKE_LOCK" />
<uses-permission android:name="android.permission.VIBRATE" />

<application>
    <service
        android:name=".rest.RestTimerService"
        android:exported="false"
        android:foregroundServiceType="specialUse">
        <property
            android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
            android:value="Workout rest timer and timed-set timer that play countdown cues while the app is in the background" />
    </service>
    <receiver
        android:name=".rest.RestTimerActionReceiver"
        android:exported="false" />
    <receiver
        android:name=".rest.ForgottenWorkoutReceiver"
        android:exported="false" />
</application>
```

클래스 이름은 예시다. 서비스 선언 형식은 [포그라운드 서비스 선언][fgs-declare]과 [포그라운드 서비스 종류][fgs-types]를 따랐다(문서).

선언하지 않는 것

| 권한 | 이유 |
|---|---|
| `SCHEDULE_EXACT_ALARM`, `USE_EXACT_ALARM` | 타이머가 서비스 안에서 돈다. '알람 및 리마인더' 권한은 받지 않기로 했다. 끝내기를 잊은 운동은 부정확한 알람으로 알린다(#255) |
| `RECEIVE_BOOT_COMPLETED` | 재부팅 뒤 휴식과 끝내기를 잊은 운동의 알람을 되살리지 않는다 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 배터리 최적화 예외를 요청하지 않는다 |
| `FOREGROUND_SERVICE_HEALTH`, `ACTIVITY_RECOGNITION`, `HIGH_SAMPLING_RATE_SENSORS` | `health` 종류를 쓰지 않는다 |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | `mediaPlayback` 종류를 쓰지 않는다 |
| `ACCESS_NOTIFICATION_POLICY` | 방해 금지 상태를 읽기만 하고 바꾸지 않는다 |

### 구현 이슈(#26)가 따를 순서

1. 타이머 상태. 끝나는 시각 저장, 10초씩 늘리기와 줄이기, 건너뛰기, 신호 시각 계산을 안드로이드와 무관한 코드로 만들고 단위 테스트를 붙인다. 휴식이 10초보다 짧을 때와 시간을 줄여 신호 시각이 이미 지났을 때의 규칙을 여기서 정한다.
2. 앱 안의 휴식 바(REST-02)를 이 상태에 연결한다.
3. 매니페스트 선언, 알림 채널, 서비스 뼈대. 5초 규칙, 종류 값(API 34 이상만 `specialUse`), 카운트다운 알림, `FOREGROUND_SERVICE_IMMEDIATE`.
4. wake lock과 신호. 방해 금지 분기(켜져 있으면 신호 없음), 벨소리 모드 분기, 소리와 진동 재생.
5. 알림 버튼 3개와 종료 처리(서비스 중지, 종료 알림, 자동 삭제).
6. 알림 권한. 휴식 바의 '알림 켜기', 네 가지 상태, `notification_prompt_declined` 기록, 창을 닫기만 한 경우의 처리, 앱 설정 화면의 '알림 꺼짐' 표시와 켜는 버튼, 휴식 도중 허용했을 때 알림 다시 보내기.
7. Live Updates. 승격 요청, `canPostPromotedNotifications()` 확인, 사용자가 지운 알림을 다시 띄우지 않기.
8. 프로세스가 죽은 뒤 앱을 다시 열었을 때의 복원.
9. 에뮬레이터 확인. API 26, 32, 33, 34, 36, 37에서 "확인하지 못한 것"의 항목을 본다. Android 17에서는 `adb shell cmd audio set-hardening enable`로 제한을 켠다. `adb shell dumpsys audio`의 `mHardeningOverride`가 0이면 켜지지 않은 것이다. 켠 뒤 `AudioHardening` 로그가 찍히는지 본다(API 37.0 에뮬레이터, 2026-12-28 확인). 전에 여기 적었던 `set-enable-hardening`은 이 이미지에 없는 명령인데, 오류 없이 종료 코드 0으로 끝나고 제한은 켜지지 않는다(제한에 대한 문서: [백그라운드 오디오 강화][bg-audio]). Doze는 `adb shell dumpsys deviceidle force-idle`로 만든다(문서: [Doze][doze]). 확인한 것은 Android 버전과 함께 이 문서에 옮겨 적는다.

## 요구사항에 대한 결론

### 확인이 남은 항목 7번

앱이 화면에 없을 때 휴식 신호를 1초마다 내는 구현 방식은 이렇게 정한다.

- 종류가 `specialUse`인 포그라운드 서비스를 휴식 동안만 돌린다. 세트를 완료하는 순간 앱 화면에서 시작한다.
- 서비스가 부분 wake lock을 잡고 소리와 진동을 직접 낸다.
- 필요한 권한은 `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `WAKE_LOCK`, `VIBRATE`다. 알림용으로 `POST_NOTIFICATIONS`, `POST_PROMOTED_NOTIFICATIONS`를 더한다.
- 정확한 알람 권한('알람 및 리마인더')은 받지 않는다.

### 확인이 남은 항목 8번

Live Updates로 승격된 알림에 시간 조절과 건너뛰기 버튼을 붙인다. 공식 문서, 레퍼런스 예제, 공식 샘플이 모두 승격 알림에 액션을 붙이고 금지 조항도 없다. 버튼은 3개까지다. 승격된 카드에서의 실제 모습은 에뮬레이터로 확인한다.

### 요구사항대로 되지 않는 경우

2026-11-18 협의에서 아래 경우를 받아들이고 요구사항 문구를 고치기로 했다.

| 요구사항 | 되지 않는 경우 | 그때의 동작 |
|---|---|---|
| REST-07 | Android 16 이상이어도 기기가 승격하지 않는 경우. 사용자가 승격을 끈 경우, 제조사가 조건을 더 붙인 경우, 36.0 기기 | 같은 알림이 일반 알림으로 보인다. 남은 시간, 다음 세트, 버튼은 그대로다 |
| REST-06 | 휴식 중에 앱이 강제로 꺼진 경우. 작업 관리자 중지, 강제 종료, 배터리 "제한됨" 설정, 제조사 절전 기능 | 그 휴식의 남은 신호가 나오지 않는다. 앱을 다시 열면 저장된 시각으로 복원한다 |
| REST-06 | 기기가 Doze에 들어간 경우 | wake lock이 무시되어 신호가 늦거나 빠질 수 있다(추론). 몇 분짜리 휴식에서는 드물다고 본다 |
| REST-07, REST-08 | 알림이 꺼져 있는 경우. 아직 '알림 켜기'를 누르지 않았거나 거절한 경우 | 알림과 칩이 보이지 않는다. 타이머와 소리·진동은 동작한다(추론) |

### 요구사항 문서에 반영한 것

| ID | 바뀐 내용 |
|---|---|
| REST-02 | 시간을 늘리고 줄이는 폭이 10초다(#210 전에는 15초) |
| REST-03 | 기본값은 2분이고 종목마다 값 하나를 둔다 |
| REST-05 | 방해 금지 모드가 켜져 있으면 신호를 주지 않는다 |
| REST-06 | 휴식 중에 앱이 강제로 꺼지면 그 휴식의 남은 신호는 나오지 않는다 |
| REST-07 | 휴식 중 알림의 내용(남은 시간, 다음 세트, 버튼 3개)과 "기기가 알림을 승격하면 상태바 칩이 나온다"는 조건 |
| REST-08 | 승격되지 않는 기기에서는 같은 내용이 일반 알림으로 보이고 휴식이 끝나면 어느 기기에서나 일반 알림으로 알린다 |
| REST-09(새로 만듦) | 알림 권한은 휴식 바의 '알림 켜기'를 눌렀을 때만 묻는다. 거절하면 앱 설정 화면에서만 안내한다 |
| 확인이 남은 항목 7, 8 | 정한 내용으로 바꿨다 |

## 구현(#26)에서 정한 것

이 문서의 추천(포그라운드 서비스 `specialUse`, 부분 wake lock, 앱이 직접 내는 소리와 진동, 카운트다운 알림 하나에 승격 요청)을 그대로 따랐다. 문서가 #26에 미룬 것과 문서와 다르게 한 것을 적는다.

| 항목 | 정한 것 | 이유 |
|---|---|---|
| 끝나는 시각을 두는 곳 | 데이터베이스가 아니라 기기의 `SharedPreferences`(`rest/RestTimerStore`). 단조 시계와 벽시계 값을 함께 적고, 둘이 5초 넘게 어긋나면(재부팅) 벽시계를 믿는다 | "타이머의 운명"은 운동 기록과 같은 저장소를 추론으로 적었다. 휴식 상태는 기록이 아니고 백업에도 넣지 않으며(docs/architecture.md), 스키마를 바꾸지 않아도 된다. 운동 기록이 바로 저장되는 것은 그대로다 |
| 신호 시점 | 10, 5, 4, 3, 2, 1, 0초 전. 남은 시간이 정확히 그 시점이면 낸다. 시간을 바꾸거나 다시 시작하면 그때 남은 시간으로 다시 계산하고 지난 신호는 내지 않는다 | 이슈의 제안. 끝나는 시각 기준으로 매번 다시 계산해 오차가 쌓이지 않는다 |
| "−10초"로 0 이하가 될 때 | 건너뛰기와 같다. 끝 신호와 끝 알림이 없다 | 끝 신호 시점을 지나친 것이다(이슈의 제안) |
| 소리 | 앱이 만든 PCM을 `AudioTrack`으로 낸다(#207, 아래 "타이머 소리"). 처음에는 `ToneGenerator`의 내장 톤이었다. 용도는 미디어(`USAGE_MEDIA`)다(#214. 그 전에는 알림이었다) | 효과음 파일을 싣지 않는다. 이어폰으로 나고 미디어 음량을 따른다. 오디오 포커스는 요청하지 않는다 |
| 진동 | 10초 전 200ms, 카운트다운 80ms, 끝은 400ms 두 번. 용도는 알림 | 끝을 앞의 신호와 구분한다 |
| 끝 알림 | 채널 "휴식 끝"(중요도 높음, 채널 소리와 진동 없음). 저절로 지워지지 않고 밀어서 지울 수 있다(#171. 처음에는 5분 뒤 지웠다). 앱이 화면에 있을 때는 띄우지 않는다(바가 "0:00"을 보인다) | 다른 앱을 쓰는 중에도 화면 위에 잠깐 떠야 눈에 띈다. 소리와 진동은 앱의 끝 신호가 이미 냈다 |
| 알림 본문 | 휴식 바와 같은 "다음 벤치 프레스 60kg × 10". 몇 번째 세트인지는 적지 않는다 | 바와 알림의 글을 하나로 둔다. 이 문서의 "Android 8.0~15의 일반 알림" 표와 다르다 |
| 설정의 '알림 켜기' | Android 12L 이하이거나 권한은 있는데 알림이 꺼져 있으면 기기의 앱 알림 설정을 연다. 아니면 허용 창을 요청하고, 결과가 0.5초 안에 '닫음'으로 돌아오면 창이 뜨지 않은 것으로 보고 앱 알림 설정을 연다 | 시스템이 창을 띄웠는지 앱이 알 길이 없다 |
| 프로세스가 죽은 뒤 | 앱을 다시 열면(액티비티 `onStart`) 저장한 시각으로 바를 되살리고 서비스를 다시 띄운다. 이미 지났으면 되살리지 않는다 | "되살리는 방법"의 채택안 |

에뮬레이터에서 확인한 것(2026-11-20)

API 36.0(Android 16 첫 릴리스) 에뮬레이터

- 앱을 홈으로 내리고 화면을 끈 채(`input keyevent 26`) 신호가 10초 전, 5~1초 전, 끝에 1초 간격으로 났다(앱의 로그 시각으로 확인). 진동 모드에서는 진동이 용도 알림으로 실제 울렸다(`dumpsys vibrator_manager`). 소리는 에뮬레이터를 소리 없이 띄워 귀로 듣지 못했다.
- 알림 권한이 없을 때 서비스가 시작되고 신호가 났다. 알림은 보이지 않았다.
- 휴식 바의 '알림 켜기' → 시스템 허용 창 → "허용 안 함" 뒤 버튼이 사라지고 설정에 '알림 꺼짐' 행이 보였다. 설정의 '알림 켜기' → 허용 창 → "허용" 뒤 행이 사라졌다.
- 휴식 중 알림에 "휴식 중", 다음 세트, 카운트다운, 버튼 셋이 보였고 알림의 "−15초"가 남은 시간을 줄였다. 끝나면 휴식 중 알림이 지워지고 "휴식 끝" 알림이 떴다.
- 이 에뮬레이터(36.0)에서는 승격되지 않아 상태바 칩이 나오지 않았다. 승격 요청 API가 36.1에 추가됐기 때문으로 본다. 36.1 이상 이미지가 없어 칩은 확인하지 못했다.
- 최근 앱 목록에서 앱을 지워도(모두 지우기) 프로세스와 서비스가 남아 신호와 끝 알림이 났다.
- 휴식 중에 프로세스를 죽이면(`kill -9`) 알림이 사라졌다. 다시 열자 바가 저장한 끝나는 시각대로 남은 시간을 보였고 서비스와 알림이 다시 떴으며 끝 신호가 났다.

API 26 에뮬레이터

- '알림 켜기' 버튼이 없다. 휴식 중 알림(서비스 종류 0으로 시작)과 끝 알림이 일반 알림으로 왔다. 화면을 끈 채 신호가 제때 났다.

### 실기기에서 진행 알림이 남은 문제(#69, 2026-11-21)

삼성 기기(Android 17)에서 두 가지를 겪었다.

1. 화면을 켠 채 앱만 내린 경우 신호와 끝 알림은 제때 왔지만, 서비스가 멈춘 뒤에도 휴식 중 알림(id=1, `ONGOING|NO_CLEAR|FOREGROUND_SERVICE|PROMOTED_ONGOING`)이 남았다. 사용자가 지울 수 없었다.
2. 화면을 끄고 잠근 경우 신호 로그가 한 줄도 없었고 끝 알림도 없었다. 끝나는 시각 뒤 서비스는 없었고 휴식 중 알림은 남았다.

찾은 것

- 서비스는 `stopSelf()`를 부른 뒤에도 `onDestroy()`가 올 때까지 상태를 계속 보며 휴식 중 알림을 `notify()`로 고칠 수 있었다. 그 사이에 상태가 바뀌면(새 휴식, 알림 다시 보내기) 멈춘 서비스가 알림을 다시 올렸다. Robolectric 테스트로 재현했다(`RestTimerServiceTest`).
- 남은 알림을 지우는 곳이 서비스의 `stopForeground()` 하나뿐이었다. 시스템이 지우지 못하면(프로세스가 죽거나, 시스템이 서비스를 포그라운드에서 내린 경우 등) 끝까지 남았다.
- 실기기에서 알림이 남은 정확한 경로는 확인하지 못했다. 에뮬레이터(API 36)에서는 고치기 전 코드로도 알림이 남지 않았다. `FOREGROUND_SERVICE` 표시가 붙은 채 남았으므로 시스템 쪽의 순서 문제(포그라운드 알림의 게시와 취소가 각각 비동기로 처리됨)일 수 있다(추론).

고친 것

- 서비스가 멈추기로 하면 상태를 보던 작업을 먼저 끊고, wake lock을 놓고, 포그라운드를 내린 뒤 앱이 알림을 직접 지운다. 멈춘 뒤에는 알림을 고치지 않는다.
- 서비스를 시작하자마자 같은 알림을 `notify()`로 한 번 더 보내던 것을 없앴다. `startForeground()`가 올린 알림과 같다.
- `stopSelfResult(startId)`로 멈춘다. 멈추는 사이에 새 휴식의 시작 요청이 와 있으면 서비스가 이어서 돈다.
- 휴식이 없고 서비스도 없는데 휴식 중 알림이 남아 있으면 지운다. 서비스가 끝나고 1초 뒤, 휴식이 없어질 때(서비스가 이미 없으면), 프로세스가 새로 떴을 때 확인한다. `FOREGROUND_SERVICE` 표시가 남은 알림은 같은 ID의 일반 알림으로 바꾼 뒤 지운다. 앱이 그 표시가 붙은 알림을 지우지 못할 수 있어서다(추론). 남아 있던 알림의 표시는 로그로 남긴다.
- 기기에서 원인을 볼 수 있게 로그(`adb logcat -s RestTimer`)를 늘렸다. 서비스 시작과 끝, 멈춤 요청, wake lock을 잡은 때, 지난 프로세스가 끝난 이유(API 30 이상, `ApplicationExitInfo`의 시각·이유 코드·설명).

화면이 꺼진 동안 신호가 오지 않은 문제(확인 중)

에뮬레이터(API 36, 2026-11-21)에서 확인한 것

- 화면을 끄고 배터리를 뽑은 상태로 만들고 Doze를 강제로 깊은 단계까지 넣어도(`dumpsys deviceidle force-idle`) 30초 휴식의 신호가 1초 간격으로 제때 났고 끝 알림이 왔다. 포그라운드 서비스가 잡은 wake lock은 Doze에서도 유지된다(AOSP 동작으로 본다. 에뮬레이터는 CPU가 실제로 잠들지 않으므로 기기와 다를 수 있다).
- 배터리 사용을 "제한됨"과 같게 만들면(`cmd appops set <패키지> RUN_ANY_IN_BACKGROUND ignore`) 앱이 화면에서 내려가자마자 시스템이 서비스를 포그라운드에서 내렸다(`dumpsys activity services`의 `isForeground=false`). 알림의 `FOREGROUND_SERVICE` 표시도 빠졌다. 이 상태에서 첫 신호음에 `AudioHardening background playback would be muted ... level: partial` 로그가 찍혔다. 신호 로그는 에뮬레이터에서 제때 났다.
- 포그라운드에서 내려간 서비스는 Doze에서 wake lock을 잃고, 프로세스가 캐시 상태로 내려가면 얼거나 종료될 수 있다(추론). 실기기에서 신호 로그가 하나도 없고 서비스가 사라진 것과 맞는다. 제조사 절전 기능(삼성의 "절전 앱"·"사용하지 않는 앱 절전" 등)이 같은 결과를 내는지는 확인하지 못했다.

실기기에서 볼 것

- 휴식 중 화면을 끈 상태에서 `dumpsys activity services <패키지>`의 `isForeground`, `dumpsys power`의 `NextSet:RestTimer` wake lock, `am get-standby-bucket <패키지>`, `cmd appops get <패키지> RUN_ANY_IN_BACKGROUND`.
- 다음에 앱을 열 때 `RestTimer` 로그의 "지난 프로세스 종료" 줄(휴식 중 프로세스가 죽었는지와 그 이유).

정확한 알람으로 끝 시각을 따로 거는 방안(정하지 않음)

- `setExactAndAllowWhileIdle()`과 `setAlarmClock()`은 API 31부터 `SCHEDULE_EXACT_ALARM`(사용자가 '알람 및 리마인더'에서 켬)이나 API 33부터 `USE_EXACT_ALARM`(설치할 때 받음, Play 정책 대상)이 있어야 한다(문서: [알람 예약][alarms]). 2026-11-18 협의에서 '알람 및 리마인더' 권한은 받지 않기로 했다. `USE_EXACT_ALARM`을 쓸지는 소유자가 정한다. 이 PR은 새 권한을 더하지 않는다.
- 권한 없이 쓰는 `OnAlarmListener`의 `setExact()`는 Doze에서 미뤄지고 프로세스가 죽으면 함께 사라진다. 프로세스가 얼거나 죽는 경우를 막지 못한다.
- 정확한 알람이 프로세스를 깨워도 Android 17에서는 포그라운드 서비스 없이 백그라운드 소리가 막힌다(위 "방식 비교" B). 알람만으로는 끝 알림은 띄워도 신호음은 보장하지 못한다(추론).

### 삼성 기기에서 상태바 칩이 보이지 않은 문제(#70, 2026-11-21)

삼성 기기(Android 17, One UI)에서 휴식 중 알림이 시스템 목록에 `ONGOING_EVENT|ONLY_ALERT_ONCE|NO_CLEAR|FOREGROUND_SERVICE|PROMOTED_ONGOING|SILENT`, `category=stopwatch`, 버튼 3개로 올라왔다. 크로노미터 카운트다운(`setUsesChronometer`, `setChronometerCountDown`, `setShowWhen`)도 켜져 있었다. 그런데 상태 표시줄에는 남은 시간 칩이 없고 알림이 있다는 점 표시만 있었다.

결론: 앱 쪽 승격 조건은 모두 맞는다. 칩이 없는 것은 One UI가 승격된 알림을 AOSP 방식의 상태바 칩으로 그리지 않고, 자기 "실시간 알림"(Now bar와 상태 표시줄의 알약 모양 표시)으로 보여 주는 앱을 따로 고르기 때문으로 본다(추론, 아래 근거). 앱 코드로 고칠 것은 찾지 못했다.

근거

- `FLAG_PROMOTED_ONGOING`은 "`hasPromotableCharacteristics()`를 만족하고 사용자가 그 앱의 기능을 끄지 않았을 때" 시스템이 세우는 표시다(문서: [Notification][ref-notif], 2026-11-21 읽음). 기기가 이 표시를 붙였으므로 Android 플랫폼은 이 알림을 승격했고 `canPostPromotedNotifications()`도 true였다고 본다(추론).
- Live Updates 문서의 승격 조건(표준·`BigTextStyle`·`CallStyle`·`ProgressStyle`·`MetricStyle`, `POST_PROMOTED_NOTIFICATIONS` 선언, 승격 요청, ongoing, `contentTitle`, 커스텀 뷰 없음, 그룹 요약 아님, 색 채움 아님, 채널 중요도가 `IMPORTANCE_MIN` 아님)을 휴식 중 알림이 모두 지킨다. `RestNotificationsTest`가 조건을 하나씩 보고, 플랫폼의 판정 `hasPromotableCharacteristics()`도 SDK 37에서 true인지 본다(문서: [Live Updates][live], 2026-11-21 읽음).
- 같은 문서는 "제조사(OEM)가 Live Update 자격에 기준을 더 둘 수 있으니 각 제조사 문서를 보라"고 적는다(문서: [Live Updates][live]).
- 칩 내용은 문서대로다. `setShortCriticalText()`가 없으면 `when`을 쓰고, 크로노미터를 켜면 양수인 동안 칩에 타이머가 보인다. 남은 시간이 0보다 크므로 AOSP 칩이라면 글자가 보여야 한다(문서: [Live Updates][live]).
- 삼성 공식 도움말은 "실시간 알림"을 스톱워치나 녹음처럼 바로 볼 일이 있는 알림으로 소개하고, 앱마다 켜는 곳을 `Settings > Lock screen and AOD > Now bar > View more`의 앱별 스위치로 적는다(영문 도움말의 메뉴 이름. 한국어 메뉴 이름은 기기에서 확인한다). 상태 표시줄의 새 알림 표시 방식(점, 아이콘, 카드)은 `Settings > Lock screen and AOD > Notification style`에서 고른다(삼성: [Galaxy 알림 설정][samsung-notif], 2026-11-21 읽음). 기기에서 본 "점 표시"는 이 설정의 "점"으로 보인다(추론).
- 삼성 개발자 문서는 찾지 못했다. 제3자 글은 One UI 7까지 실시간 알림이 삼성 허용 목록(패키지 이름 기준)에 든 앱과 미디어 재생 앱에만 열려 있었고, One UI 8 이후에도 Android Live Updates는 삼성 앱에만 열려 있어 다른 앱은 개발자 옵션을 켜야 보인다고 적는다(제3자: [akexorcist][akex-now-bar], 2026-06-16 갱신, 2026-11-21 읽음). One UI 8 베타에서 개발자 옵션 "모든 앱의 실시간 알림"(Live notifications for all apps)을 켜자 다른 앱의 Live Update가 상태 표시줄과 Now bar에 나왔다는 보도가 있다(제3자: [Android Authority][aa-oneui8], 2025-07-03, 2026-11-21 읽음). 정식판에서 이 옵션이 어디로 갔는지는 보도마다 다르다.

앱이 할 수 있는 일

- 승격 조건은 이미 다 맞으므로 알림을 바꿔 얻을 것이 없다. `ProgressStyle`로 바꾸거나 `setShortCriticalText()`를 넣어도 플랫폼 판정은 같다(추론). `setShortCriticalText()`는 크로노미터보다 우선하므로 넣지 않는다(위 "상태바 칩에 카운트다운 띄우기").
- 삼성 고유의 알림 extras(`android.ongoingActivityNoti.*`)와 매니페스트 메타데이터로 실시간 알림을 만드는 방법이 제3자 글에 있으나, 삼성 허용 목록에 들어야 동작한다고 한다(제3자: [akexorcist][akex-now-bar]). 공식 문서가 없고 삼성에 신청해야 하므로 쓰지 않는다.
- 새 권한은 필요 없다. 알림을 바꾸는 데 `INTERNET`도 쓰지 않는다(인터넷 권한은 새 버전 확인에만 쓴다, DATA-02).

설정 화면 안내

- 넣지 않는다. Android 쪽 승격 허용(`canPostPromotedNotifications()`)은 기기에서 이미 켜져 있었다(`PROMOTED_ONGOING` 표시). 삼성의 앱별 실시간 알림 스위치는 앱이 바로 열 수 있는 공식 화면 액션이 없고, 이 앱이 그 목록에 나오는지도 아직 모른다. 실기기에서 목록에 나오고 켜면 칩이 보인다는 것을 확인한 뒤 다시 정한다.
- 사용자가 Android 승격을 끈 기기(`canPostPromotedNotifications()`가 false)를 안내할지도 같은 때 정한다. 끄는 것은 사용자의 선택이고 알림 자체는 일반 알림으로 그대로 보인다(REST-08).

Robolectric에서 알게 된 것

- Robolectric 4.18의 SDK 36 이미지에서는 `hasPromotableCharacteristics()`가 이 알림에 false를 돌려준다. 그 이미지의 구현은 색 채움(`isColorizedRequested()`)을 요구하는 Android 16 초기 판정이다. SDK 37 이미지의 구현은 문서의 조건(승격 요청, ongoing, 제목, 허용 스타일, 그룹 요약 아님, 커스텀 뷰 없음, 색 채움 아님)과 같다. 그래서 이 판정을 보는 테스트 하나만 `@Config(sdk = [37])`로 돌린다(`javap`로 두 이미지의 `Notification` 바이트코드를 읽어 확인).

실기기에서 볼 것

- `dumpsys notification`에서 이 앱의 휴식 중 알림에 `PROMOTED_ONGOING`이 붙는지(붙었다, 2026-11-21).
- `Settings > Lock screen and AOD > Now bar > View more`(잠금 화면 설정의 Now bar)의 앱 목록에 이 앱이 있는지, 있으면 켰을 때 상태 표시줄이나 Now bar에 남은 시간이 보이는지.
- `설정 > 애플리케이션 > (이 앱) > 알림`에 실시간 알림이나 승격 관련 스위치가 있는지.
- 개발자 옵션에 "모든 앱의 실시간 알림"과 비슷한 항목이 있는지, 켰을 때 칩이 보이는지(개발자 옵션은 일반 사용자 안내에 쓰지 않는다. 원인을 가르는 데만 쓴다).

## 세트 타이머(#114)

시간 종목의 세트 타이머(LOG-18, LOG-19)는 휴식 타이머의 장치를 함께 쓴다. 새 권한은 없다.

- 같은 포그라운드 서비스(`RestTimerService`, `specialUse`)가 휴식 중이거나 세트 타이머가 도는 동안 떠 있다. 둘 다 없으면 스스로 멈춘다. 매니페스트의 `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` 설명에 세트 타이머를 더했다.
- 서비스는 시작 버튼을 누를 때(앱이 보일 때) 띄운다. 휴식이 없으면 같은 알림 자리(ID와 채널)에 "세트 타이머"와 남은 시간 카운트다운만 보인다. 버튼은 없다. 세트 타이머가 0이 되어 휴식이 시작되면 휴식 중 알림으로 바뀐다.
- 휴식 중에 화면에서 시작하면 휴식을 신호 없이 끝내고 휴식 끝 알림도 지운다(#205). 두 타이머의 카운트다운 소리가 겹치지 않게 하려는 것이다. 순서와 결과는 알림의 '타이머 시작'(아래 "알림에서 세트 완료")과 같다. 세트 타이머를 먼저 시작하므로 서비스는 멈추지 않고 알림이 세트 타이머로 바뀐다. 세트 타이머를 멈춰도 끝낸 휴식은 되살리지 않는다.
- wake lock의 제한 시간은 휴식의 10분과 세트 시간 가운데 긴 쪽에 1분을 더한다. 세트 시간은 숫자판의 최대(59:59)를 넘지 않는다.
- 신호 시각은 휴식과 같은 방식으로 끝나는 시각에서 매번 다시 계산한다(`SetTimerEngine`). 남은 시간 알림(SET-04), 5·4·3·2·1초 전의 카운트다운, 끝 신호다(#192). 카운트다운 시점은 휴식의 것(`RestTimerRules`)을 그대로 쓴다. 알림 시점이 5초면 카운트다운의 첫 신호와 겹치므로 한 번만 낸다. "끄기"는 남은 시간 알림만 끈다. 세트가 5초 이하면 남은 초부터 센다.
- 낼 신호는 세트 시간으로 정한다. 시작한 뒤 신호를 세기까지 몇 ms가 걸려도 3초 세트의 3초 신호가 빠지지 않는다. 늦게 깨어나 다음 신호의 시각도 지났으면 앞의 신호는 버려 밀린 신호가 한꺼번에 나지 않는다. 끝 신호는 늦어도 낸다(#192).
- 소리·진동·방해 금지 판정은 휴식 신호(REST-05)와 같다. 소리와 진동의 모양도 휴식과 같다(#192, #207). 남은 시간 알림은 휴식 10초 전, 카운트다운은 휴식의 카운트다운, 끝은 휴식의 끝 신호를 쓴다. 짧은 소리가 나는 도중 타이머가 없어지면 그 타이머의 소리만 멈춘다(아래 "타이머 소리").
- 0이 되면 끝 신호를 내고 저장소에서 그 세트를 완료한 뒤 휴식을 시작한다(`SetTimerCompletion`). 화면이 없어도 같은 길로 완료한다. 휴식 규칙은 화면에서 완료할 때와 같다.
- 상태는 저장하지 않는다. 세는 도중 프로세스가 죽으면 타이머는 없어지고 세트는 미완료로 남는다. 앱을 다시 열어도 되살리지 않는다(#114 결정).

## 알림에서 세트 완료(#158, 2026-12-08)

휴대폰 잠금을 풀지 않고 기구 앞에서 다음 세트를 처리하려는 요청이다. 이슈의 "진행 결정"대로 했다. 실기기 확인은 머지 뒤 소유자가 한다.

### 버튼

| 알림 | 버튼 |
|---|---|
| 휴식 중 | +10초, 건너뛰기, 세트 완료 |
| 휴식 중, 다음 세트가 시간 종목 | +10초, 건너뛰기, 타이머 시작 |
| 휴식 끝 | 세트 완료(시간 종목은 타이머 시작) 하나 |
| 모든 세트 완료(#171) | 운동 끝내기 하나. 루틴과 달라진 운동이면 없음(알림을 누르면 앱에서 묻는다) |
| 운동 완료(#171) | 없음. 누르면 그 운동의 요약이 열린다 |
| 다음 세트의 값이 비었음, 시간 종목인데 시간이 0, 남은 세트 없음, 운동이 없거나 끝남 | 셋째 버튼(휴식 끝 알림은 버튼) 없음 |

- 알림은 버튼을 3개까지 보이므로 −10초는 앱 안의 휴식 바에만 남긴다.
- 알림에서는 값을 고치지 않는다. 다음 세트(LOG-06. 고르는 순서는 #171에서 바꿨다)를 저장된 값, 곧 미리 채운 값이나 앱에서 고친 값 그대로 완료한다.
- 다음 세트 줄은 "다음 벤치 프레스 3/5세트 · 60kg × 10회"처럼 몇 번째 세트인지와 값까지 적는다. 무엇이 완료될지 알 수 있게 하려는 것이다. 값이 없으면 "다음 벤치 프레스 3/5세트"까지다.

### 구현

- 알림의 다음 세트는 화면이 아니라 저장소에서 읽는다. `AppContainer.restNextSet`이 휴식 중인 운동을 저장소에서 따라가 `Workout.notificationNextSet()`(domain)으로 다음 세트와 버튼 종류를 정한다. 서비스는 이 값이 바뀔 때마다 휴식 중 알림을 고치고, 끝 알림도 끝나는 순간의 값을 쓴다. 그래서 앱이 화면에 없어도 알림이 다음 세트로 바뀐다. 앱 안의 휴식 바는 전처럼 화면이 알려 준 글(`RestTimerState.nextSet`)을 쓴다.
- 버튼의 `PendingIntent`(`FLAG_IMMUTABLE`)에 운동과 세트 ID를 담는다. 리시버는 그 세트만 다룬다. 그 사이 앱에서 완료했거나 지웠거나 운동을 끝냈으면 아무것도 하지 않는다. 알림을 고칠 때마다 담은 값을 새로 바꾼다(`FLAG_UPDATE_CURRENT`).
- 리시버(`RestTimerActionReceiver`)는 저장소를 읽고 써야 해서 `goAsync()`로 붙잡고 앱 범위 코루틴에서 `NotificationSetActions`를 부른다. 화면은 열지 않는다.
- 완료는 세트 타이머와 같은 `SetCompleter`(domain)가 한다. 저장소에서 그 세트를 완료하고(최고 기록 판정은 저장소가 한다, LOG-14), 완료하지 않은 다른 세트가 있으면 종목의 휴식 시간(없으면 기본값)으로 휴식을 새로 시작하고, 없으면(운동의 마지막 세트) 휴식을 끝낸다. 화면에서 완료할 때의 규칙(`restSecondsToStart`)과 같다. `SetTimerCompletion`은 이것을 감싼다.
- '타이머 시작'은 세트 타이머를 입력 칸의 시간으로 시작한 뒤 휴식을 끝내고 휴식 끝 알림도 지운다. 순서를 거꾸로 하면 서비스가 휴식도 세트 타이머도 없다고 보고 멈출 수 있다. 알림 자리에는 세트 타이머 알림이 보이고, 0이 되면 세트 타이머가 세트를 완료하고 다음 휴식을 시작한다(LOG-18).
- 앱이 떠 있으면 화면은 저장소를 따라 바로 바뀐다. 화면 밖에서 세트가 완료되면 펼친 세트가 다음 세트로 가고 목록도 따라 움직인다(LOG-21). 숫자판을 열어 고치는 중이면 그대로 둔다.
- 휴식 중 알림의 버튼을 누를 때는 서비스가 이미 돈다. 휴식 끝 알림의 '세트 완료'는 서비스가 멈춘 뒤라 리시버에서 `startForegroundService()`를 다시 부른다. 알림 버튼을 누른 것은 백그라운드에서 포그라운드 서비스를 시작해도 되는 예외에 든다(문서: [백그라운드 시작 제한][fgs-bg]의 "사용자가 알림 등 앱과 관련된 UI 요소에서 동작한 경우"). 시작하지 못하면 전처럼 로그만 남기고 앱 안의 타이머는 돈다.
- 이렇게 다시 띄운 서비스는 첫 알림을 올릴 때 아직 다음 세트를 저장소에서 읽어 오지 못했을 수 있다. 서비스는 마지막으로 올린 내용과 다를 때만 알림을 고치므로, 다음 세트가 늦게 도착해도 알림에 다음 세트와 버튼이 붙는다(`RestTimerServiceNextSetTest`).

### 확인

- 에뮬레이터(API 36.1)에서 앱을 홈으로 보낸 채 알림 창과 잠금 화면의 버튼으로 확인했다. 결과는 #158의 PR에 적는다.
- 휴식 중 알림은 조용한 채널이라 에뮬레이터 기본 설정의 잠금 화면에는 보이지 않았다(#158 전과 같다). 휴식 끝 알림은 잠금 화면에 보이고 '세트 완료'가 잠금 화면에서 눌렸다.
- 실기기(삼성, Android 17)의 잠금 화면에서 잠금을 풀지 않고 눌리는지, 휴식 끝 알림의 버튼으로 서비스가 다시 뜨는지는 소유자가 확인한다.

## 휴식 끝 알림에서 이어 가기(#171, 2026-12-15)

앱을 열지 않고 알림 창만 내려서 다음 진행을 처리하고 싶다는 요청이다. 이슈의 결정(제안안 모두 채택)대로 했다. 휴식 중 알림의 모양과 버튼(#155, #158)은 그대로다. 실기기 확인은 머지 뒤 소유자가 한다.

### 휴식 끝 알림

| 항목 | 정한 것 |
|---|---|
| 제목 | 방금 끝낸 세트, 곧 휴식을 시작한 세트. "벤치 프레스 2/5세트 완료 · 휴식 끝". 그 세트를 지웠으면 "휴식 끝" |
| 다음 세트 줄 | 같은 종목이면 전처럼 "다음 벤치 프레스 3/5세트 · 60kg × 10회". 끝낸 세트와 다른 종목이면 "다음 종목 스쿼트 1/4세트 · 80kg × 8회" |
| 지우는 때 | 저절로 지우지 않는다. 다음 세트를 완료하면(알림 버튼이든 앱이든, 휴식이 새로 시작되며), 앱을 열면, 운동을 끝내거나 버리면 앱이 지운다. 사용자가 밀어서 지울 수 있다 |
| 띄우는 때 | 휴식이 끝났을 때 앱이 화면에 없으면. 앱을 띄운 채 화면이 꺼지면 액티비티가 `onStop`을 받아 화면에 없는 것으로 본다(`RestDoneTimingTest`). 휴식 중 알림의 '건너뛰기' 뒤에도 신호 없이 같은 알림을 띄운다 |

- 끝낸 세트와 다음 세트는 저장소에서 읽는다. `AppContainer.restNotice`가 휴식(운동과 세트)을 따라 저장소의 운동을 보고 `Workout.restNotice()`(domain)로 만든다. 휴식 중 알림은 그중 다음 세트(`restNextSet`)만 쓴다.
- 끝 알림과 "모든 세트 완료"는 같은 알림 ID(`DONE_ID`)와 채널("휴식 끝")을 쓴다. 한 번에 하나만 보인다.
- "운동 완료"는 같은 채널에 다른 ID(`FINISHED_ID`)로 띄우고, 띄울 때 "모든 세트 완료"를 지운다. 운동이 끝나면 백 스택에 남은 운동 화면이 그것을 보고 휴식을 정리하며(`onExit`) 끝 알림 자리를 지우기 때문이다. 같은 ID였을 때 에뮬레이터에서 "운동 완료"가 뜨자마자 지워졌다. 누르거나 밀면 지워지고, 앱이 화면에 나와도(`onAppVisible`) 지운다. 남겨 두면 다음 운동의 휴식 끝 알림과 한 묶음으로 접혀 그 알림의 '세트 완료'가 두 번 펼쳐야 보였다(검증에서 찾음). 휴식을 정리할 때(`cancelDone`)는 지우지 않는다.

### 다음 세트를 고르는 순서

"보통은 순서대로 다음으로 넘어가되, 남아 있는 세트가 있으면 그 세트로 넘어간다"(소유자 요청). `Workout.nextSet()`(domain) 한 곳에서 정하고 알림(`notificationNextSet()`, `SetCompleter`), 앱의 펼친 다음 세트(LOG-06), 완료 뒤 스크롤(LOG-21)이 모두 이것을 쓴다.

- 기준 세트 뒤에서 순서대로(종목 순서 → 세트 순서) 완료하지 않은 첫 세트를 고른다. 뒤에 없으면 앞으로 돌아가 남겨 둔 세트를 고른다. 남은 세트가 없으면 "모든 세트 완료"다.
- 기준 세트는 가장 나중에 완료한 세트다(완료 시각, 같으면 순서상 뒤). 세트를 완료하면 그 세트로 휴식이 시작되므로 휴식을 시작한 세트(`RestTimerState.setId`)와 같다. 휴식 상태가 아니라 저장된 완료 시각으로 정한 것은 휴식이 끝난 뒤(휴식 상태가 지워진 뒤)와 앱을 다시 연 뒤에도 알림과 앱이 같은 세트를 가리키게 하려는 것이다(이 PR의 판단). 그래서 이슈가 적은 "앱을 다시 연 직후에는 위에서부터"와 달리 앱을 다시 열어도 순서가 이어진다. 완료한 세트가 없으면(운동 시작 직후) 위에서부터다.
- 예: 벤치 1·2 완료, 3 남김 → 스쿼트 1 완료 → 다음 스쿼트 2 → … → 스쿼트 마지막 완료 → 다음 벤치 3 → 완료 → 모든 세트 완료.

### 운동 끝내기

- 알림에서 운동의 마지막 세트를 완료하면(세트 타이머가 화면 밖에서 마지막 세트를 완료해도) "모든 세트 완료" 알림을 남긴다. 제목 "가슴 루틴 모든 세트 완료"(빈 운동이면 "빈 운동 모든 세트 완료"), 본문 "운동 시간 52분 · 16세트".
- 두 단계다. 마지막 '세트 완료'로는 끝내지 않고, 이 알림의 '운동 끝내기'로 끝낸다. 잘못 눌러 운동이 끝나는 일을 막는다.
- '운동 끝내기'는 리시버가 `NotificationSetActions.finishWorkout()`으로 한다. 끝내기 로직은 운동 중 화면과 같은 `WorkoutFinisher`(domain)다. `WorkoutViewModel.finish()`에 있던 루틴 반영과 끝내기를 옮겼다(#158의 `SetCompleter`와 같은 방식).
- 알림에서 물을 수 없는 경우에는 버튼을 내지 않는다.
  - 루틴과 달라졌으면(`planRoutineUpdate()`가 null이 아니면, LOG-10) 버튼 없이, 알림을 누르면 앱의 운동 중 화면이 열려 끝내기 물음으로 이어진다.
  - 완료하지 않은 세트가 남아 있으면 "모든 세트 완료"가 아니므로 알림이 뜨지 않는다. 알림을 띄운 뒤 앱에서 세트를 더했다면 '운동 끝내기'를 눌러도 끝내지 않고 알림을 지운다.
- 끝내면 휴식과 세트 타이머를 정리하고 "운동 완료" 알림으로 바꾼다. 본문 "가슴 루틴 · 52분 · 16세트 · 최고 기록 2개"(최고 기록이 없으면 그 부분을 뺀다. 숫자는 요약과 같은 규칙). 누르면 그 운동의 요약(LOG-15)이 열린다. 요약의 "확인"과 뒤로 가기는 홈으로 간다.
- 남은 세트는 끝내는 트랜잭션 안에서 다시 확인한다(`WorkoutRepository.finishWorkoutIfAllDone`). 알림을 띄운 뒤 '운동 끝내기'를 누르기까지 앱에서 세트나 종목을 더했으면 끝내지 않고 알림을 지금 상태로 고친다. 루틴과 같은지는 그 앞에서 보므로, 앱에서 세트나 종목을 지우거나 종목 순서를 바꿔 루틴과 달라지는 경우는 이 확인 밖이다.
- 알림을 누르면 여는 화면은 `MainActivity`가 인텐트의 동작(`OPEN_SUMMARY`, `FINISH_WORKOUT`)과 운동 ID로 받아 홈 위에 연다(`openFromOutside`). 앱이 떠 있으면 `CLEAR_TOP`·`SINGLE_TOP`으로 같은 액티비티의 `onNewIntent`가 받는다. 끝내기 물음 요청은 상태 객체(`MutableState`)로 운동 화면에 넘겨 화면 안에서 읽고 비운다. 운동 화면이 이미 맨 위에 떠 있으면 Navigation3가 그 화면을 새 인자로 다시 그리지 않아, 값으로 넘기면 물음이 뜨지 않았다(검증에서 찾음).
- 앱 안에서 마지막 세트를 완료한 경우는 화면이 떠 있으므로 전처럼 앱에서 끝낸다.

## 알림 모양과 끝 소리(#155, 2026-12-08)

소유자가 실기기(삼성, Android 17)에서 두 가지를 알렸다. 알림 창에서 남은 시간이 잘 안 보이고, 휴식이 끝날 때 소리가 들리지 않았다. 이슈의 "진행 결정"대로 고쳤다.

### 알림 모양

- 휴식 중 알림과 세트 타이머 알림은 `NotificationCompat.DecoratedCustomViewStyle`에 커스텀 뷰 두 벌을 넣는다(`res/layout/notification_timer.xml` 접힌 모습, `notification_timer_big.xml` 펼친 모습). 시스템이 머리줄(아이콘, 앱 이름)과 버튼 줄을 그리고 앱은 가운데 칸만 그린다.
- 남은 시간은 `RemoteViews`의 `Chronometer` 카운트다운이다(`setChronometer`, `setChronometerCountDown`, API 24). 기준 시각은 단조 시계(`elapsedRealtime`)의 끝나는 시각이다. 시스템이 세므로 앱은 1초마다 알림을 고치지 않는다. 글자는 접힌 모습 30sp, 펼친 모습 48sp 굵게이고 라벨("휴식 중")보다 크다. 다음 세트는 그 아래 줄이다.
- 글자 모양은 `TextAppearance.Compat.Notification.Title`과 `TextAppearance.Compat.Notification`을 따라 시스템 알림의 밝음·어두움에 맞는다. 색을 앱이 정하지 않는다.
- 휴식이 끝나 "0:00"을 보이는 2초 동안(아래 "서비스를 2초 더 둔다")은 카운트다운 대신 "0:00" 글자를 보이고 버튼을 뺀다. 마지막 세트를 끝낸 세트 타이머의 2초도 같다. `Chronometer`는 멈춰도 그리는 순간의 시각으로 글자를 정해서 0이 지나면 "−00:01"이 보였다(#214 검증). 0이 된 뒤에 바꾸면 바뀐 알림이 그려지기까지 약 0.25초 동안 "−00:01"이 남았고, 0.5초 먼저 바꿔도 컴퓨터가 바쁠 때 한 번 0.3초쯤 남았다(API 36.1 에뮬레이터, 2026-12-28). 그래서 끝나기 1초 전에 알림을 한 번 더 올려 바꾼다(`RestTimerRules.NOTIFICATION_ZERO_LEAD_MILLIS`). 카운트다운도 이때부터 0초를 보이므로 보이는 값은 같다. 알림이 1초 넘게 늦게 그려지면 "−00:01"이 잠깐 보일 수 있다. 머리줄의 카운트다운도 같이 뺀다. 버튼은 휴식이 끝날 때까지 남는다.
- 버튼은 셋이다. #155 때는 −15초, +15초, 건너뛰기였고 #158에서 +15초, 건너뛰기, 세트 완료로 바꿨다. #210부터 늘리는 폭은 10초다. 버튼 목록은 `RestNotifications.restActions()` 한 곳에서 만든다.
- 제목, 본문(다음 세트), 머리줄의 카운트다운(`setWhen`, `setUsesChronometer`, `setChronometerCountDown`)은 그대로 둔다. 커스텀 뷰를 그리지 않는 곳(접근성 서비스가 읽는 글, 일부 잠금 화면, 연결한 시계 등)에서 표준 알림처럼 보이게 하려는 것이다(추론).

Live Updates와 부딪히는 점

- Live Updates 문서의 승격 조건에 "`customContentView`가 없다(`RemoteViews` 없음)"가 있다. 문서는 커스텀 알림이 Android 버전과 제조사마다 다르게 동작해 일관된 시험과 UX가 어렵기 때문이라고 적는다(문서: [Live Updates][live], 2026-12-08 읽음). 그래서 커스텀 뷰를 넣은 휴식 중 알림은 승격되지 않고 상태바 칩도 없다. `RestTimerNotificationViewTest`가 SDK 37에서 `hasPromotableCharacteristics()`가 false인 것을 확인한다.
- 남은 시간이 잘 보이는 것을 승격보다 앞에 두었다. 근거: 소유자의 삼성 기기에서는 승격 표시가 붙어도 칩이 나오지 않았고(#70), 사용자가 시간을 보는 곳은 알림 창뿐이다. 승격된 카드도 남은 시간은 머리줄의 작은 글자다(이슈 #155의 "지금 코드").
- 승격 요청(`setRequestPromotedOngoing(true)`)과 `POST_PROMOTED_NOTIFICATIONS` 선언은 그대로 둔다. 커스텀 뷰가 있으면 시스템이 요청을 무시할 뿐 알림은 일반 알림으로 보인다. 커스텀 뷰를 빼면 바로 다시 승격 조건을 갖춘다. 픽셀 등 칩이 나오는 기기에서 칩을 다시 원하면 커스텀 뷰를 빼는 것과 견줘 정한다.

### 타이머 소리

- 예전 끝 소리는 `ToneGenerator.TONE_PROP_BEEP2`(1200Hz 100ms 두 번, 약 0.3초)였다. 운동 중 음악이나 소음 속에서는 알아듣기 어렵다(이슈의 원인 후보 3).
- #155에서 앱이 만든 PCM(높아지는 짧은 소리 셋을 두 번, 약 1.8초)으로 바꿨다. #207에서 소유자가 후보를 듣고 아래 소리로 모두 바꾸면서 지웠다.
- 지금 소리는 셋이고 휴식과 세트 타이머가 함께 쓴다(#207, `rest/TimerTone.kt`). 모두 "톡" 치며 시작해 서서히 사라지는 한 음이다.

  | 신호 | 기본음 | 기본음의 감쇠 | 시작의 "톡" | 길이 | 끝을 닫는 구간 |
  |---|---|---|---|---|---|
  | 휴식 10초 전, 세트 타이머의 남은 시간 알림 | 1568Hz | 0.2초 | 6272Hz | 700ms | 233ms |
  | 카운트다운(5초 전부터 1초마다) | 1568Hz | 0.06초 | 6272Hz | 140ms | 46ms |
  | 끝 | 2093Hz | 0.36초 | 8372Hz | 1,300ms | 350ms |

- "톡"은 기본음의 네 배 높이이고 크기는 0.12배, 감쇠는 0.02초다. 감쇠는 `exp(-t / 감쇠)`다. 앞 2ms와 끝의 닫는 구간을 코사인 모양으로 여닫아 딸깍 소리를 막는다. 가장 큰 진폭은 16비트 최대값의 90%다. 효과음 파일을 싣지 않는다.
- 신호마다 `AudioTrack`(정적 모드)을 새로 만들어 내고, 소리 길이에 0.5초를 더한 뒤 놓는다. 카운트다운 소리는 0.14초라 다음 신호(1초 뒤) 전에 장치까지 놓는다. 앞뒤 신호가 장치를 함께 쓰지 않아 서로 끊지 않는다.
- 타이머가 없어지면(건너뛰기, 멈춤, 취소) 나고 있던 10초 전이나 카운트다운 소리를 멈춘다. 휴식 중에 세트 타이머를 시작해도 두 소리가 겹치지 않는다(#205). 장치를 바로 놓지 않고 음량을 0으로 내린다. 재생 중인 소리의 음량을 바꾸면 오디오 시스템이 한 번에 끊지 않고 이어서 줄인다(문서: [AOSP `Threads.cpp`][threads-cpp]의 `RAMP_VOLUME`, 2026-12-28 읽음. 실기기에서 딸깍거리지 않는지는 듣지 않았다).
- 끝 소리는 타이머가 없어져도 멈추지 않는다. 세트 타이머는 끝 신호 직후에, 휴식은 끝난 뒤 2초에 없어진다.
- 용도는 미디어(`USAGE_MEDIA`)다. `AppTonePlayer.USAGE` 한 곳에서 정한다(#214, 아래 "미디어 소리로 내기(#214)").

### 서비스를 2초 더 둔다

- Android 17은 보이는 액티비티도, `shortService`가 아닌 포그라운드 서비스도 없는 앱의 소리를 알림 없이 묵음으로 만든다. targetSdk 37이면 그 서비스에 WIU 권한도 있어야 한다. 영향받는 API에 `AudioTrack.write()`가 있다(문서: [백그라운드 오디오 강화][bg-audio], 2026-12-08 읽음).
- 지금까지 서비스는 휴식이 끝나는(`finished`) 순간 멈췄다. 끝 신호는 같은 순간에 나므로 앱이 화면에 없으면 끝 소리가 묵음될 수 있었다(추론, 이슈의 원인 후보 4와 같은 갈래). 이제 서비스는 휴식 상태가 지워질 때까지(끝난 뒤 2초, `FINISHED_DISPLAY_MILLIS`) 떠 있는다(`restServiceNeeded`). 끝 소리(1.3초)는 그 안에 끝난다. #207에서 소리가 짧아졌지만 2초는 "0:00"을 보이는 시간이기도 해서 그대로 둔다.

- 운동의 마지막 세트를 세트 타이머로 끝내면 휴식이 이어지지 않아 타이머가 끝 신호 직후 없어진다. v0.2.0까지는 서비스도 그때 멈췄다. 이제 서비스는 0이 되어 끝난 세트 타이머 뒤에도 2초 더 떠 있고, 알림은 "0:00"에 멈춘다(#214, `RestTimerService.waitForEndSound`). 이 2초는 안전장치다. 끝 소리가 실제로 끊긴 것을 보고 넣은 것이 아니다(아래 확인). 도중에 멈추거나 취소한 타이머에는 끝 소리가 없으므로 바로 멈춘다. 그 2초 안에 새 타이머가 시작되면 서비스는 이어서 돈다.
- 확인한 것(API 37.0 에뮬레이터, 백그라운드 소리 제한을 켬, 2026-12-28, 각각 1회)
  - 세트 타이머가 도는 중에 서비스를 강제로 멈추니 약 4.7초 뒤의 신호부터 묵음이 됐다. `AudioHardening background playback muted` 로그가 찍히고 녹음에서도 소리가 없었다.
  - v0.2.0에서 화면을 끈 채 마지막 세트를 세트 타이머로 끝내니 서비스는 끝 신호 0.09초 뒤에 멈췄지만 끝 소리는 끝까지 났다. 묵음 로그도 없었다.

### 첫 신호는 서비스가 뜬 뒤에 낸다(#206, 2026-12-29)

- 5초 이하 세트는 시작하자마자 첫 신호를 낸다. 앱 프로세스가 없을 때 알림의 '타이머 시작'으로 시작하면 이 신호가 서비스보다 먼저 나서 Android 17이 묵음으로 만들 수 있었다.
- 앱이 화면에 없으면 첫 신호는 서비스가 `startForeground()`를 부른 뒤에 낸다(`RestTimerService.foreground`, `SetTimerController`). 시작한 뒤 0.7초까지만 기다리고, 그래도 뜨지 않으면 그냥 낸다. 이번 타이머의 서비스 시작을 거절당했으면 기다리지 않는다. 앞 타이머가 거절당한 것은 보지 않는다(#231). 타이머를 시작하기 전에 앞의 거절을 잊고, 시작이 겹치면 한 번에 하나씩 한다(`SetTimerController.start`). 앱이 화면에 있으면 서비스가 없어도 소리가 나므로 기다리지 않는다.
- 끝나는 시각과 둘째 신호부터의 시각은 시작할 때 정한 그대로다. 늦어지는 것은 첫 신호뿐이다.
- 서비스는 휴식과 세트 타이머의 상태를 묶어 보는데, 메인 스레드가 알림을 올리는 사이 한 타이머가 다른 타이머로 이어지면 앞 타이머가 없어진 것을 먼저 받을 수 있다. 그러면 둘 다 없다고 보고 포그라운드를 내렸다가 새 시작 요청으로 다시 올렸다. 이제 멈추기 전에 두 타이머의 지금 상태를 직접 본다(`awaitBothTimersGone`).
- 확인한 것(API 37.2 에뮬레이터, 백그라운드 소리 제한을 켬, 2026-12-29). 프로세스를 끈 뒤 알림의 '타이머 시작'으로 3초 세트를 시작했다. `AudioHardening background playback muted` 로그가 고치기 전에는 30번 중 6번 찍혔고, 고친 뒤에는 31번 모두 없었다. 서비스가 0.15초 늦게 뜨게 만든 진단용 빌드에서는 고치기 전 5번 중 5번, 고친 뒤 5번 중 0번이었다. 고친 뒤의 첫 신호는 "서비스 시작" 로그보다 11~148ms 뒤였다. 소리는 듣지 않고 로그로만 봤다.

### 미디어 소리로 내기(#214, 2026-12-28)

이어폰을 끼고 운동해도 타이머 소리가 휴대폰 스피커로 났다(소유자 실사용). 휴식과 세트 타이머의 모든 소리를 `USAGE_MEDIA`로 바꿨다. 소리의 모양과 길이는 그대로다.

- 나가는 곳은 시스템이 용도로 정한다. 음악과 같은 용도이므로 이어폰이 연결돼 있으면 이어폰으로, 아니면 스피커로 난다(추론, 실기기 확인 필요). 앱은 이어폰을 꼈는지 가리지 않는다.
- 크기는 미디어 음량을 따른다. 끄려면 미디어 음량을 0으로 한다. 앱이 화면에 있을 때 음량 버튼이 미디어 음량을 바꾸도록 `MainActivity`가 `volumeControlStream`을 `STREAM_MUSIC`으로 정한다.
- 벨소리 모드는 진동을 함께 낼지만 정한다. 방해 금지면 소리도 진동도 내지 않는다(위 "신호 판정").
- 설정 "운동 중 소리"(SET-05)를 없앴다. 저장된 값은 읽지 않고 열 `app_settings.rest_end_sound`만 남긴다.

Android 17의 백그라운드 소리 제한에서 용도에 따른 차이

- 공식 문서의 예외는 정확한 알람 권한이 있는 앱의 `USAGE_ALARM` 하나다. `USAGE_MEDIA`와 `USAGE_NOTIFICATION`을 다르게 다룬다는 말은 없다(문서: [백그라운드 오디오 강화][bg-audio], 2026-12-28 읽음). Android 17 소스의 판정 함수(`getHardeningDecision`)도 둘을 가르지 않는다(문서: [AOSP `Tracks.cpp`][tracks-cpp-17], 2026-12-28 읽음). 그래서 알림 용도로 내던 때와 조건이 같다.
- 화면을 끄거나 다른 앱을 쓰는 동안의 조건은 `shortService`가 아니고 WIU 권한이 있는 포그라운드 서비스다. 앱이 보일 때 시작했거나 사용자가 알림을 눌러 시작한 서비스가 이 권한을 받는다(문서: [백그라운드 오디오 강화][bg-audio]). 이 앱은 화면의 세트 완료·타이머 시작이나 알림 버튼에서만 서비스를 시작하므로 조건에 맞는다(추론).
- 문서는 미디어 앱에 `mediaPlayback` 서비스를 권하지만 `USAGE_MEDIA`에 그 종류가 필요하다고는 적지 않는다. `specialUse`를 그대로 쓴다. 에뮬레이터나 실기기에서 `AudioHardening` 로그가 찍히면 다시 본다.
- 이미 나고 있는 소리에도 제한이 걸리는지는 문서에 없다. Android 17 소스는 재생을 시작할 때만이 아니라 섞을 때마다 허용 여부를 보고, 허용이 풀리면 그 소리의 음량을 0으로 만든다(문서: [AOSP `Threads.cpp`][threads-cpp-17], 2026-12-28 읽음). 에뮬레이터에서는 서비스가 멈추고 바로가 아니라 약 4.7초 뒤에 묵음이 됐다(1회). 끝 소리가 다 날 때까지 서비스를 두는 것은 안전장치다(위 "서비스를 2초 더 둔다").

## 끝내기를 잊은 운동 알리기(#255, 2026-12-30)

마지막 세트를 완료하고 20분이 지나도 진행이 없으면 휴대폰 알림으로 한 번 알린다(REST-10). 알림을 누르면 앱에서 운동 시간을 골라 끝낸다(LOG-23).

### 알람

`AlarmManager.setAndAllowWhileIdle()`에 `ELAPSED_REALTIME_WAKEUP`으로 예약한다. 20분 동안 포그라운드 서비스를 띄워 두지 않는다. 정확한 시각이 필요 없고, 서비스를 띄우면 그동안 지울 수 없는 알림과 wake lock이 남는다.

| 확인한 것 | 근거 |
|---|---|
| `setAndAllowWhileIdle()`은 부정확한 알람이다. 정한 시각보다 먼저 울리지 않는다. Android 12 이상에서는 절전 모드나 Doze 같은 제한이 없으면 정한 시각에서 한 시간 안에 울린다 | 문서: [알람 예약][alarms-schedule] |
| 부정확한 알람에는 권한이 필요 없다. 문서의 권한 안내는 정확한 알람만 다룬다 | 추론: [알람 예약][alarms-schedule] |
| 일반 알람은 Doze에서 다음 점검 시간까지 미뤄진다. `setAndAllowWhileIdle()`은 Doze에서도 울리고, 앱마다 9분에 한 번을 넘지 못한다 | 문서: [Doze][doze] |
| 기기를 끄면 알람이 모두 사라진다. 되살리려면 `RECEIVE_BOOT_COMPLETED`가 필요하다 | 문서: [알람 예약][alarms-schedule] |
| 할 수 있으면 단조 시계 알람을 쓰라고 권한다 | 문서: [알람 예약][alarms-schedule] |
| Android 15부터 앱을 강제 종료하면 걸어 둔 `PendingIntent`가 모두 취소된다 | 문서: [Android 15 변경][a15-all] |

에뮬레이터(Android 16, API 36.1)에서 본 것(2026-12-30)

- 20분 뒤로 예약하면 시스템이 허용 오차 약 15분을 붙인다(`dumpsys alarm`의 `window=+14m57s`). 절전이 아니어도 알림은 마지막 세트 뒤 20분에서 35분 사이에 올 수 있다. `setWindow()`를 쓰면 10분까지 좁힐 수 있지만 Doze에서 다음 점검 시간까지 미뤄져 쓰지 않는다(문서: [알람 예약][alarms-schedule], [Doze][doze]).
- 앱 프로세스를 죽인 뒤에도 알림이 왔다. Doze로 강제한 상태(`dumpsys deviceidle force-idle`)에서도 왔다. 두 번 모두 예약한 시각과 허용 오차 안이었다.

재부팅과 강제 종료로 사라진 알람은 되살리지 않는다. 앱에 들어오면 홈과 운동 중 화면이 알린다.

### 예약과 취소

- 앱이 켜질 때부터 `ForgottenWorkoutReminder`가 진행 중인 운동과 세트 타이머를 따라간다. 세트를 완료하고 운동을 끝내는 길(화면, 알림, 세트 타이머, 홈, 백업 가져오기)이 모두 데이터베이스를 거치므로 길마다 예약을 고치지 않는다.
- 한 번의 멈춤은 운동 번호와 마지막 완료 시각으로 가린다. 세트를 더 완료하거나 완료를 풀면 다른 멈춤이라 다시 잰다. 완료를 풀어 남은 세트의 완료 시각이 20분보다 앞이면 바로 묻는다.
- 이미 알린 멈춤과 "계속 운동"을 고른 멈춤을 `SharedPreferences`(`forgotten_workout`)에 남긴다. 기기 상태라 백업에 넣지 않는다.
- 알람이 울리면 저장된 운동을 다시 읽고 알릴지 정한다. 벽시계로 20분이 안 됐으면 남은 만큼 다시 예약한다.
- 이미 20분이 지난 채로 앱을 열면 앱을 보는 동안에는 휴대폰 알림을 새로 띄우지 않는다. 떠 있던 알림은 운동 중 화면에서 묻거나 운동이 끝날 때 지운다.
- 홈의 이어서 하기 면에 지난 시간이 보이거나 운동 중 화면이 물었을 때만 알린 것으로 남긴다. 설정 탭처럼 다른 화면만 보고 앱을 나가면 5초 뒤로 다시 예약한다. 홈의 목록을 내려 지난 시간이 가려져 있거나, 운동 중 화면을 보다가 메모나 숫자판을 연 채 20분이 지나고 나간 때도 같다. 다시 들어오면 그것을 닫고 바로 묻는다.
- 앱의 다른 화면을 보는 중에 20분이 되면 휴대폰 알림을 띄운다.
- 앱이 보이는지는 액티비티의 `onStart`와 `onStop`에서 바로 바꾼다. 저장소는 앱이 켜질 때부터 따라가는 쪽이 읽으므로, 늦게 끝난 읽기가 보임 상태를 덮지 않는다.

### 알림

| 항목 | 정한 것 |
|---|---|
| 채널 | `forgotten_workout`, 이름 "끝내지 않은 운동", 중요도 기본(`IMPORTANCE_DEFAULT`). 다른 채널은 앱이 신호를 직접 내서 조용하므로 함께 쓰지 않는다 |
| 제목과 본문 | "운동을 끝내셨나요?", "마지막 세트를 마친 지 20분이 지났어요. 눌러서 운동 시간을 골라 주세요." |
| 버튼 | 없다. 앱을 열지 않고 끝내지 않는다 |
| 눌렀을 때 | 운동 중 화면. 열려 있던 숫자판이나 메모를 닫고 바로 운동 시간을 묻는다. 그사이 끝난 운동이면 요약, 지워진 운동이면 홈 |
| 다른 알림과 겹칠 때 | "휴식 끝"과 "모든 세트 완료"를 지우고 대신한다. 같은 운동을 끝내는 알림이 둘 뜨지 않게 한다 |

"모든 세트 완료"의 '운동 끝내기'를 20분이 지난 뒤 누르면(알람이 늦어진 때) 바로 끝내지 않고 이 알림으로 바꾼다.

## 확인하지 못한 것

#26에서 기기나 에뮬레이터로 확인할 것

소리와 신호

- Android 17에서 앱이 보일 때 시작한 `specialUse` 서비스가 화면이 꺼진 뒤에도 소리를 내는지. 문서의 조건 문장은 `shortService`만 빼지만, 같은 문서의 권장 사항은 미디어 앱에 `mediaPlayback` 서비스를 쓰라고 적는다. 소리가 나지 않으면 `mediaPlayback`을 함께 선언하는 방안을 다시 본다.
- 이어폰(유선, 블루투스)을 끼고 음악을 듣는 중에 신호음이 이어폰으로만 나고 음악이 그대로인지, 휴식 중에 이어폰을 빼면 다음 신호부터 스피커로 나는지(#214). 용도가 `USAGE_MEDIA`이므로 그렇게 나야 한다(추론).
- 마지막 세트를 세트 타이머로, 화면을 끈 채 끝냈을 때 끝 소리가 끝까지 나는지(#214).
- 화면이 꺼진 상태에서 1초 신호의 실제 오차. Doze와 절전 모드에서 포그라운드 서비스의 wake lock이 실제로 무시되는지.
- 진동의 길이와 세기, 신호음의 높이와 길이. 10초 전 신호와 끝나는 순간의 신호를 어떻게 구별할지.

방해 금지 모드

- `getCurrentInterruptionFilter()`가 권한 없이 읽히는지. API 26부터 37까지 본다.
- 방해 금지의 종류(우선순위만, 알람만, 모두 차단)마다 돌아오는 값이 이 문서의 표와 같은지. 제조사의 방해 금지 변형(취침 모드 등)에서 무엇이 돌아오는지.
- 휴식 중에 방해 금지를 켜고 껐을 때 다음 신호부터 바로 따르는지.

알림 권한

- 알림 권한이 없는 상태에서 서비스가 시작되고 소리와 진동이 실제로 나오는지.
- 허용 창에서 "허용 안함"을 눌렀을 때와 닫기만 했을 때 `shouldShowRequestPermissionRationale()`이 각각 무엇을 돌려주는지. 두 번 거절한 뒤 요청하면 창 없이 결과가 바로 돌아오는지.
- 허용 창을 닫는 방법(뒤로 가기, 창 바깥 누르기)이 Android 13부터 17까지 어떻게 다른지.
- 휴식 도중에 허용했을 때 서비스가 알림을 다시 보내면 바로 나타나는지. 다시 보내지 않아도 나타나는지.
- 허용한 뒤 기기 설정에서 알림을 끈 앱이 다시 요청하면 허용 창이 뜨는지.
- Android 12L 이하에서 시스템 설정으로 알림을 껐을 때 `areNotificationsEnabled()`가 false를 돌려주고 `ACTION_APP_NOTIFICATION_SETTINGS`가 앱의 알림 설정 화면을 여는지.

알림과 Live Updates

- 승격된 알림 카드에 버튼 3개가 다 보이는지, 잠금 화면에서 눌리는지, 칩을 눌렀을 때 무엇이 열리는지.
- 카운트다운이 0에 닿은 순간과 서비스를 멈춘 직후의 칩과 알림 모습.
- Android 16의 어느 빌드부터 칩이 나오는지. 36.0 기기에서 `NotificationCompat`의 승격 요청이 어떻게 처리되는지.
- 삼성 등 제조사 기기에서 승격이 되는지, 어떤 모양으로 보이는지. 삼성 기기(Android 17)에서는 승격 표시가 붙었으나 칩이 없었다. 삼성의 실시간 알림 설정에서 보이는지는 아직 보지 않았다(#70).
- 앱이 화면에 보이는 동안 칩과 알림이 어떻게 보이는지. 앱 안의 휴식 바와 겹쳐 보이는지.
- 중요도 `IMPORTANCE_LOW` 채널의 종료 알림이 사용자 눈에 충분히 띄는지. 화면 위로 잠깐 뜨는 알림이 필요한지.

서비스

- 최근 앱 목록에서 앱을 밀어 없앤 뒤 서비스가 이어지는지. 제조사별로 본다.
- API 26~33에서 매니페스트의 `foregroundServiceType="specialUse"`가 문제없이 무시되는지.

문서로 확인하지 못한 것

- 프로세스가 죽은 뒤 시스템이 `START_STICKY` 서비스를 다시 만들 때 `startForeground()`가 허용되는지, WIU 권한이 붙는지.
- `shouldShowRequestPermissionRationale()`의 반환값이 거절 횟수에 따라 언제 바뀌는지. 가이드에는 true면 설명 화면을 보이라는 말만 있다.
- 방해 금지 중에 앱이 직접 내는 알림 용도의 소리와 진동을 시스템이 어디까지 막는지. 레퍼런스는 필터마다 "일부 오디오 스트림을 끈다"거나 "모든 오디오 스트림과 진동을 끈다"고만 적는다. 이 앱은 방해 금지 중에 신호를 내지 않으므로 동작에는 영향이 없다.
- Live Updates 가이드는 설정 화면을 여는 액션을 `Settings.ACTION_MANAGE_APP_PROMOTED_NOTIFICATIONS`로 적는데 `Settings` 레퍼런스에는 `ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS`만 있다. 컴파일해서 확인한다.
- 승격된 알림을 사용자가 "일시적으로 닫거나 내릴 수 있다"는 문장은 있으나 그 뒤 앱이 받는 신호가 `setDeleteIntent()` 말고 더 있는지는 적혀 있지 않다.
- Live Update를 얼마나 자주 띄워도 되는지. 한 번 운동에 휴식이 스무 번쯤 생긴다. 문서에 횟수 제한은 없다.
- Android 17 변경 페이지는 "중요한 변경 일부"만 싣는다고 적는다. 릴리스 노트 전체는 읽지 않았다.
- Play 스토어의 `specialUse` 심사 기준. v1은 Play에 올리지 않아 읽지 않았다.
- 제조사 절전 기능의 구체적인 동작. 제3자 사이트가 있다는 것만 적었고 내용을 검증하지 않았다.

출처가 약한 것

- 삼성 One UI의 Live Updates 지원은 삼성 도움말(앱별 켜는 곳)과 제3자 글로만 읽었다. 삼성 공식 개발자 문서는 찾지 못했다. 허용 목록과 개발자 옵션은 제3자 글에만 있다(#70).

끝내기를 잊은 운동(#255)

- 실기기에서 화면을 끈 채 오래 두었을 때 알림이 실제로 얼마나 늦는지. 에뮬레이터의 Doze로만 확인했다.
- 제조사의 자체 절전 기능이 이 알람을 미루거나 막는지.

## 출처

Live Updates와 알림

- [Live Updates][live]
- [진행 중심 알림][pcn]
- [알림 권한][notif-perm], [런타임 권한 요청][perm-req]
- [알림 채널][channels], [알림 만들기][build-notif], [알림 디자인 가이드][design-notif]
- [Live Updates 샘플][sample](공식 샘플 저장소)

포그라운드 서비스와 백그라운드 실행

- [포그라운드 서비스 종류][fgs-types], [선언][fgs-declare], [시작][fgs-launch], [중지][fgs-stop]
- [백그라운드 시작 제한][fgs-bg], [시간 제한][fgs-timeout], [변경 이력][fgs-changes]
- [사용자가 앱을 중지할 때][fgs-user-stop]
- [프로세스 수명 주기][process]
- [알람 예약][alarms], [정확한 알람 기본 거부][a14-exact]

전원 관리

- [Doze와 앱 대기][doze], [전원 관리 제한][power], [백그라운드 최적화][bg-opt]
- [기기를 깨워 두는 방법][awake], [wake lock 권장 사항][wl-bp], [과도한 부분 wake lock][wl-vitals]

버전별 변경

- [백그라운드 오디오 강화(Android 17)][bg-audio], [Android 17 변경][a17-all], [Android 17 변경(대상 앱)][a17-target]
- [Android 15 변경][a15-all], [Android 15 변경(대상 앱)][a15-target]
- [Android 14 변경][a14-all], [Android 13 변경][a13-all], [Android 12 변경(대상 앱)][a12-target]
- [Android 8.0 백그라운드 실행 제한][a8-bg]

API 레퍼런스

- [Notification][ref-notif], [Notification.Builder][ref-builder], [NotificationCompat.Builder][ref-compat]
- [ProgressStyle][ref-progress], [MetricStyle][ref-metric]
- [NotificationManager][ref-nm], [Settings][ref-settings], [Manifest.permission][ref-perm]
- [AudioManager][ref-am], [AudioAttributes][ref-aa], [SoundPool][ref-soundpool], [ToneGenerator][ref-tonegen]
- [Vibrator][ref-vib], [VibrationAttributes][ref-va]
- [Service][ref-service], [ServiceCompat][ref-svccompat], [PowerManager][ref-pm], [VERSION_CODES_FULL][ref-vcf]
- [androidx.core 릴리스 노트][core-rel]

제3자 글

- [SamMobile: One UI 8 Now Bar integrates Android 16 Live Updates][sammobile]
- [Android Authority: One UI 8 Live Updates support][aa-oneui8]
- [Samsung: Control notifications on your Galaxy phone or tablet][samsung-notif](삼성 도움말, 2026-11-21 읽음)
- [akexorcist: Live Notifications and Now Bar in Samsung One UI 7 as developer][akex-now-bar](제3자, 2026-11-21 읽음)
- [Don't kill my app!][dkma]

[live]: https://developer.android.com/develop/ui/views/notifications/live-update
[pcn]: https://developer.android.com/about/versions/16/features/progress-centric-notifications
[notif-perm]: https://developer.android.com/develop/ui/views/notifications/notification-permission
[perm-req]: https://developer.android.com/training/permissions/requesting
[channels]: https://developer.android.com/develop/ui/views/notifications/channels
[build-notif]: https://developer.android.com/develop/ui/views/notifications/build-notification
[design-notif]: https://developer.android.com/design/ui/mobile/guides/home-screen/notifications
[sample]: https://github.com/android/platform-samples/tree/main/samples/user-interface/live-updates
[fgs-types]: https://developer.android.com/develop/background-work/services/fgs/service-types
[fgs-declare]: https://developer.android.com/develop/background-work/services/fgs/declare
[fgs-launch]: https://developer.android.com/develop/background-work/services/fgs/launch
[fgs-stop]: https://developer.android.com/develop/background-work/services/fgs/stop-fgs
[fgs-bg]: https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
[fgs-timeout]: https://developer.android.com/develop/background-work/services/fgs/timeout
[fgs-changes]: https://developer.android.com/develop/background-work/services/fgs/changes
[fgs-user-stop]: https://developer.android.com/develop/background-work/services/fgs/handle-user-stopping
[process]: https://developer.android.com/guide/components/activities/process-lifecycle
[alarms]: https://developer.android.com/develop/background-work/services/alarms
[alarms-schedule]: https://developer.android.com/develop/background-work/services/alarms/schedule
[a14-exact]: https://developer.android.com/about/versions/14/changes/schedule-exact-alarms
[doze]: https://developer.android.com/training/monitoring-device-state/doze-standby
[power]: https://developer.android.com/topic/performance/power/power-details
[bg-opt]: https://developer.android.com/topic/performance/background-optimization
[awake]: https://developer.android.com/develop/background-work/background-tasks/awake
[wl-bp]: https://developer.android.com/develop/background-work/background-tasks/awake/wakelock/best-practices
[wl-vitals]: https://developer.android.com/topic/performance/vitals/excessive-wakelock
[bg-audio]: https://developer.android.com/about/versions/17/changes/bg-audio
[threads-cpp]: https://android.googlesource.com/platform/frameworks/av/+/refs/heads/main/services/audioflinger/Threads.cpp
[threads-cpp-17]: https://android.googlesource.com/platform/frameworks/av/+/refs/heads/android17-release/services/audioflinger/Threads.cpp
[tracks-cpp-17]: https://android.googlesource.com/platform/frameworks/av/+/refs/heads/android17-release/services/audioflinger/Tracks.cpp
[a17-all]: https://developer.android.com/about/versions/17/behavior-changes-all
[a17-target]: https://developer.android.com/about/versions/17/behavior-changes-17
[a15-all]: https://developer.android.com/about/versions/15/behavior-changes-all
[a15-target]: https://developer.android.com/about/versions/15/behavior-changes-15
[a14-all]: https://developer.android.com/about/versions/14/behavior-changes-all
[a13-all]: https://developer.android.com/about/versions/13/behavior-changes-all
[a12-target]: https://developer.android.com/about/versions/12/behavior-changes-12
[a8-bg]: https://developer.android.com/about/versions/oreo/background
[ref-notif]: https://developer.android.com/reference/android/app/Notification
[ref-builder]: https://developer.android.com/reference/android/app/Notification.Builder
[ref-compat]: https://developer.android.com/reference/androidx/core/app/NotificationCompat.Builder
[ref-progress]: https://developer.android.com/reference/android/app/Notification.ProgressStyle
[ref-metric]: https://developer.android.com/reference/android/app/Notification.MetricStyle
[ref-nm]: https://developer.android.com/reference/android/app/NotificationManager
[ref-settings]: https://developer.android.com/reference/android/provider/Settings
[ref-perm]: https://developer.android.com/reference/android/Manifest.permission
[ref-am]: https://developer.android.com/reference/android/media/AudioManager
[ref-aa]: https://developer.android.com/reference/android/media/AudioAttributes
[ref-soundpool]: https://developer.android.com/reference/android/media/SoundPool
[ref-tonegen]: https://developer.android.com/reference/android/media/ToneGenerator
[ref-vib]: https://developer.android.com/reference/android/os/Vibrator
[ref-va]: https://developer.android.com/reference/android/os/VibrationAttributes
[ref-service]: https://developer.android.com/reference/android/app/Service
[ref-svccompat]: https://developer.android.com/reference/androidx/core/app/ServiceCompat
[ref-pm]: https://developer.android.com/reference/android/os/PowerManager
[ref-vcf]: https://developer.android.com/reference/android/os/Build.VERSION_CODES_FULL
[core-rel]: https://developer.android.com/jetpack/androidx/releases/core
[sammobile]: https://www.sammobile.com/news/one-ui-8-now-bar-integrates-android-16-live-updates/
[aa-oneui8]: https://www.androidauthority.com/one-ui-8-live-updates-support-3573794
[akex-now-bar]: https://akexorcist.dev/live-notifications-and-now-bar-in-samsung-one-ui-7-as-developer-en/
[samsung-notif]: https://www.samsung.com/us/support/answer/ANS10002524/
[dkma]: https://dontkillmyapp.com/
