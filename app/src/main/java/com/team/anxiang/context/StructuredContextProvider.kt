package com.team.anxiang.context

import com.team.anxiang.data.ContextProvider
import com.team.anxiang.data.model.ContextSource
import com.team.anxiang.data.model.ShareContext

class StructuredContextProvider(
    platform: String?, audience: String?, visibility: String?, policyVersion: String,
) : ContextProvider {
    val snapshot = ShareContext(platform.clean(), audience.clean(), visibility.clean(),
        ContextSource.STRUCTURED, policyVersion.also { require(it.isNotBlank()) })
    override suspend fun current(): ShareContext = snapshot
    private fun String?.clean() = this?.trim()?.takeIf { it.isNotEmpty() }
}
