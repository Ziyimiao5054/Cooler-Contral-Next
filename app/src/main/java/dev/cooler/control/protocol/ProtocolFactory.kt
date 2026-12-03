package dev.cooler.control.protocol

/**
 * Maps a protocol id (carried by [dev.cooler.control.brand.BrandProfile.protocolId]) to an
 * implementation.
 *
 * The registry is populated by `VendorEntry.install(...)`, which differs per product flavour:
 * the `open` flavour installs nothing, the `proprietary` flavour installs the real brands.
 * Nothing here references a concrete brand.
 */
class ProtocolFactory {

    private val builders = LinkedHashMap<String, () -> CoolerProtocol>()

    fun register(protocolId: String, builder: () -> CoolerProtocol) {
        builders[protocolId] = builder
    }

    fun supports(protocolId: String?): Boolean = protocolId != null && builders.containsKey(protocolId)

    /**
     * Creates the implementation for [protocolId], falling back to [UnsupportedProtocol] so the
     * rest of the app never has to null-check.
     */
    fun create(protocolId: String?): CoolerProtocol {
        if (protocolId == null) return UnsupportedProtocol("unknown")
        val builder = builders[protocolId] ?: return UnsupportedProtocol(protocolId)
        return runCatching { builder() }.getOrElse { UnsupportedProtocol(protocolId) }
    }

    val registeredIds: Set<String> get() = builders.keys.toSet()

    val isEmpty: Boolean get() = builders.isEmpty()
}
