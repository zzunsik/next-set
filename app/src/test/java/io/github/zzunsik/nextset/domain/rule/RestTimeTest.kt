package io.github.zzunsik.nextset.domain.rule

import io.github.zzunsik.nextset.domain.model.BodyPart
import io.github.zzunsik.nextset.domain.model.Equipment
import io.github.zzunsik.nextset.domain.model.Exercise
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** REST-03: 종목의 값이 먼저, 없으면 설정의 기본값. SET-01: 고를 수 있는 기본값. */
class RestTimeTest {
    private fun exercise(restSeconds: Int?) = Exercise(
        id = "test-curl",
        nameKo = "테스트 컬",
        nameEn = null,
        aliases = emptyList(),
        bodyPart = BodyPart.ARMS,
        subPart = null,
        equipment = Equipment.DUMBBELL,
        recordType = RecordType.WEIGHT_REPS,
        isBuiltin = false,
        isArchived = false,
        restSeconds = restSeconds,
    )

    @Test
    fun exerciseWithoutOwnValueFollowsDefault() {
        assertEquals(120, restSecondsFor(exercise(null), Settings()))
        assertEquals(75, restSecondsFor(exercise(null), Settings(defaultRestSeconds = 75)))
    }

    @Test
    fun exerciseOwnValueWinsOverDefault() {
        assertEquals(180, restSecondsFor(exercise(180), Settings(defaultRestSeconds = 75)))
    }

    @Test
    fun choicesAreThirtySecondsToFiveMinutesInTenSecondSteps() {
        assertEquals(30, defaultRestChoices.first())
        assertEquals(300, defaultRestChoices.last())
        assertEquals(28, defaultRestChoices.size)
        assertEquals(listOf(30, 40, 50, 60, 70), defaultRestChoices.take(5))
        assertTrue(Settings.DEFAULT_REST_SECONDS in defaultRestChoices)
        assertTrue(defaultRestChoices.all(Settings::isValidDefaultRest))
        assertEquals(defaultRestChoices.sorted(), defaultRestChoices)
    }

    @Test
    fun oldFifteenSecondStepsRoundUpToSelectableChoices() {
        assertEquals(listOf(50, 80, 110, 290), listOf(45, 75, 105, 285).map(::roundToRestStep))
        assertTrue((30..300 step 15).map(::roundToRestStep).all { it in defaultRestChoices })
    }

    @Test
    fun roundingGoesToTheNearestStepAndNeverToZero() {
        assertEquals(listOf(70, 80, 80), listOf(74, 75, 76).map(::roundToRestStep))
        assertEquals(defaultRestChoices, defaultRestChoices.map(::roundToRestStep))
        assertEquals(10, roundToRestStep(1))
    }

    @Test
    fun onlyTenSecondStepsCanBeSavedButOldStepsCanBeImported() {
        listOf(30, 70, 300).forEach {
            assertTrue("$it", Settings.isValidDefaultRest(it))
            assertTrue("$it", Settings.isImportableDefaultRest(it))
        }
        listOf(45, 75, 285).forEach {
            assertFalse("$it", Settings.isValidDefaultRest(it))
            assertTrue("$it", Settings.isImportableDefaultRest(it))
        }
        listOf(15, 20, 35, 310, 315).forEach {
            assertFalse("$it", Settings.isValidDefaultRest(it))
            assertFalse("$it", Settings.isImportableDefaultRest(it))
        }
    }
}
