package com.winlator.cmod.core

/**
 * GPU identity the Vulkan wrapper reports instead of the real device (the WRAPPER_* spoof
 * variables of both wrappers, mesa26 and legacy). Every field is optional: an empty field keeps
 * the driver's own value.
 *
 * Stored in the container / shortcut graphicsDriverConfig ("key=value;key=value"), one key per
 * field, only for the fields that are set.
 *
 *   field          config key           env var                   example
 *   vendorId       spoofVendorId        WRAPPER_VENDOR_ID         0x10de
 *   deviceId       spoofDeviceId        WRAPPER_DEVICE_ID         0x2684
 *   deviceName     spoofDeviceName      WRAPPER_DEVICE_NAME       NVIDIA GeForce RTX 4090
 *   driverId       spoofDriverId        WRAPPER_DRIVER_ID         4
 *   driverName     spoofDriverName      WRAPPER_DRIVER_NAME       NVIDIA
 *   driverInfo     spoofDriverInfo      WRAPPER_DRIVER_INFO       560.94
 *   driverVersion  spoofDriverVersion   WRAPPER_DRIVER_VERSION    560.94 or 0x8c178000
 *
 * Vendor ID and Device ID also become WineD3D's VideoPciVendorID / VideoPciDeviceID when set
 * (16-bit values only, and Wine only uses pairs it knows); the launch rules live in
 * core/engine/graphics/graphics_config.cpp.
 *
 * IDs are decimal or 0x hexadecimal (the wrappers parse both, a leading 0 is not octal). The
 * driver version is a raw number or a dotted version, which the wrapper encodes for the
 * reported vendor.
 */
data class GpuSpoof(
    val vendorId: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val driverId: String = "",
    val driverName: String = "",
    val driverInfo: String = "",
    val driverVersion: String = ""
) {
    private fun fields(): List<String> =
        listOf(vendorId, deviceId, deviceName, driverId, driverName, driverInfo, driverVersion)

    val isEmpty: Boolean get() = fields().all { it.isBlank() }

    /** Every field passes [isValidId] / [isValidDriverVersion]. */
    val isValid: Boolean
        get() = isValidId(vendorId) && isValidId(deviceId) && isValidId(driverId) &&
            isValidDriverVersion(driverVersion)

    /** Trimmed, with the characters the config format can't hold removed. */
    fun normalized(): GpuSpoof = fromFields(
        nativeNormalized(vendorId, deviceId, deviceName, driverId, driverName, driverInfo, driverVersion)
    )

    /** [config] with the spoof keys replaced by this spoof (unset fields are left out). */
    fun writeTo(config: String?): String = nativeWriteTo(
        vendorId, deviceId, deviceName, driverId, driverName, driverInfo, driverVersion, config
    )

    companion object {
        init {
            System.loadLibrary("winlite_core")
        }

        /** VK_MAX_PHYSICAL_DEVICE_NAME_SIZE / VK_MAX_DRIVER_NAME_SIZE / VK_MAX_DRIVER_INFO_SIZE
         *  minus the terminator. */
        const val MAX_TEXT_LENGTH = 255

        /** Empty, or a decimal / 0x hexadecimal number that fits in 32 bits. */
        @JvmStatic
        fun isValidId(value: String): Boolean = nativeIsValidId(value)

        /** The value of a decimal / 0x hexadecimal ID, or -1 when empty or malformed. */
        @JvmStatic
        fun parseId(value: String?): Long = nativeParseId(value)

        /** Empty, a raw 32-bit number, or a dotted version (2 to 4 parts). */
        @JvmStatic
        fun isValidDriverVersion(value: String): Boolean = nativeIsValidDriverVersion(value)

        /** Drops the characters graphicsDriverConfig can't hold (';' separates entries, the
         *  parser splits on '=') and line breaks; caps the length. */
        @JvmStatic
        fun sanitizeText(value: String): String = nativeSanitizeText(value)

        /** Keeps only what an ID can contain (digits, hex digits, the x of 0x). */
        @JvmStatic
        fun sanitizeId(value: String): String = nativeSanitizeId(value)

        /** Digits, dots and hex characters, for a raw or dotted driver version. */
        @JvmStatic
        fun sanitizeVersion(value: String): String = nativeSanitizeVersion(value)

        /** Reads the spoof keys of a "key=value;key=value" graphicsDriverConfig. */
        @JvmStatic
        fun fromConfig(config: String?): GpuSpoof {
            return fromFields(nativeFromConfig(config))
        }

        private fun fromFields(values: Array<String>): GpuSpoof = GpuSpoof(
            vendorId = values[0],
            deviceId = values[1],
            deviceName = values[2],
            driverId = values[3],
            driverName = values[4],
            driverInfo = values[5],
            driverVersion = values[6],
        )

        @JvmStatic private external fun nativeIsValidId(value: String): Boolean
        @JvmStatic private external fun nativeParseId(value: String?): Long
        @JvmStatic private external fun nativeIsValidDriverVersion(value: String): Boolean
        @JvmStatic private external fun nativeSanitizeText(value: String): String
        @JvmStatic private external fun nativeSanitizeId(value: String): String
        @JvmStatic private external fun nativeSanitizeVersion(value: String): String
        @JvmStatic private external fun nativeNormalized(
            vendorId: String, deviceId: String, deviceName: String, driverId: String,
            driverName: String, driverInfo: String, driverVersion: String
        ): Array<String>
        @JvmStatic private external fun nativeWriteTo(
            vendorId: String, deviceId: String, deviceName: String, driverId: String,
            driverName: String, driverInfo: String, driverVersion: String, config: String?
        ): String
        @JvmStatic private external fun nativeFromConfig(config: String?): Array<String>
    }
}
