package io.github.zzunsik.nextset.domain.rule

import io.github.zzunsik.nextset.domain.rest.SetTimerCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 세트 타이머의 남은 시간 알림 시점과 멈췄을 때의 지난 시간(LOG-18, LOG-19, SET-04). */
class SetTimerAlertTest {
    @Test
    fun choicesAreOffFiveTenFifteenThirtyAndDefaultIsTen() {
        assertEquals(listOf(0, 5, 10, 15, 30), SetTimerAlert.choices)
        assertEquals(10, SetTimerAlert.DEFAULT_SECONDS)
        assertTrue(SetTimerAlert.isValid(SetTimerAlert.DEFAULT_SECONDS))
        assertFalse(SetTimerAlert.isValid(20))
    }

    @Test
    fun alertAtTheChosenSecondsWhenTheSetIsLonger() {
        assertEquals(10, setTimerAlertSeconds(setSeconds = 60, alertSeconds = 10))
        assertEquals(30, setTimerAlertSeconds(setSeconds = 31, alertSeconds = 30))
    }

    @Test
    fun noAlertWhenOff() {
        assertNull(setTimerAlertSeconds(setSeconds = 60, alertSeconds = SetTimerAlert.OFF))
    }

    @Test
    fun noAlertWhenTheSetIsShorterOrEqual() {
        assertNull(setTimerAlertSeconds(setSeconds = 10, alertSeconds = 10))
        assertNull(setTimerAlertSeconds(setSeconds = 5, alertSeconds = 10))
    }

    @Test
    fun pendingCuesIncludeTheAlertAndTheEnd() {
        assertEquals(listOf(10, 5, 4, 3, 2, 1, 0), pendingSetTimerCues(remainingMillis = 60_000, alertSeconds = 10))
        assertEquals(listOf(10, 5, 4, 3, 2, 1, 0), pendingSetTimerCues(remainingMillis = 10_000, alertSeconds = 10))
        assertEquals(listOf(5, 4, 3, 2, 1, 0), pendingSetTimerCues(remainingMillis = 9_999, alertSeconds = 10))
    }

    @Test
    fun theEndCueRemainsWithoutAlert() {
        assertEquals(listOf(5, 4, 3, 2, 1, 0), pendingSetTimerCues(remainingMillis = 60_000, alertSeconds = null))
        assertEquals(listOf(0), pendingSetTimerCues(remainingMillis = 0, alertSeconds = null))
    }

    @Test
    fun theAlertAtFiveIsTheFirstCountdownBeepNotAnExtraOne() {
        assertEquals(listOf(5, 4, 3, 2, 1, 0), pendingSetTimerCues(remainingMillis = 30_000, alertSeconds = 5))
        assertEquals(SetTimerCue.COUNTDOWN, setTimerCueAt(5))
    }

    @Test
    fun cuesAreTheAlertThenTheCountdownThenTheEnd() {
        assertEquals(
            listOf(SetTimerCue.ALERT) + List(5) { SetTimerCue.COUNTDOWN } + SetTimerCue.END,
            listOf(30, 5, 4, 3, 2, 1, 0).map(::setTimerCueAt),
        )
    }

    @Test
    fun elapsedSecondsRoundUpAndStayWithinTheSet() {
        assertEquals(21, setTimerElapsedSeconds(totalSeconds = 60, remainingMillis = 39_500))
        assertEquals(20, setTimerElapsedSeconds(totalSeconds = 60, remainingMillis = 40_000))
        assertEquals(1, setTimerElapsedSeconds(totalSeconds = 60, remainingMillis = 60_000))
        assertEquals(60, setTimerElapsedSeconds(totalSeconds = 60, remainingMillis = 0))
    }
}
