package com.example.pulseworkout

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.example.pulseworkout.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackupTest {
    private val repo = Repository(ApplicationProvider.getApplicationContext<Context>())

    @Test fun roundTripPreservesProfileAndWorkout() {
        val state = AppState(profile = Profile(name = "Alex", weights = mutableListOf(WeightPoint("2026-12-01", weight = 80.0))),
            workouts = mutableListOf(Workout("w1", "2026-12-01", "s1", entries = mutableListOf(Entry(exerciseId = "e", weight = 12.75, reps = 7)))))
        val restored = repo.readBackup(repo.exportBackup(state))
        assertEquals("Alex", restored.profile.name)
        assertEquals(80.0, restored.profile.weights.single().weight, 0.0)
        assertEquals(12.75, restored.workouts.single().entries.single().weight, 0.0)
        assertEquals(7, restored.workouts.single().entries.single().reps)
    }

    @Test fun rejectsWrongAndFutureFormats() {
        for (text in listOf("{}", "{\"format\":\"OTHER\",\"version\":1,\"state\":{}}", "{\"format\":\"BETR-backup\",\"version\":2,\"state\":{}}")) {
            assertTrue(runCatching { repo.readBackup(text) }.isFailure)
        }
    }
}

