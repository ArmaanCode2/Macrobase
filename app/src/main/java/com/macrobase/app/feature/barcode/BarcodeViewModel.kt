package com.macrobase.app.feature.barcode

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macrobase.app.domain.model.Barcode
import com.macrobase.app.domain.usecase.FindFoodByBarcodeUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the barcode screen shows. */
data class BarcodeUiState(
    /** The number field, as typed. */
    val typed: String = "",
    /** A number is being looked up. */
    val isLooking: Boolean = false,
    /** A right number that no food on the phone has. */
    val notFound: String? = null,
    /** Why the typed number was not looked up, or why the lookup failed. */
    val error: String? = null
) {
    /**
     * The camera reads on only while nothing is being answered, and not after a lookup that failed:
     * still over the same barcode, it would fail again with every picture.
     */
    val cameraReads: Boolean get() = !isLooking && notFound == null && error != BARCODE_LOOKUP_ERROR
}

internal const val BARCODE_LENGTH_ERROR = "A barcode has 8, 12, 13 or 14 digits"
internal const val BARCODE_CHECK_ERROR = "Check the number: its last digit does not fit the others"
internal const val BARCODE_LOOKUP_ERROR = "The number could not be looked up. Please try again."

/** Why [text] is not a barcode that can be looked up, or null when it is one. */
internal fun barcodeInputError(text: String): String? {
    val digits = Barcode.digitsOf(text)
    return when {
        digits != null && Barcode.isValid(digits) -> null
        digits != null && digits.length in setOf(8, 12, 13, 14) -> BARCODE_CHECK_ERROR
        else -> BARCODE_LENGTH_ERROR
    }
}

/** Finds a food by its barcode, read by the camera or typed. Everything stays on the phone. */
class BarcodeViewModel(
    private val findFoodByBarcodeUseCase: FindFoodByBarcodeUseCase,
    private val savedState: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val _uiState = MutableStateFlow(BarcodeUiState(typed = savedState[TYPED_KEY] ?: "", notFound = savedState[NOT_FOUND_KEY]))
    val uiState: StateFlow<BarcodeUiState> = _uiState.asStateFlow()

    private val _found = Channel<Long>(Channel.CONFLATED)

    /** The id of a food that was found, once: its page opens in place of this screen. */
    val found: Flow<Long> = _found.receiveAsFlow()

    fun onTyped(text: String) {
        savedState[TYPED_KEY] = text
        _uiState.update { it.copy(typed = text, error = null) }
    }

    /** "Find food": looks the typed number up, or says what is wrong with it. */
    fun findTyped() {
        val typed = _uiState.value.typed
        val wrong = barcodeInputError(typed)
        if (wrong != null) _uiState.update { it.copy(error = wrong) } else lookUp(Barcode.digitsOf(typed).orEmpty())
    }

    /** The camera read [digits]. A second picture of the same barcode, on its way already, is left out. */
    fun onScanned(digits: String) {
        if (_uiState.value.cameraReads) lookUp(digits)
    }

    /** "Try again" after nothing was found: the camera reads on and the field is empty. */
    fun tryAgain() {
        savedState[NOT_FOUND_KEY] = null
        onTyped("")
        _uiState.update { it.copy(notFound = null) }
    }

    private fun lookUp(digits: String) {
        if (_uiState.value.isLooking) return
        _uiState.update { it.copy(isLooking = true, notFound = null, error = null) }
        viewModelScope.launch {
            try {
                val food = findFoodByBarcodeUseCase(digits)
                if (food == null) savedState[NOT_FOUND_KEY] = digits else _found.trySend(food.id)
                // A found food keeps the camera still: this screen is about to close
                _uiState.update { it.copy(isLooking = food != null, notFound = digits.takeIf { food == null }) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("BarcodeViewModel", "The barcode could not be looked up: ${e.message}", e)
                // In the field, so "Find food" tries this number again; typing in it lets the camera read on
                savedState[TYPED_KEY] = digits
                _uiState.update { it.copy(typed = digits, isLooking = false, error = BARCODE_LOOKUP_ERROR) }
            }
        }
    }

    private companion object {
        const val TYPED_KEY = "barcode_typed"
        const val NOT_FOUND_KEY = "barcode_not_found"
    }
}
