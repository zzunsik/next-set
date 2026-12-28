package io.github.zzunsik.nextset.data.db

import android.content.Context
import androidx.room3.AutoMigration
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.room3.withReadTransaction
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 앱의 데이터베이스. 테이블은 docs/architecture.md "저장 스키마"의 일곱 개다.
 *
 * 드라이버는 기기와 JVM 테스트가 같은 SQLite를 쓰도록 [BundledSQLiteDriver]로 고정한다
 * (docs/architecture.md "데이터베이스").
 *
 * 버전 1은 첫 릴리스(v0.1.0)에 들어갔다. 엔티티를 바꾸면 버전을 올리고
 * [MIGRATIONS]나 `autoMigrations`에 더하고 마이그레이션 테스트를 넣는다(docs/architecture.md "스키마 버전 관리").
 */
@Database(
    entities = [
        ExerciseEntity::class,
        RoutineEntity::class,
        RoutineExerciseEntity::class,
        WorkoutEntity::class,
        WorkoutExerciseEntity::class,
        WorkoutSetEntity::class,
        AppSettingsEntity::class,
    ],
    version = NextSetDatabase.VERSION,
    exportSchema = true,
    autoMigrations = [
        // 2: app_settings.set_timer_alert_seconds(#114).
        AutoMigration(from = 1, to = 2),
        // 3: app_settings의 새 버전 확인 열 넷(#131).
        AutoMigration(from = 2, to = 3),
        // 4: app_settings.whats_new_seen_version(#147).
        AutoMigration(from = 3, to = 4),
        // 5: app_settings.rest_end_sound(#155).
        AutoMigration(from = 4, to = 5),
        // 7: workout.is_started(#213). 이미 있던 운동은 시작한 운동이다. 6은 아래 MIGRATIONS에 있다.
        AutoMigration(from = 6, to = 7),
    ],
)
abstract class NextSetDatabase : RoomDatabase() {
    internal abstract fun exerciseDao(): ExerciseDao

    internal abstract fun routineDao(): RoutineDao

    internal abstract fun workoutDao(): WorkoutDao

    internal abstract fun settingsDao(): SettingsDao

    internal abstract fun backupDao(): BackupDao

    /**
     * [tables]가 바뀔 때마다 [read]를 읽기 트랜잭션 하나에서 돌려 내보낸다.
     * 여러 테이블을 한 번에 읽어 서로 어긋난 중간 상태를 내보내지 않는다.
     */
    internal fun <T> observe(vararg tables: String, read: suspend () -> T): Flow<T> =
        invalidationTracker.createFlow(*tables, emitInitialState = true)
            .map { withReadTransaction { read() } }
            .distinctUntilChanged()

    companion object {
        const val FILE_NAME = "next-set.db"

        /** 스키마 버전. 바꾸면 `app/schemas/`에 새 JSON이 생긴다. */
        const val VERSION = 7

        /**
         * 6: 15초 단위로 저장한 휴식 시간을 10초 단위로 바꾼다(#217). 스키마는 5와 같고 값만 바뀐다.
         * 백업에서 가져올 때 쓰는 `roundToRestStep`과 같은 규칙이고, 둘이 같은지는 `MigrationTest`가 본다.
         */
        private val ROUND_REST_SECONDS = object : Migration(5, 6) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "UPDATE app_settings SET default_rest_seconds = MAX(10, (default_rest_seconds + 5) / 10 * 10) " +
                        "WHERE default_rest_seconds % 10 <> 0",
                )
                // 비어 있는(기본값을 따르는) 종목은 조건에 걸리지 않아 그대로다.
                connection.execSQL(
                    "UPDATE exercise SET rest_seconds = MAX(10, (rest_seconds + 5) / 10 * 10) WHERE rest_seconds % 10 <> 0",
                )
            }
        }

        /** 손으로 쓴 마이그레이션. 열을 더하기만 하는 버전은 위의 `autoMigrations`에 둔다. */
        val MIGRATIONS: Array<Migration> = arrayOf(ROUND_REST_SECONDS)

        fun build(context: Context): NextSetDatabase = build(context, context.getDatabasePath(FILE_NAME).absolutePath)

        /** [path]의 파일을 연다. 마이그레이션 테스트가 도우미로 만든 파일을 열 때도 쓴다. */
        fun build(context: Context, path: String): NextSetDatabase =
            Room.databaseBuilder<NextSetDatabase>(context, path)
                .configure()
                .build()

        /** 테스트용. 파일을 남기지 않는다. */
        fun inMemory(context: Context): NextSetDatabase =
            Room.inMemoryDatabaseBuilder<NextSetDatabase>(context)
                .configure()
                .build()

        private fun RoomDatabase.Builder<NextSetDatabase>.configure() =
            setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .addMigrations(*MIGRATIONS)
    }
}

internal object Tables {
    const val EXERCISE = "exercise"
    const val ROUTINE = "routine"
    const val ROUTINE_EXERCISE = "routine_exercise"
    const val WORKOUT = "workout"
    const val WORKOUT_EXERCISE = "workout_exercise"
    const val WORKOUT_SET = "workout_set"
    const val APP_SETTINGS = "app_settings"
}
