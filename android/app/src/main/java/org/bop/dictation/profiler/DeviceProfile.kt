package org.bop.dictation.profiler

enum class DeviceTier {
    LOW_END,    // < 4GB RAM
    MID_RANGE,  // 4GB - 7GB RAM
    FLAGSHIP    // >= 8GB RAM
}

enum class AccelerationBackend(val providerName: String) {
    CPU("cpu"),
    NNAPI("nnapi"),
    VULKAN("vulkan")
}

data class DeviceProfile(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val cpuCores: Int,
    val socModel: String,
    val socManufacturer: String,
    val primaryAbi: String,
    val supportedAbis: List<String>,
    val hasNeonSupport: Boolean = true,
    val deviceTier: DeviceTier,
    val preferredAcceleration: AccelerationBackend = AccelerationBackend.CPU
) {
    val is64Bit: Boolean
        get() = primaryAbi.contains("64")

    val isArmV8: Boolean
        get() = primaryAbi.startsWith("arm64-v8a")
}
