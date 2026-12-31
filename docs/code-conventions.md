# 코드 관례

앱 소스를 고치기 전에 읽는다. 새로 쓰거나 고치는 코드가 따를 규칙이다. 지금 코드의 대부분이 따르는 방식에서 뽑았고(2026-12-23, #175), 먼저 쓴 코드에는 다른 곳이 남아 있다. 테스트가 검사한다고 적은 규칙 말고는 예외가 있을 수 있으니, 다른 곳을 발견해도 그 PR의 범위가 아니면 고치지 않는다. 규칙을 바꾸면 이 문서도 같은 PR에서 고친다.

- 패키지 구조와 계층, 라이브러리를 고른 이유, 저장 스키마는 [`architecture.md`](architecture.md)에 있다. 여기서는 코드를 쓸 때 지킬 것만 짧게 적는다.
- 색, 글자, 간격 값과 화면 구성은 [`DESIGN.md`](DESIGN.md)에 있다.
- 테스트 규칙은 [`AGENTS.md`](../AGENTS.md) "테스트와 CI"에 있다. 따로 문서를 두지 않는다.

경로는 `app/src/main/java/io/github/zzunsik/nextset/`부터 적는다.

## 패키지와 계층

- 의존 방향은 `ui → domain ← data`다. `domain`은 Android를 모르는 Kotlin 코드다. `LayerDependencyTest`가 import를 검사한다.
- 화면 코드는 기능별 폴더(`ui/home`, `ui/workout` 등)에 화면, 화면 상태, 그 화면만 쓰는 부품을 함께 둔다. 여러 화면이 쓰는 부품은 `ui/component`에 둔다. 기능 폴더에 남아 있는 공용 부품도 있으니(`ui/routine`의 `ReorderableRow`, `ui/settings`의 `OptionDialog` 등) 새로 만들기 전에 찾아본다.
- 계산 규칙은 `domain/rule`에 함수로 둔다. 화면이나 저장소 안에서 다시 계산하지 않는다.
- 저장소 인터페이스는 `domain/repository`, 구현은 `data`에 둔다. Room 구현과 DAO는 `internal`이고 엔티티를 `data` 밖으로 내보내지 않는다.
- 네트워크에 접속하는 코드는 `data/update/GitHubReleaseRepository.kt` 하나다. `NetworkAccessTest`가 검사한다.

## 객체 만들기

- 의존성 주입 라이브러리를 쓰지 않는다. 앱이 쓰는 객체는 `AppContainer`에서 만들어 생성자로 넘긴다.
- 화면의 ViewModel은 화면을 스택에 잇는 곳(`…Entries.kt`, `NextSetNavDisplay.kt`)에서 `viewModel { XxxViewModel(…) }`로 만든다.
- 시각과 시간대, 디스패처처럼 테스트에서 바꿔야 하는 것은 기본값이 있는 생성자 인자로 받는다. 예) `ExerciseHistoryViewModel`의 `zone`과 `today`, `GitHubReleaseRepository`의 `dispatcher`.

## 화면 상태

