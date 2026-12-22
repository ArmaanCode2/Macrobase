package com.macrobase.app.testutil

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The ViewModels a test made. Work they do on another thread reports its result first and comes
 * back to Dispatchers.Main after; a test that has its result by then puts that dispatcher away, and
 * the failure to come back is blamed on whichever test runs next. So wait for it before resetMain.
 */
class ViewModelsInUse {
    private val made = mutableListOf<ViewModel>()

    fun <T : ViewModel> keep(viewModel: T): T = viewModel.also { made += it }

    fun awaitWork() {
        runBlocking {
            withTimeoutOrNull(5_000) { made.flatMap { it.viewModelScope.coroutineContext.job.children.toList() }.joinAll() }
        }
        made.clear()
    }
}
