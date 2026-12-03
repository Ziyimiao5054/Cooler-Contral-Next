package dev.cooler.control.vendor

import dev.cooler.control.brand.BrandRegistry
import dev.cooler.control.protocol.ProtocolFactory

/**
 * Build-flavour seam between this repository and the non-public protocol implementations.
 *
 * This is the **open** variant: it registers the public vendors (RedMagic, fully controllable) plus
 * an identification-only entry for 燃冰, whose protocol is not part of the public source. A clean
 * clone therefore builds, controls RedMagic coolers, and honestly reports that it cannot drive a
 * 燃冰 unit.
 *
 * The `proprietary` flavour replaces this file (same FQN, different source set) with one that adds
 * the 燃冰 implementation. That source set is git-ignored: see `.gitignore` →
 * `/app/src/proprietary/`.
 */
object VendorEntry {

    /** True when this build ships at least one private protocol implementation. */
    val providesProtocols: Boolean = false

    fun install(registry: BrandRegistry, factory: ProtocolFactory) {
        PublicVendors.registerRedmagic(registry, factory)
        PublicVendors.registerRanbingStub(registry)
    }
}