- ViewModel은 저장소의 Flow를 `stateIn`으로 바꿔 `uiState: StateFlow<XxxUiState>`로 내보낸다. `XxxUiState`는 `data class`다.
- 구독이 없을 때 멈춰도 되면 `SharingStarted.WhileSubscribed`를 쓴다. 홈, 루틴, 운동 중처럼 화면에 없어도 계속 읽어야 하는 곳만 `Eagerly`다.
- 한 화면에서 함께 맞아야 하는 값은 Flow 여럿을 합치지 않고 저장소가 Flow 하나로 내보낸다(`RoutineRepository.observeHome()`, #97).
- 한 번만 처리할 일(화면 이동, 알림 줄)은 대부분 `Channel`에 넣고 `receiveAsFlow()`로 내보낸다. 백업 화면의 알림 줄(`BackupUiState.message`)과 종목 추가·수정의 결과(`outcome`)는 상태 값으로 내보낸다. 저장을 기다렸다 화면을 닫는 일은 `CloseRequest`로 내보내고 화면이 `CloseEffect`로 받는다. ViewModel에 스택을 닫는 함수를 넘기지 않는다(#246).
- 고른 값은 바로 저장하고, 저장한 값이 다시 상태로 돌아온다(NF-09). 종목 추가·수정은 "저장"을 눌러야 저장한다.

## Compose

- 상태를 읽는 쪽과 그리는 쪽을 나눈다. `XxxRoute`나 `…Entries.kt`가 `collectAsStateWithLifecycle()`로 상태를 읽고, `XxxScreen`은 상태와 콜백을 받는다. 화면 테스트와 스크린샷 테스트는 `XxxScreen`을 바로 그린다.
- 다시 쓰는 부품은 `modifier: Modifier = Modifier`를 받아 맨 바깥 요소에 쓴다. 한 파일에서만 쓰는 Composable은 `private`으로 두고, 테스트가 직접 부르면 `internal`로 둔다. 이 규칙보다 넓게 열린 것이 몇 개 있다(`WhatsNewCard` 등).
- 색, 글자, 간격, 모서리, 크기는 `NextSetTheme.colors`·`typography`·`spacing`·`radius`·`sizes`에서 꺼낸다. 화면 코드에서 `MaterialTheme`을 직접 읽거나 색 값을 적지 않는다. 토큰에 없는 크기만 `dp`로 적는다.
- 토큰을 바꾸면 `DESIGN.md`의 표를 함께 고친다. `DesignTokenSyncTest`와 `MotionTokenSyncTest`가 둘을 견준다.
- 글자가 든 요소의 높이는 고정하지 않고 `heightIn(min = …)`으로 준다. 글자 크기를 키우면 늘어나야 한다(NF-10).
- 화면 이동은 `ui/navigation/BackStackMoves.kt`의 `navigate`, `close`, `replace`를, 하단 탭 이동은 `TopLevelNavigation.kt`의 `selectTab`을 쓴다. `selectTab`은 맨 위 화면을 따지지 않고 홈 위의 화면을 모두 빼므로, 부르는 쪽이 자기 화면이 맨 위인지 먼저 본다(#239). 알림처럼 앱 밖에서 화면을 열 때는 `BackStackMoves.kt`의 `openFromOutside`를 쓴다. 화면 코드는 스택을 직접 `add`·`remove`하지 않는다. `BackStackMovesTest`가 `ui/navigation`의 스택 관리 파일을 뺀 화면 코드를 검사한다(#103).

## 문자열

- 화면에 나오는 글자와 접근성 이름은 `app/src/main/res/values/strings.xml`에 둔다(NF-03). 화면별로 주석을 달아 묶고, 뜻이 드러나지 않는 자리표시(`%1$s`)는 무엇인지 주석으로 적는다.
- 이름 뒤의 조사는 `domain/rule/KoreanParticle.kt`로 고른다.

## 저장소와 데이터베이스

- 계속 지켜보는 값은 `Flow`, 한 번 읽거나 쓰는 일은 `suspend` 함수다. 테이블을 읽는 Flow는 `NextSetDatabase.observe`로 만들고, 여러 번 쓰는 일은 `withWriteTransaction` 하나로 묶는다.
- 받을 수 없는 값은 `require`로 막고 무엇이 틀렸는지 적는다.
- 엔티티를 바꾸면 스키마 JSON을 같은 커밋에 넣는다(`architecture.md` "스키마 버전 관리").

## 이름과 주석

- 이름은 영어, 주석과 KDoc은 한국어로 쓴다.
- 주석에는 코드만 봐서는 모르는 이유를 적고, 근거가 있으면 요구사항 ID(`LOG-06`), 이슈 번호(`#103`), 문서의 절 이름을 붙인다.
- 테스트 이름은 확인하는 동작을 적은 영어 camelCase다(`doesNotCheckAgainWithin24Hours`). 가짜 객체는 라이브러리 없이 직접 만든다(`FakeExerciseRepository`).
