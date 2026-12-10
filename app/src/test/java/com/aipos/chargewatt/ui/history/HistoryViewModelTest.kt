package com.aipos.chargewatt.ui.history

import android.net.Uri
import com.aipos.chargewatt.data.repository.SessionRepository
import com.aipos.chargewatt.domain.model.ChargingSessionSummary
import com.aipos.chargewatt.domain.model.LifetimeStats
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.SessionDetailData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun requestAndConfirmDelete_removesSessionFromState() = runTest {
        val repo = FakeSessionRepository(
            initial = listOf(
                ChargingSessionSummary(
                    id = 42L,
                    startTimeEpochMs = 1_700_000_000_000L,
                    endTimeEpochMs = 1_700_001_200_000L,
                    startLevelPct = 20,
                    endLevelPct = 80,
                    peakWatts = 48.4,
                    avgWatts = 39.2,
                    maxTempCelsius = 35.1,
                    accumulatedWh = 13.0,
                    plugSource = PlugSource.AC,
                    isActive = false,
                )
            )
        )
        val vm = HistoryViewModel(repo)
        advanceUntilIdle()

        assertEquals(1, vm.state.value.sessions.size)

        vm.onEvent(HistoryEvent.RequestDelete(42L))
        assertEquals(42L, vm.state.value.pendingDeleteId)

        vm.onEvent(HistoryEvent.ConfirmDelete)
        advanceUntilIdle()

        assertNull(vm.state.value.pendingDeleteId)
        assertEquals(0, vm.state.value.sessions.size)
    }
}

private class FakeSessionRepository(
    initial: List<ChargingSessionSummary>,
) : SessionRepository {
    private val sessions = MutableStateFlow(initial)

    override fun observeSessions(): Flow<List<ChargingSessionSummary>> = sessions

    override fun observeLifetimeStats(): Flow<LifetimeStats> = sessions.map { list ->
        LifetimeStats(
            sessionCount = list.size,
            highestPeakWatts = list.maxOfOrNull { it.peakWatts } ?: 0.0,
            totalEnergyWh = list.sumOf { it.accumulatedWh },
        )
    }

    override fun observeSessionDetail(sessionId: Long): Flow<SessionDetailData?> = sessions.map { list ->
        list.firstOrNull { it.id == sessionId }?.let { SessionDetailData(it, emptyList()) }
    }

    override suspend fun deleteSession(sessionId: Long) {
        sessions.update { list -> list.filterNot { it.id == sessionId } }
    }

    override suspend fun exportSessionToCsvUri(sessionId: Long): Result<Uri> =
        Result.failure(UnsupportedOperationException("Not needed in unit test"))
}

