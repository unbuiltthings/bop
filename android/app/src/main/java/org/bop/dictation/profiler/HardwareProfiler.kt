package org.bop.dictation.profiler

import android.app.ActivityManager
import android.content.Context
import android.os.Build

class HardwareProfiler(private val context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("bop_hardware_profile", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_VERIFIED_PROVIDER = "verified_provider"
    }

    fun getVerifiedProvider(): AccelerationBackend {
        val saved = prefs.getString(KEY_VERIFIED_PROVIDER, null)
        if (saved != null) {
            return runCatching { AccelerationBackend.valueOf(saved) }.getOrDefault(AccelerationBackend.CPU)
        }

        // Safe heuristic probe baseline: NNAPI is viable on 64-bit devices running Android 9+ (API 28+)
        val candidate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && Build.SUPPORTED_ABIS.firstOrNull()?.contains("64") == true) {
            AccelerationBackend.NNAPI
        } else {
            AccelerationBackend.CPU
        }
        return candidate
    }

    fun recordProviderResult(backend: AccelerationBackend, succeeded: Boolean) {
        val chosen = if (succeeded) backend else AccelerationBackend.CPU
        prefs.edit().putString(KEY_VERIFIED_PROVIDER, chosen.name).apply()
    }

    fun profile(): DeviceProfile {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)

        val totalRamMb = memoryInfo.totalMem / (1024 * 1024)
        val availableRamMb = memoryInfo.availMem / (1024 * 1024)
        val cpuCores = Runtime.getRuntime().availableProcessors()

        val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        val supportedAbis = Build.SUPPORTED_ABIS.toList()

        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL
        } else {
            Build.HARDWARE
        }

        val socManufacturer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MANUFACTURER
        } else {
            Build.MANUFACTURER
        }

        val tier = when {
            totalRamMb >= 8000 -> DeviceTier.FLAGSHIP
            totalRamMb >= 4000 -> DeviceTier.MID_RANGE
            else -> DeviceTier.LOW_END
        }

        return DeviceProfile(
            totalRamMb = totalRamMb,
            availableRamMb = availableRamMb,
            cpuCores = cpuCores,
            socModel = socModel.ifBlank { "Unknown SoC" },
            socManufacturer = socManufacturer.ifBlank { "Generic" },
            primaryAbi = primaryAbi,
            supportedAbis = supportedAbis,
            hasNeonSupport = primaryAbi.contains("arm64") || primaryAbi.contains("v7a"),
            deviceTier = tier,
            preferredAcceleration = getVerifiedProvider()
        )
    }
}
