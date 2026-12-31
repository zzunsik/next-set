package io.github.zzunsik.nextset.ui.history

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// 화면 없이 ViewModel만 볼 때, 화면을 닫아 달라는 요청(CloseRequest)을 화면 대신 받는다(#246). 요청은 비우지 않는다.

internal fun WorkoutReportViewModel.leave(onLeft: () -> Unit) {
    viewModelScope.launch {
        closeRequest.value.filterNotNull().first()
        onLeft()
    }
    leave()
}
