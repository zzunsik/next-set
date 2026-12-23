package io.github.zzunsik.nextset.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 목표 횟수 한 값(#153). 저장 형식은 하한·상한 두 값 그대로다. */
class TargetTest {
    @Test
    fun oneValueIsStoredInBothBounds() {
        assertEquals(Target(repsMin = 10, repsMax = 10), Target.NONE.withReps(10))
        assertEquals(10, Target.NONE.withReps(10).reps)
    }

    @Test
    fun clearingTheValueClearsBothBounds() {
        assertEquals(Target(weight = Weight.kg(60)), Target(weight = Weight.kg(60), repsMin = 8, repsMax = 12).withReps(null))
    }

    @Test
    fun legacyRangeReadsAsTheLowerBound() {
        assertEquals(8, Target(repsMin = 8, repsMax = 12).reps)
        assertEquals(8, Target(repsMin = 8).reps)
        assertEquals("하한이 없으면 상한", 12, Target(repsMax = 12).reps)
        assertNull(Target.NONE.reps)
    }
}
