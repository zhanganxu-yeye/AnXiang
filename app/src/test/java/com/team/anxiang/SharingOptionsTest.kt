package com.team.anxiang

import com.team.anxiang.context.*
import com.team.anxiang.data.model.ContextSource
import com.team.anxiang.policy.CURRENT_POLICY_VERSION
import org.junit.Assert.*
import org.junit.Test

class SharingOptionsTest {
    @Test fun wechatMomentsUsesTheExactStructuredContext() {
        val context = structuredShareContext(SharePlatform.WECHAT, ShareAudience.MOMENTS)
        assertEquals("微信", context.platform)
        assertEquals("微信好友", context.audience)
        assertEquals("朋友圈可见范围", context.visibility)
        assertEquals(ContextSource.STRUCTURED, context.source)
        assertEquals(CURRENT_POLICY_VERSION, context.policyVersion)
    }
    @Test fun sellerSelectionRecordsPrivateTaobaoContextWithoutTrustClaims() {
        val context = structuredShareContext(SharePlatform.TAOBAO, ShareAudience.SELLER)
        assertEquals("淘宝", context.platform)
        assertEquals("店家", context.audience)
        assertEquals("私聊", context.visibility)
    }
    @Test fun unknownPlatformAndAudienceRemainNull() {
        val context = structuredShareContext(SharePlatform.UNKNOWN, ShareAudience.UNKNOWN)
        assertNull(context.platform)
        assertNull(context.audience)
        assertNull(context.visibility)
    }
    @Test(expected = IllegalArgumentException::class) fun momentsCannotCarryOverToTaobao() {
        structuredShareContext(SharePlatform.TAOBAO, ShareAudience.MOMENTS)
    }
    @Test fun allPlatformOptionListsIncludeExplicitUnknownAndAreValid() {
        for (platform in SharePlatform.entries) {
            val options = audienceOptions(platform)
            assertTrue(ShareAudience.UNKNOWN in options)
            assertEquals(options.size, options.distinct().size)
            for (option in options) assertEquals(platform.value, structuredShareContext(platform, option).platform)
        }
    }
    @Test fun publicScopeAlwaysRequiresAnExplicitPublicChoice() {
        for (platform in SharePlatform.entries) {
            assertEquals("公开", structuredShareContext(platform, ShareAudience.PUBLIC).visibility)
            assertNull(structuredShareContext(platform, ShareAudience.UNKNOWN).visibility)
            if (ShareAudience.PERSON in audienceOptions(platform))
                assertEquals("私聊", structuredShareContext(platform, ShareAudience.PERSON).visibility)
        }
    }
}
