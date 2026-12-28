package io.github.zzunsik.nextset.ui.routine

import io.github.zzunsik.nextset.ui.home.HomeSamples

/** 루틴 화면 테스트의 지어낸 상태. 루틴은 홈 테스트와 같다. */
internal object RoutineListSamples {
    /** 다음 차례는 "등과 이두"다. */
    val many = RoutineListUiState(loading = false, routines = HomeSamples.all, topId = HomeSamples.back.routine.id)
    val pinned = many.copy(topId = HomeSamples.legs.routine.id, topPinned = true)
    val one = RoutineListUiState(loading = false, routines = listOf(HomeSamples.chest), topId = HomeSamples.chest.routine.id)
    val empty = RoutineListUiState(loading = false)
}
