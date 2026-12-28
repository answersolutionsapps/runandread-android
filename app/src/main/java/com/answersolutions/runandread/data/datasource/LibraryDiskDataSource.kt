package com.answersolutions.runandread.data.datasource

import android.content.Context
import com.answersolutions.runandread.data.model.AudioBook
import com.answersolutions.runandread.data.model.Book
import com.answersolutions.runandread.data.model.BookPlayerType
import com.answersolutions.runandread.data.model.RunAndReadBook
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryDiskDataSource @Inject constructor(@ApplicationContext private val context: Context) :
    LibraryDataSource {
    // encodeDefaults: a book whose language equals the device locale must still store it,
    // otherwise it silently changes when the device language changes.
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // Serializes every read-modify-write so the player and the settings screen cannot overwrite each other.
    private val mutex = Mutex()

    private val libraryDir: File
        get() = File(context.filesDir, "library").apply { if (!exists()) mkdirs() }

    private val audiobooksDir: File
        get() = File(context.filesDir, "audiobooks").apply { if (!exists()) mkdirs() }

    private val selectedDir: File
        get() = File(context.filesDir, "selected").apply { if (!exists()) mkdirs() }

    private val selectedFile: File
        get() = File(selectedDir, "selected_book.txt")

    private fun fileFor(book: RunAndReadBook): File {
        val dir = if (book.playerType() == BookPlayerType.AUDIO) audiobooksDir else libraryDir
        return File(dir, "${book.id}$BOOK_EXTENSION")
    }

    private fun <T : RunAndReadBook> readBook(file: File, serializer: KSerializer<T>): T? {
        return try {
            json.decodeFromString(serializer, file.readText())
        } catch (e: Exception) {
            // One damaged file must not take the whole library (and the app start) down with it.
            Timber.e(e, "Skipping unreadable book file: ${file.name}")
            null
        }
    }

    private fun bookFiles(dir: File): List<File> {
        return dir.listFiles { file -> file.isFile && file.name.endsWith(BOOK_EXTENSION) }
            ?.toList() ?: emptyList()
    }

    /** Writes to a temp file and renames it, so a killed process never leaves a truncated book. */
    private fun writeBook(book: RunAndReadBook) {
        val target = fileFor(book)
        val temp = File(target.parentFile, "${target.name}$TEMP_EXTENSION")
        temp.writeText(json.encodeToString(RunAndReadBook.serializer(), book))
        if (!temp.renameTo(target)) {
            temp.delete()
            throw IOException("Unable to save ${target.name}")
        }
    }

    private fun readBookById(bookId: String): RunAndReadBook? {
        val textBookFile = File(libraryDir, "$bookId$BOOK_EXTENSION")
        val audioBookFile = File(audiobooksDir, "$bookId$BOOK_EXTENSION")
        return when {
            textBookFile.exists() -> readBook(textBookFile, Book.serializer())
            audioBookFile.exists() -> readBook(audioBookFile, AudioBook.serializer())
            else -> null
        }
    }

    override suspend fun loadBooks(): List<RunAndReadBook> = withContext(Dispatchers.IO) {
        mutex.withLock {
            bookFiles(libraryDir).mapNotNull { readBook(it, Book.serializer()) } +
                    bookFiles(audiobooksDir).mapNotNull { readBook(it, AudioBook.serializer()) }
        }
    }

    override suspend fun addBook(book: RunAndReadBook) = withContext(Dispatchers.IO) {
        mutex.withLock { writeBook(book) }
    }

    override suspend fun updateBook(book: RunAndReadBook) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (fileFor(book).exists()) {
                writeBook(book)
            }
        }
    }

    /**
     * Applies [transform] to the version currently on disk and saves the result.
     * Callers change only the fields they own, so a stale in-memory copy cannot undo other edits.
     */
    suspend fun updateBook(
        bookId: String,
        transform: (RunAndReadBook) -> RunAndReadBook
    ): RunAndReadBook? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = readBookById(bookId) ?: return@withLock null
            transform(current).also { writeBook(it) }
        }
    }

    override suspend fun deleteBook(book: RunAndReadBook) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                try {
                    if (book is AudioBook) {
                        File(book.audioFilePath).delete()
                    }
                    val bookFile = fileFor(book)
                    bookFile.delete()
                    Timber.d("${bookFile.absolutePath} - has been deleted")
                } catch (e: Exception) {
                    Timber.e(e)
                }
            }
        }
        unselectBook()
    }

    override suspend fun selectBook(bookId: String) = withContext(Dispatchers.IO) {
        selectedFile.writeText(bookId)
    }

    override suspend fun getSelectedBook(): RunAndReadBook? = withContext(Dispatchers.IO) {
        if (!selectedFile.exists()) return@withContext null
        val selectedId = selectedFile.readText().trim()
        if (selectedId.isEmpty()) return@withContext null
        mutex.withLock { readBookById(selectedId) }
    }

    override suspend fun unselectBook() {
        withContext(Dispatchers.IO) {
            if (selectedFile.exists()) {
                selectedFile.delete()
            }
        }
    }

    private companion object {
        const val BOOK_EXTENSION = ".json"
        const val TEMP_EXTENSION = ".tmp"
    }
}
