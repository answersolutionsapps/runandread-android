package com.answersolutions.runandread.data.datasource

import android.content.Context
import com.answersolutions.runandread.data.model.Book
import com.answersolutions.runandread.data.model.RunAndReadBook
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

interface LibraryDataSource {
    suspend fun loadBooks(): List<RunAndReadBook>

    suspend fun addBook(book: RunAndReadBook)
    suspend fun updateBook(book: RunAndReadBook)
    suspend fun deleteBook(book: RunAndReadBook)

    suspend fun selectBook(bookId: String)
    suspend fun getSelectedBook(): RunAndReadBook?
    suspend fun unselectBook()
}

@Singleton
class LibraryAssetDataSource @Inject constructor(@ApplicationContext private val context: Context) :
    LibraryDataSource {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun loadBooks(): List<RunAndReadBook> = withContext(Dispatchers.IO) {
        val assetManager = context.assets
        val fileNames = assetManager.list("default") ?: emptyArray()

        fileNames.mapNotNull { fileName ->
            try {
                val jsonText = assetManager.open("default/$fileName").bufferedReader()
                    .use { it.readText() }
                json.decodeFromString(Book.serializer(), jsonText)
            } catch (e: Exception) {
                Timber.e(e, "Skipping unreadable bundled book: $fileName")
                null
            }
        }
    }

    override suspend fun addBook(book: RunAndReadBook) = throw UnsupportedOperationException()
    override suspend fun updateBook(book: RunAndReadBook) = throw UnsupportedOperationException()
    override suspend fun deleteBook(book: RunAndReadBook) = throw UnsupportedOperationException()

    override suspend fun selectBook(bookId: String) = throw UnsupportedOperationException()
    override suspend fun getSelectedBook(): RunAndReadBook? = throw UnsupportedOperationException()
    override suspend fun unselectBook() = throw UnsupportedOperationException()
}
