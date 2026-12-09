package org.bop.dictation.profiler

import android.app.Application
import android.content.Context
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HardwareProfilerTest {

    private lateinit var context: Context
    private lateinit var profiler: HardwareProfiler

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        profiler = HardwareProfiler(context)
    }

    @Test
    fun testDefaultAccelerationIsRecordedAndRetrieved() {
        val initialProvider = profiler.getVerifiedProvider()
        assertThat(initialProvider).isAnyOf(AccelerationBackend.CPU, AccelerationBackend.NNAPI)

        // When NNAPI verification succeeds
        profiler.recordProviderResult(AccelerationBackend.NNAPI, succeeded = true)
        assertThat(profiler.getVerifiedProvider()).isEqualTo(AccelerationBackend.NNAPI)

        // When verification fails, it permanently falls back to CPU
        profiler.recordProviderResult(AccelerationBackend.NNAPI, succeeded = false)
        assertThat(profiler.getVerifiedProvider()).isEqualTo(AccelerationBackend.CPU)
    }

    @Test
    fun testProfileContainsAccelerationBackend() {
        val profile = profiler.profile()
        assertThat(profile.preferredAcceleration).isNotNull()
        assertThat(profile.totalRamMb).isAtLeast(0L)
        assertThat(profile.cpuCores).isAtLeast(1)
    }
}
