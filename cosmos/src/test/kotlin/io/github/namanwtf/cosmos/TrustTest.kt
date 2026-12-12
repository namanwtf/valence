package io.github.namanwtf.cosmos

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrustTest {
    private val engram = "io.github.namanwtf.engram"
    private val a = "a1".repeat(32)
    private val b = "b2".repeat(32)
    private val c = "c3".repeat(32)
    private fun colons(hex: String) = hex.uppercase().chunked(2).joinToString(":")

    @Test fun normalizeAcceptsCommonForms() {
        assertEquals(a, TrustPolicy.normalize(a))
        assertEquals(a, TrustPolicy.normalize(a.uppercase()))
        assertEquals(a, TrustPolicy.normalize(colons(a)))
        assertEquals(a, TrustPolicy.normalize(a.chunked(2).joinToString(" ")))
        assertEquals(a, TrustPolicy.normalize("  ${colons(a).lowercase()}\n"))
        assertEquals(a, TrustPolicy.normalize("A1:a1 " + a.drop(4)))
    }

    @Test fun normalizeRejectsWhatIsNotASha256() {
        for (bad in listOf("", "   ", a.dropLast(1), a + "0", "g".repeat(64), a.dropLast(2) + "-x", "sha256:$a", colons(a).replace(":", "-"),
            "0x" + a.drop(2), "1".repeat(40))) {
            assertNull(TrustPolicy.normalize(bad), bad)
        }
    }

    @Test fun trustedOnlyWhenEverySignerIsPinnedForThatPackage() {
        val policy = TrustPolicy(mapOf(engram to setOf(colons(a), b)))
        assertTrue(policy.isTrusted(engram, listOf(a)))
        assertTrue(policy.isTrusted(engram, listOf(colons(b))))
        assertTrue(policy.isTrusted(engram, listOf(a.uppercase(), b)))
        assertFalse(policy.isTrusted(engram, listOf(a, c)), "an extra unknown signer")
        assertFalse(policy.isTrusted(engram, emptyList()), "no certificate presented")
        assertFalse(policy.isTrusted(engram, listOf("not a fingerprint")))
        assertFalse(policy.isTrusted(engram, listOf(a, "garbage")))
        assertFalse(policy.isTrusted("io.github.namanwtf.evil", listOf(a)), "package not pinned")
        assertFalse(policy.isTrusted("$engram.debug", listOf(a)))
    }

    @Test fun pinsAreNotSharedBetweenPackages() {
        val policy = TrustPolicy(mapOf(engram to setOf(a), "io.github.namanwtf.orbit" to setOf(b)))
        assertFalse(policy.isTrusted(engram, listOf(b)))
        assertTrue(policy.isTrusted("io.github.namanwtf.orbit", listOf(b)))
    }

    @Test fun malformedPinsAreDropped() {
        val policy = TrustPolicy(mapOf(engram to setOf("nope", ""), "io.github.namanwtf.orbit" to setOf("x", c)))
        assertEquals(setOf("io.github.namanwtf.orbit"), policy.packages)
        assertFalse(policy.isTrusted(engram, listOf("nope")))
        assertTrue(policy.isTrusted("io.github.namanwtf.orbit", listOf(c)))
    }

    private val config = """
        {"v":1,"comment":"pinned providers","providers":[
          {"package":"$engram","sha256":["${colons(a)}"],"debugOnly":false},
          {"package":"$engram","sha256":["$b"],"debugOnly":true},
          {"package":"io.github.namanwtf.orbit","sha256":["$c","not-hex"]},
          {"package":"io.github.namanwtf.kaon","sha256":["$a"],"debugOnly":true},
          {"package":"","sha256":["$a"]},
          {"sha256":["$a"]},
          {"package":"io.github.namanwtf.atom","sha256":"$a"},
          "junk"
        ]}
    """.trimIndent()

    @Test fun releaseConfigDropsDebugOnlyEntries() {
        val policy = assertNotNull(TrustConfig.parse(config, forRelease = true))
        assertEquals(setOf(engram, "io.github.namanwtf.orbit"), policy.packages)
        assertTrue(policy.isTrusted(engram, listOf(a)))
        assertFalse(policy.isTrusted(engram, listOf(b)), "debug certificate in a release build")
        assertTrue(policy.isTrusted("io.github.namanwtf.orbit", listOf(c)), "missing debugOnly means release")
        assertFalse(policy.isTrusted("io.github.namanwtf.kaon", listOf(a)))
    }

    @Test fun debugConfigKeepsDebugOnlyEntriesAndMergesThem() {
        val policy = assertNotNull(TrustConfig.parse(config, forRelease = false))
        assertEquals(setOf(engram, "io.github.namanwtf.orbit", "io.github.namanwtf.kaon"), policy.packages)
        assertTrue(policy.isTrusted(engram, listOf(a, b)))
        assertTrue(policy.isTrusted("io.github.namanwtf.kaon", listOf(a)))
        assertFalse(policy.isTrusted("io.github.namanwtf.atom", listOf(a)), "sha256 must be an array")
    }

    @Test fun releaseKeepsAnEntryOnlyWhenDebugOnlyIsMissingOrFalse() {
        for (value in listOf("1", "0", "\"yes\"", "\"false\"", "{}", "[]", "null", "true", "\"\"")) {
            val text = """{"v":1,"providers":[{"package":"$engram","sha256":["$a"],"debugOnly":$value}]}"""
            assertEquals(emptySet(), assertNotNull(TrustConfig.parse(text, forRelease = true)).packages, "debugOnly=$value")
            assertTrue(assertNotNull(TrustConfig.parse(text, forRelease = false)).isTrusted(engram, listOf(a)), "debugOnly=$value")
        }
        for (entry in listOf("\"debugOnly\":false,", "")) {
            val text = """{"v":1,"providers":[{${entry}"package":"$engram","sha256":["$a"]}]}"""
            assertTrue(assertNotNull(TrustConfig.parse(text, forRelease = true)).isTrusted(engram, listOf(a)), entry)
        }
    }

    @Test fun unusableConfigIsNull() {
        for (bad in listOf("", "garbage", "[]", """{"providers":[]}""", """{"v":2,"providers":[]}""", """{"v":"1","providers":[]}""",
            """{"v":1}""", """{"v":1,"providers":{}}""")) {
            assertNull(TrustConfig.parse(bad, forRelease = true), bad)
        }
        assertEquals(emptySet(), assertNotNull(TrustConfig.parse("""{"v":1,"providers":[]}""", forRelease = true)).packages)
    }
}
