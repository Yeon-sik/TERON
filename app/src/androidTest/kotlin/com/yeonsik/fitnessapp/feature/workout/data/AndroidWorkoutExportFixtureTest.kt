package com.yeonsik.fitnessapp.feature.workout.data

import android.content.Context
import android.os.SystemClock
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yeonsik.fitness.shared.core.account.AccountScope
import com.yeonsik.fitness.shared.feature.cardio.model.CardioActivityType
import com.yeonsik.fitness.shared.feature.cardio.model.CardioEnvironment
import com.yeonsik.fitness.shared.feature.cardio.model.CardioLocationSample
import com.yeonsik.fitness.shared.feature.exercise.model.LoadState
import com.yeonsik.fitness.shared.feature.workout.api.WorkoutCompletion
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutSetInput
import com.yeonsik.fitnessapp.backup.LocalDataBackupService
import com.yeonsik.fitnessapp.core.database.FitnessRoomDatabase
import com.yeonsik.fitnessapp.core.database.RoomTransactionRunner
import com.yeonsik.fitnessapp.core.database.backup.RoomBackupDatabaseStorage
import com.yeonsik.fitnessapp.exercise.ExerciseFamilyCatalog
import com.yeonsik.fitnessapp.exercise.ExerciseMasterAdapter
import com.yeonsik.fitnessapp.feature.cardio.application.CardioSessionApplicationService
import com.yeonsik.fitnessapp.feature.cardio.data.CardioRepository
import com.yeonsik.fitnessapp.feature.routine.data.RoutineRepository
import com.yeonsik.fitnessapp.integration.transfer.WorkoutTransferService
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Produce the same documents as Settings → Export using only a private in-memory Room database. */
@RunWith(AndroidJUnit4::class)
class AndroidWorkoutExportFixtureTest {
    @Test fun exportOutdoorCardioWithAcceptedRouteAndHeartRate() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val owner = AccountScope("android-ios-outdoor-fixture")
        val room = Room.inMemoryDatabaseBuilder(context, FitnessRoomDatabase::class.java).build()
        try {
            val cardio = CardioRepository(room, owner.ownerId)
            val sessions = CardioSessionApplicationService(cardio, WorkoutRepositoryImplementation(room, context),
                RoomTransactionRunner(room), owner.ownerId)
            val start = sessions.start(owner, CardioActivityType.RUNNING, LocalDate.now().toString(), CardioEnvironment.OUTDOOR)
            val longitudes = listOf(127.0, 127.0001, 127.0002)
            // The production recorder uses wall-clock time. Keep all synthetic fixes inside the completed session.
            SystemClock.sleep(3_000)
            for ((index, longitude) in longitudes.withIndex()) {
                val fix = CardioLocationSample(37.0, longitude, 3f, start.startedAtEpochMillis + index * 1_500L, 6f)
                assertTrue(cardio.acceptLocation(start.recordId, fix).accepted)
            }
            val completed = sessions.finish(owner, start.recordId, 148)
            assertEquals("completed", completed.status)
            assertEquals(3, completed.acceptedPointCount)
            assertEquals(17.76, completed.distanceMeters, 0.1)
            assertTrue(completed.activeDurationMillis >= 3_000)
            assertEquals(148.0, requireNotNull(completed.averageHeartRateBpm), 0.0)

            val directory = context.cacheDir.resolve("ios-workout-export").apply { mkdirs() }
            val transfer = directory.resolve("android-cardio-transfer-v2.json")
            val backup = directory.resolve("android-cardio-backup.json")
            transfer.outputStream().use { WorkoutTransferService(WorkoutInterchangeRepository(room, context), owner.ownerId).writeJson(it) }
            backup.outputStream().use { LocalDataBackupService(RoomBackupDatabaseStorage(room), owner.ownerId, owner.ownerId).writeBackup(it) }
            val exported = JSONObject(transfer.readText(Charsets.UTF_8)).getJSONArray("workouts")
            assertEquals(1, exported.length())
            val session = exported.getJSONObject(0)
            assertEquals(start.recordId, session.getString("sourceRecordId"))
            val exercise = session.getJSONArray("exercises").getJSONObject(0)
            assertEquals("cardio_running", exercise.getString("storageExerciseId"))
            assertEquals("time", exercise.getString("recordType"))
            assertEquals(completed.activeDurationMillis / 1_000, exercise.getJSONArray("sets").getJSONObject(0).getLong("durationSeconds"))

            val tables = JSONObject(backup.readText(Charsets.UTF_8)).getJSONObject("tables")
            val records = tables.getJSONArray("workout_records")
            assertEquals(1, records.length())
            assertEquals(start.recordId, records.getJSONObject(0).getString("id"))
            assertEquals(148, records.getJSONObject(0).getInt("average_heart_rate"))
            val gps = tables.getJSONArray("cardio_sessions").getJSONObject(0)
            assertEquals(start.recordId, gps.getString("record_id"))
            assertEquals("outdoor", gps.getString("environment"))
            assertEquals(completed.distanceMeters, gps.getDouble("distance_meters"), 1e-6)
            assertEquals(3, gps.getInt("accepted_point_count"))
            val route = tables.getJSONArray("cardio_route_points")
            assertEquals(3, route.length())
            val exportedPoints = (0 until route.length()).map(route::getJSONObject).sortedBy { it.getLong("captured_at_epoch_ms") }
            for ((index, point) in exportedPoints.withIndex()) {
                assertEquals(start.recordId, point.getString("record_id"))
                assertEquals(start.startedAtEpochMillis + index * 1_500L, point.getLong("captured_at_epoch_ms"))
                assertEquals(37.0, point.getDouble("latitude"), 0.0)
                assertEquals(longitudes[index], point.getDouble("longitude"), 1e-9)
            }
        } finally { room.close() }
    }

    @Test fun exportSelectedOwnersActualTransferAndBackup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val owner = AccountScope("android-ios-export-fixture")
        val other = AccountScope("android-ios-other-fixture")
        val catalog = ExerciseFamilyCatalog.load(context).runtimeCatalog()
        val bench = "chest_barbell_flat_bench_press"
        val plank = "abs_bodyweight_plank"
        val assistance = "back_machine_assisted_pull_up"
        val resistance = WorkoutSetInput(45.359237, 10, null, null, null, null, 2, 90, true,
            LoadState.EXTERNAL_LOAD, 100.0, MassUnit.LB)
        val timed = WorkoutSetInput(null, null, 45, null, null, null, null, null, true,
            LoadState.BODYWEIGHT, null, null)
        val assisted = WorkoutSetInput(null, 8, null, null, MassUnit.LB.toKg(35.0), null, 1, 60, true,
            LoadState.ASSISTED, 35.0, MassUnit.LB)
        val room = Room.inMemoryDatabaseBuilder(context, FitnessRoomDatabase::class.java).build()
        try {
            val workouts = WorkoutRepositoryImplementation(room, context)
            fun complete(scope: AccountScope, routineName: String, title: String, inputs: List<Pair<String, WorkoutSetInput>>): String {
                val routines = RoutineRepository(room, context, scope.ownerId)
                val routineID = requireNotNull(routines.createRoutine(scope, routineName))
                for ((id, _) in inputs) {
                    val draft = ExerciseMasterAdapter.toRoutineExerciseDraft(requireNotNull(catalog.preset(id)))
                    assertTrue(routines.addExercise(scope, routineID, draft))
                }
                val sessionID = workouts.createSessionFromRoutine(scope, LocalDate.now().toString(), title, routineID,
                    routines.routineExercises(scope, routineID))
                val exercises = requireNotNull(workouts.loadSession(scope, sessionID)).exercises
                assertEquals(inputs.map { it.first }, exercises.map { it.exerciseId })
                for ((exercise, input) in exercises.zip(inputs.map { it.second })) {
                    workouts.ensureInitialSet(scope, sessionID, exercise.id)
                    val setID = requireNotNull(workouts.loadExerciseDetail(scope, sessionID, exercise.id)).sets.single().id
                    assertTrue(workouts.updateTypedSet(scope, sessionID, setID, input))
                }
                assertEquals(WorkoutCompletion.COMPLETED, workouts.completeIfEligible(scope, sessionID))
                return sessionID
            }
            val session = complete(owner, "Android Transfer Routine", "Android Transfer Strength",
                listOf(bench to resistance, plank to timed, assistance to assisted))
            val otherSession = complete(other, "OtherOwnerSentinel routine", "OtherOwnerSentinel workout", listOf(bench to resistance))
            val directory = context.cacheDir.resolve("ios-workout-export").apply { mkdirs() }
            val transfer = directory.resolve("android-workout-transfer-v2.json")
            val backup = directory.resolve("android-workout-backup.json")
            transfer.outputStream().use { WorkoutTransferService(WorkoutInterchangeRepository(room, context), owner.ownerId).writeJson(it) }
            backup.outputStream().use { LocalDataBackupService(RoomBackupDatabaseStorage(room), owner.ownerId, owner.ownerId).writeBackup(it) }
            for (file in listOf(transfer, backup)) {
                val raw = file.readText(Charsets.UTF_8)
                assertTrue(raw.contains(session))
                assertFalse(raw.contains(otherSession))
                assertFalse(raw.contains("OtherOwnerSentinel"))
            }
            val exported = JSONObject(transfer.readText()).getJSONArray("workouts")
            assertEquals(1, exported.length())
            val movements = exported.getJSONObject(0).getJSONArray("exercises")
            assertEquals(3, movements.length())
            val first = movements.getJSONObject(0).getJSONArray("sets").getJSONObject(0)
            assertEquals(100.0, first.getDouble("inputLoadValue"), 0.0)
            assertEquals("lb", first.getString("inputLoadUnit"))
            assertEquals(45.359237, first.getDouble("weightKg"), 1e-9)
            assertEquals(10, first.getInt("reps"))
            assertEquals(2, first.getInt("rir"))
            assertEquals(45, movements.getJSONObject(1).getJSONArray("sets").getJSONObject(0).getInt("durationSeconds"))
            assertEquals(MassUnit.LB.toKg(35.0), movements.getJSONObject(2).getJSONArray("sets").getJSONObject(0)
                .getDouble("assistedWeightKg"), 1e-9)
            val tables = JSONObject(backup.readText()).getJSONObject("tables")
            assertEquals(1, tables.getJSONArray("routines").length())
            assertEquals(3, tables.getJSONArray("routine_exercises").length())
            assertEquals(3, tables.getJSONArray("workout_sets").length())
        } finally { room.close() }
    }
}
