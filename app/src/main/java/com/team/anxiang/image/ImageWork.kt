package com.team.anxiang.image

import com.team.anxiang.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun <T> imageWork(error: ProcessingError, block: () -> Outcome<T>): Outcome<T> =
    withContext(Dispatchers.IO) {
        try { block() }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { Outcome.Failure(error) }
        catch (_: OutOfMemoryError) { Outcome.Failure(error) }
    }
