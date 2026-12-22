package com.macrobase.app.data.repository.basket

import android.util.Log
import com.macrobase.app.domain.model.basket.BasketItem
import com.macrobase.app.domain.repository.basket.BasketRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Basket that survives the app being closed (BUG-015).
 *
 * The basket is loaded from [file] when created, so items are available synchronously, and
 * every change is written back on [scope]. Writes go to a temporary file that then replaces
 * the basket file, so an interrupted write never corrupts the saved basket.
 */
class PersistentBasketRepository private constructor(
    private val file: File,
    scope: CoroutineScope,
    private val delegate: InMemoryBasketRepository
) : BasketRepository by delegate {

    constructor(file: File, scope: CoroutineScope) : this(file, scope, InMemoryBasketRepository(load(file)))

    /** Held while the file is written: the saver and [clearBasketDurably] share the file and its temporary one. */
    private val fileLock = Any()

    /**
     * What the file holds now, read before the saver starts, so changes made before it runs are still
     * saved. Comparing contents (not instances) means a basket that is emptied again is still written,
     * and a value equal to the file is never rewritten. Only touched under [fileLock].
     */
    private var onDisk: List<BasketItem> = delegate.items.value

    init {
        scope.launch {
            delegate.items.collect { saveLatest() }
        }
    }

    /**
     * Writes what the basket holds now, not the value that woke the saver: a save of an older value
     * that started before [clearBasketDurably] then never lands after it (audit of 13 Dec, BUG-003).
     * Returns false if the write failed; the next change then tries again.
     */
    private fun saveLatest(): Boolean = synchronized(fileLock) {
        val items = delegate.items.value
        items == onDisk || save(items).also { saved -> if (saved) onDisk = items }
    }

    /**
     * Empties the basket and writes the file before returning, instead of leaving it to the saver,
     * which runs later on its own thread: a process ended in between brought the old basket back at
     * the next start (audit of 13 Dec, BUG-003). When the file cannot be written it is deleted, as no
     * file reads as an empty basket.
     */
    override suspend fun clearBasketDurably() {
        delegate.clearBasket()
        withContext(Dispatchers.IO) {
            if (saveLatest()) return@withContext
            synchronized(fileLock) {
                if (delegate.items.value.isEmpty() && runCatching { Files.deleteIfExists(file.toPath()) }.isSuccess) onDisk = emptyList()
            }
        }
    }

    /** Returns false if the write failed. Called under [fileLock]. */
    private fun save(items: List<BasketItem>): Boolean {
        return try {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            FileOutputStream(temp).use { out ->
                out.write(BasketItemsJson.encode(items).toByteArray(Charsets.UTF_8))
                // On disk before the rename, so a power cut cannot leave an empty basket file
                out.fd.sync()
            }
            try {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            true
        } catch (e: Exception) {
            // Disk full or similar: the in-memory basket stays intact and the next change retries.
            Log.e(TAG, "Could not save basket: ${e.message}", e)
            false
        }
    }

    private companion object {
        const val TAG = "PersistentBasket"

        fun load(file: File) = try {
            if (file.exists()) BasketItemsJson.decode(file.readText(Charsets.UTF_8)) else emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Could not read saved basket: ${e.message}")
            emptyList()
        }
    }
}
