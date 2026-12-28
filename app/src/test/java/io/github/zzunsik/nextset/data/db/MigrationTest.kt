package io.github.zzunsik.nextset.data.db

import androidx.room3.testing.MigrationTestHelper
import androidx.room3.useReaderConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import io.github.zzunsik.nextset.domain.model.RestEndSound
import io.github.zzunsik.nextset.domain.rule.roundToRestStep
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * 마이그레이션 테스트의 틀(docs/architecture.md "마이그레이션 테스트").
 *
 * 도우미는 스키마 JSON을 앱의 assets에서 읽는다. 단위 테스트는 디버그 빌드의 병합된 assets를 읽으므로
 * `app/build.gradle.kts`가 디버그 소스 세트에만 `app/schemas`를 assets로 더한다.
 *
 * 버전을 올릴 때마다 할 일:
 * 1. `NextSetDatabase.VERSION`을 올리고 [NextSetDatabase.MIGRATIONS]나 `autoMigrations`에 더한다.
 * 2. 아래 [SAMPLE_ROWS]처럼 그 버전의 표본 행을 넣는 함수를 더하고 `n`에서 `n+1`로 가는 테스트를 쓴다.
 * 3. [migratesFromEveryVersionToLatest]는 그대로 둔다. 버전 1부터 최신까지 올린 뒤 실제 Room으로 연다.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val context = RuntimeEnvironment.getApplication()
    private val file: File = context.getDatabasePath("migration-test.db")

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        file,
        BundledSQLiteDriver(),
        NextSetDatabase::class,
    )

    @Test
    fun everyVersionHasAnExportedSchema() {
        val folder = File("schemas/${NextSetDatabase::class.qualifiedName}")
        val versions = folder.listFiles { f -> f.extension == "json" }.orEmpty().map { it.nameWithoutExtension.toInt() }.sorted()
        assertEquals((1..NextSetDatabase.VERSION).toList(), versions)
        // 버전 n에서 n+1로 가는 마이그레이션이 하나씩 있다. 자동 마이그레이션은 Room이 따로 검사한다.
        val manual = NextSetDatabase.MIGRATIONS.map { it.startVersion to it.endVersion }
        assertTrue(manual.all { (from, to) -> to == from + 1 })
    }

    @Test
    fun migratesFromEveryVersionToLatest() = runTest {
        // 버전 1의 스키마로 만들고 SQL로 표본 행을 넣는다.
        helper.createDatabase(1).apply {
            SAMPLE_ROWS.forEach(::execSQL)
            close()
        }
        // 최신 버전까지 올리고 도우미가 결과 스키마를 최신 JSON과 견준다.
        helper.runMigrationsAndValidate(NextSetDatabase.VERSION, NextSetDatabase.MIGRATIONS.toList()).close()

        // 실제 Room 데이터베이스로 열어 표본 행이 남았는지 질의로 본다.
        val database = NextSetDatabase.build(context, file.absolutePath)
        try {
            val rows = database.useReaderConnection { connection ->
                connection.usePrepared(
                    "SELECT e.name_ko, s.weight_g, s.reps FROM workout_set s " +
                        "JOIN workout_exercise we ON we.id = s.workout_exercise_id JOIN exercise e ON e.id = we.exercise_id",
                ) { statement ->
                    buildList { while (statement.step()) add("${statement.getText(0)}|${statement.getLong(1)}|${statement.getLong(2)}") }
                }
            }
            assertEquals(listOf("표본 종목|60000|10"), rows)
            assertEquals(60_000, wrInDao(database))
        } finally {
            database.close()
        }
    }

    @Test
    fun migratesFrom1To2WithTheDefaultSetTimerAlert() = runTest {
        helper.createDatabase(1).apply {
            SAMPLE_ROWS.forEach(::execSQL)
            close()
        }
        // 2: app_settings.set_timer_alert_seconds를 더한다(#114). 기존 행은 처음 값 10초를 받는다.
        val migrated = helper.runMigrationsAndValidate(2, NextSetDatabase.MIGRATIONS.toList())
        try {
            val row = migrated.prepare("SELECT default_rest_seconds, set_timer_alert_seconds FROM app_settings WHERE id = 1").use { statement ->
                assertTrue(statement.step())
                statement.getLong(0) to statement.getLong(1)
            }
            assertEquals(120L to 10L, row)
        } finally {
            migrated.close()
        }
    }

    @Test
    fun migratesFrom2To3WithUpdateCheckOnAndNothingRecorded() = runTest {
        helper.createDatabase(1).apply {
            SAMPLE_ROWS.forEach(::execSQL)
            close()
        }
        helper.runMigrationsAndValidate(2, NextSetDatabase.MIGRATIONS.toList()).close()
        // 3: app_settings의 새 버전 확인 열 넷(#131). 기존 행은 자동 확인 켬, 나머지는 비어 있다.
        val migrated = helper.runMigrationsAndValidate(3, NextSetDatabase.MIGRATIONS.toList())
        try {
            val row = migrated.prepare(
                "SELECT set_timer_alert_seconds, update_check_enabled, update_checked_at, latest_release_version, skipped_release_version " +
                    "FROM app_settings WHERE id = 1",
            ).use { statement ->
                assertTrue(statement.step())
                listOf(statement.getLong(0), statement.getLong(1), statement.isNull(2), statement.isNull(3), statement.isNull(4))
            }
            assertEquals(listOf<Any>(10L, 1L, true, true, true), row)
        } finally {
            migrated.close()
        }
    }

    @Test
    fun migratesFrom3To4WithNoWhatsNewSeen() = runTest {
        helper.createDatabase(1).apply {
            SAMPLE_ROWS.forEach(::execSQL)
            close()
        }
        helper.runMigrationsAndValidate(3, NextSetDatabase.MIGRATIONS.toList()).close()
        // 4: app_settings.whats_new_seen_version(#147). 기존 행은 비어 있어 업데이트한 사용자에게 새 기능 카드가 보인다.
        val migrated = helper.runMigrationsAndValidate(4, NextSetDatabase.MIGRATIONS.toList())
        try {
            val row = migrated.prepare("SELECT whats_new_seen_version, update_check_enabled FROM app_settings WHERE id = 1").use { statement ->
                assertTrue(statement.step())
                listOf(statement.isNull(0), statement.getLong(1))
            }
            assertEquals(listOf<Any>(true, 1L), row)
        } finally {
            migrated.close()
        }
    }

    @Test
    fun migratesFrom4To5WithRestEndSoundFollowingTheRinger() = runTest {
        helper.createDatabase(1).apply {
            SAMPLE_ROWS.forEach(::execSQL)
            close()
        }
        helper.runMigrationsAndValidate(4, NextSetDatabase.MIGRATIONS.toList()).close()
        // 5: app_settings.rest_end_sound(#155). 기존 행은 지금까지의 동작인 벨소리 모드 따르기를 받는다.
        val migrated = helper.runMigrationsAndValidate(5, NextSetDatabase.MIGRATIONS.toList())
        try {
            val row = migrated.prepare("SELECT rest_end_sound, set_timer_alert_seconds FROM app_settings WHERE id = 1").use { statement ->
                assertTrue(statement.step())
                statement.getText(0) to statement.getLong(1)
            }
            assertEquals("FOLLOW_RINGER" to 10L, row)
        } finally {
            migrated.close()
        }
        // 실제 Room으로 읽으면 처음 값이다.
        val database = NextSetDatabase.build(context, file.absolutePath)
        try {
            assertEquals(RestEndSound.FOLLOW_RINGER, database.settingsDao().get()?.restEndSound)
        } finally {
            database.close()
        }
    }

    /** 5에서 6으로 올릴 표본. 값마다 종목 하나를 둔다. */
    private suspend fun createVersion5(defaultRest: Int, exerciseRests: List<Int?>) {
        helper.createDatabase(1).apply {
            SAMPLE_ROWS.forEach(::execSQL)
            close()
        }
        helper.runMigrationsAndValidate(5, NextSetDatabase.MIGRATIONS.toList()).apply {
            execSQL("UPDATE app_settings SET default_rest_seconds = $defaultRest")
            exerciseRests.forEachIndexed { index, rest ->
                execSQL(
                    "INSERT INTO exercise (id, name_ko, name_en, aliases, body_part, sub_part, equipment, record_type, is_builtin, is_archived, rest_seconds) " +
                        "VALUES ('rest-$index', '표본 $index', NULL, '', 'CHEST', NULL, 'BARBELL', 'WEIGHT_REPS', 0, 0, $rest)",
                )
            }
            close()
        }
    }

    /** 앱이 여는 방식 그대로 열어 기본 휴식 시간과 [count]개 종목의 휴식 시간을 읽는다. */
    private suspend fun restsAfterUpdate(count: Int): Pair<Int?, List<Int?>> {
        val database = NextSetDatabase.build(context, file.absolutePath)
        try {
            return database.settingsDao().get()?.defaultRestSeconds to
                List(count) { database.exerciseDao().getById("rest-$it")!!.restSeconds }
        } finally {
            database.close()
        }
    }

    @Test
    fun updateMovesFifteenSecondRestsToTenSecondSteps() = runTest {
        // 6: 15초 단위로 저장한 휴식 시간을 10초 단위로 바꾼다(#217). 가운데 값은 올린다.
        val before = listOf(45, 75, 105, 285, 90, 120, null)
        createVersion5(defaultRest = 75, exerciseRests = before)
        assertEquals(80 to listOf(50, 80, 110, 290, 90, 120, null), restsAfterUpdate(before.size))
    }

    @Test
    fun updateKeepsRestsAlreadyInTenSecondSteps() = runTest {
        createVersion5(defaultRest = 90, exerciseRests = listOf(null, 30, 300))
        assertEquals(90 to listOf(null, 30, 300), restsAfterUpdate(3))
    }

    /** 규칙이 SQL과 Kotlin 두 곳에 있다. 업데이트와 백업 가져오기의 결과가 갈리면 여기서 걸린다. */
    @Test
    fun updateRoundsRestsLikeBackupImport() = runTest {
        val before = (1..310).toList()
        createVersion5(defaultRest = 45, exerciseRests = before)
        assertEquals(roundToRestStep(45) to before.map(::roundToRestStep), restsAfterUpdate(before.size))
    }

    /** 진행 중인 운동이 있는 채로 업데이트한다(#213). 원래 시작 시각이 남고 시간이 계속 흐른다. */
    @Test
    fun updateKeepsTheWorkoutInProgressRunning() = runTest {
        helper.createDatabase(1).apply {
            SAMPLE_ROWS.forEach(::execSQL)
            close()
        }
        helper.runMigrationsAndValidate(6, NextSetDatabase.MIGRATIONS.toList()).apply {
            execSQL("INSERT INTO workout (id, routine_id, routine_name, started_at, finished_at) VALUES (2, 1, '표본 루틴', 5000, NULL)")
            close()
        }
        val database = NextSetDatabase.build(context, file.absolutePath)
        try {
            val workouts = listOf(1L, 2L).map { database.workoutDao().getWorkout(it)!! }
            assertEquals(listOf(true to 0L, true to 5000L), workouts.map { it.isStarted to it.startedAt })
            assertEquals(2L, database.workoutDao().getInProgressId())
        } finally {
            database.close()
        }
    }

    private suspend fun wrInDao(database: NextSetDatabase): Int? =
        database.workoutDao().bestWeightReps("sample", WorkoutDao.NO_SET)?.weightG

    private companion object {
        /** 버전 1 스키마의 표본 행. 값은 지어냈다. */
        val SAMPLE_ROWS = listOf(
            "INSERT INTO exercise (id, name_ko, name_en, aliases, body_part, sub_part, equipment, record_type, is_builtin, is_archived) " +
                "VALUES ('sample', '표본 종목', NULL, '', 'CHEST', NULL, 'BARBELL', 'WEIGHT_REPS', 0, 0)",
            "INSERT INTO routine (id, name, position) VALUES (1, '표본 루틴', 0)",
            "INSERT INTO routine_exercise (routine_id, exercise_id, position, set_count) VALUES (1, 'sample', 0, 3)",
            "INSERT INTO workout (id, routine_id, routine_name, started_at, finished_at) VALUES (1, 1, '표본 루틴', 0, 1000)",
            "INSERT INTO workout_exercise (id, workout_id, exercise_id, position, record_type) VALUES (1, 1, 'sample', 0, 'WEIGHT_REPS')",
            "INSERT INTO workout_set (workout_exercise_id, position, weight_g, reps, completed_at) VALUES (1, 0, 60000, 10, 500)",
            "INSERT INTO app_settings (id, default_rest_seconds, theme_mode, pinned_routine_id, builtin_seed_version, notification_prompt_declined) " +
                "VALUES (1, 120, 'SYSTEM', 1, 1, 0)",
        )
    }
}
