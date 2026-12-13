package io.github.namanwtf.valence.search

import io.github.namanwtf.cosmos.TrustConfig
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AtomTrustTest {
    private val atom = "io.github.namanwtf.atom"
    private val pinned = "ab".repeat(32)
    private val other = "cd".repeat(32)
    private val policy = assertNotNull(
        TrustConfig.parse("""{"v":1,"providers":[{"package":"$atom","sha256":["$pinned"]}]}""", forRelease = true),
    )
    private val none = assertNotNull(TrustConfig.parse("""{"v":1,"providers":[]}""", forRelease = true))

    @Test
    fun thePinnedCertificateIsAtom() {
        assertTrue(Atom.allows(policy, atom, debug = false) { listOf(pinned) })
        assertTrue(Atom.allows(policy, atom, debug = true) { listOf(pinned) })
    }

    @Test
    fun anotherCertificateIsNotEvenInADebugBuild() {
        assertFalse(Atom.allows(policy, atom, debug = false) { listOf(other) })
        assertFalse(Atom.allows(policy, atom, debug = true) { listOf(other) })
        // an extra signer is not trusted either
        assertFalse(Atom.allows(policy, atom, debug = false) { listOf(pinned, other) })
        // nor a package Android cannot read
        assertFalse(Atom.allows(policy, atom, debug = false) { emptyList() })
    }

    @Test
    fun withoutAPinOnlyADebugBuildGoesByName() {
        assertFalse(Atom.allows(none, atom, debug = false) { listOf(pinned) })
        assertFalse(Atom.allows(null, atom, debug = false) { listOf(pinned) })
        assertTrue(Atom.allows(none, "$atom.debug", debug = true) { emptyList() })
        assertTrue(Atom.allows(null, atom, debug = true) { emptyList() })
    }
}
