package com.team.anxiang

import com.team.anxiang.context.StructuredContextProvider
import com.team.anxiang.data.model.*
import com.team.anxiang.policy.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ShareContextTest {
    private val fallback = profile("generic", emptyMap())
    private fun profile(id: String, match: Map<String, String>) = SharePolicyProfile(id, id, match,
        setOf(FieldType.PHONE), setOf(FieldType.AMOUNT), setOf(FieldType.UNKNOWN), "合成测试规则")
    private fun context(platform: String? = "微信", audience: String? = "亲友", visibility: String? = "私聊") =
        ShareContext(platform, audience, visibility, ContextSource.STRUCTURED, CURRENT_POLICY_VERSION)

    @Test fun blankInputsRemainExplicitlyUnknown() = runBlocking {
        val provider = StructuredContextProvider("  ", " 亲友 ", null, CURRENT_POLICY_VERSION)
        assertEquals(ShareContext(null, "亲友", null, ContextSource.STRUCTURED, CURRENT_POLICY_VERSION), provider.current())
    }
    @Test fun knownAudienceCanMatchWithoutInventingAPlatform() {
        val family = profile("family", mapOf("audience" to "亲友", "visibility" to "私聊"))
        assertEquals(family, selectShareProfile(listOf(family), fallback, context(platform = null)))
    }
    @Test fun missingAudienceAlwaysUsesGenericProtection() {
        val rule = profile("private", mapOf("visibility" to "私聊"))
        assertEquals(fallback, selectShareProfile(listOf(rule), fallback, context(audience = null)))
    }
    @Test fun requiredPlatformMustActuallyMatch() {
        val rule = profile("wechat", mapOf("platform" to "微信", "audience" to "亲友"))
        assertEquals(fallback, selectShareProfile(listOf(rule), fallback, context(platform = null)))
        assertEquals(fallback, selectShareProfile(listOf(rule), fallback, context(platform = "其他")))
    }
    @Test fun conflictingMatchesUseGenericInsteadOfArbitraryFirstRule() {
        val a = profile("a", mapOf("audience" to "亲友"))
        val b = profile("b", mapOf("visibility" to "私聊"))
        assertEquals(fallback, selectShareProfile(listOf(a, b), fallback, context()))
        assertEquals(fallback, selectShareProfile(listOf(b, a), fallback, context()))
    }
    @Test(expected = IllegalArgumentException::class) fun policyVersionCannotBeBlank() {
        StructuredContextProvider(null, null, null, "")
    }
}
