package com.team.anxiang.context

import com.team.anxiang.data.model.ShareContext
import com.team.anxiang.policy.CURRENT_POLICY_VERSION

enum class SharePlatform(val title: String, val value: String?) {
    WECHAT("微信", "微信"), TAOBAO("淘宝", "淘宝"), XIAOHONGSHU("小红书", "小红书"),
    OTHER("其他平台", "其他"), UNKNOWN("未知平台", null),
}
enum class ShareAudience(val title: String, val value: String?, val visibility: String?) {
    FAMILY("亲友（私聊或亲友群）", "亲友", "私聊或亲友群"),
    FRIEND("好友（私聊）", "好友", "私聊"),
    GROUP("群聊／群体", "群体", "群内"),
    MOMENTS("朋友圈", "微信好友", "朋友圈可见范围"),
    SELLER("店家", "店家", "私聊"),
    PERSON("指定个人", "指定个人", "私聊"),
    PUBLIC("公开发布", "公众", "公开"),
    UNKNOWN("未知对象", null, null),
}

fun audienceOptions(platform: SharePlatform): List<ShareAudience> = when (platform) {
    SharePlatform.WECHAT -> listOf(ShareAudience.FAMILY, ShareAudience.FRIEND, ShareAudience.GROUP,
        ShareAudience.MOMENTS, ShareAudience.PERSON, ShareAudience.PUBLIC, ShareAudience.UNKNOWN)
    SharePlatform.TAOBAO -> listOf(ShareAudience.SELLER, ShareAudience.PERSON, ShareAudience.PUBLIC, ShareAudience.UNKNOWN)
    SharePlatform.XIAOHONGSHU -> listOf(ShareAudience.PUBLIC, ShareAudience.PERSON, ShareAudience.GROUP, ShareAudience.UNKNOWN)
    SharePlatform.OTHER, SharePlatform.UNKNOWN -> listOf(ShareAudience.FAMILY, ShareAudience.FRIEND,
        ShareAudience.PERSON, ShareAudience.GROUP, ShareAudience.PUBLIC, ShareAudience.UNKNOWN)
}

fun structuredShareContext(platform: SharePlatform, audience: ShareAudience): ShareContext {
    require(audience in audienceOptions(platform)) { "Audience is incompatible with selected platform" }
    return StructuredContextProvider(platform.value, audience.value, audience.visibility, CURRENT_POLICY_VERSION).snapshot
}
