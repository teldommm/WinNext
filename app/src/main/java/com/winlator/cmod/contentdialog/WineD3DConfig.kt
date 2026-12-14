package com.winlator.cmod.contentdialog

import com.winlator.cmod.core.EnvVars
import com.winlator.cmod.core.GpuSpoof
import com.winlator.cmod.core.KeyValueSet

object WineD3DConfig {
    private const val MAX_PCI_ID = 0xffffL

    fun setEnvVars(config: KeyValueSet, graphicsDriverConfig: Map<String, String>, vars: EnvVars) {
        val spoof = GpuSpoof.fromMap(graphicsDriverConfig)
        val vendorId = GpuSpoof.parseId(spoof.vendorId)
        val deviceId = GpuSpoof.parseId(spoof.deviceId)
        val settings = buildString {
            append("csmt=0x").append(config.get("csmt"))
            append(",strict_shader_math=0x").append(config.get("strict_shader_math"))
            append(",OffscreenRenderingMode=").append(config.get("OffscreenRenderingMode"))
            append(",VideoMemorySize=").append(config.get("videoMemorySize"))
            // Wine's PCI overrides accept 16-bit values. Write decimal to avoid octal parsing.
            if (deviceId in 1..MAX_PCI_ID) append(",VideoPciDeviceID=").append(deviceId)
            if (vendorId in 1..MAX_PCI_ID) append(",VideoPciVendorID=").append(vendorId)
            append(",renderer=").append(config.get("renderer"))
        }
        vars.put("WINE_D3D_CONFIG", settings)
    }
}
