package com.answersolutions.runandread.ui.settings

import android.content.Context
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.answersolutions.runandread.data.datasource.PrefsStore
import com.answersolutions.runandread.data.model.AudioBook
import com.answersolutions.runandread.data.model.Book
import com.answersolutions.runandread.data.model.Bookmark
import com.answersolutions.runandread.data.repository.LibraryRepository
import com.answersolutions.runandread.data.repository.VoiceRepository
import com.answersolutions.runandread.data.model.EBookFile
import com.answersolutions.runandread.data.model.RunAndReadBook
import com.answersolutions.runandread.data.model.settingsSpeed
import com.answersolutions.runandread.data.model.TextPart
import com.answersolutions.runandread.voice.SimpleSpeakingCallBack
import com.answersolutions.runandread.voice.SimpleSpeechProvider
import com.answersolutions.runandread.voice.TtsTokenizer
import com.answersolutions.runandread.voice.languageId
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import kotlin.math.min

class LimitedDictionary(val limit: UInt) {
    var values: MutableList<String> = mutableListOf()

    fun push(value: String) {
        val currentValueIndex = values.indexOf(value)

        if (currentValueIndex != -1) {
            val tmp = values[0]
            values[0] = value
            values[currentValueIndex] = tmp
        } else if (values.size < limit.toInt()) {
            values.add(0, value)
        } else {
            values.removeAt(values.lastIndex)
            values.add(0, value)
        }
    }
}

/** The text that remains after skipping the first [page] pages. The last page is always kept. */
fun List<String>.skipPages(page: Int): List<String> {
    if (size <= 1) return this
    return subList(page.coerceIn(0, lastIndex), size)
}

/**
 * Applies the edits made in the settings screen on top of [current] (the version on disk).
 * Everything else, in particular the playback position and the bookmarks, is kept.
 * When pages are skipped, positions are shifted so they still point at the same words.
 */
fun applyBookEdits(
    current: RunAndReadBook,
    title: String,
    author: String,
    language: String,
    voiceIdentifier: String,
    voiceRate: Float,
    skippedPages: Int
): RunAndReadBook = when (current) {
    is Book -> {
        val newText = current.text.skipPages(skippedPages)
        val removedPages = current.text.size - newText.size
        val removedWords =
            if (removedPages > 0) TtsTokenizer.tokenize(current.text.take(removedPages)).size else 0
        current.copy(
            title = title,
            author = author,
            language = language,
            voiceIdentifier = voiceIdentifier,
            voiceRate = current.speedAfterEdit(voiceRate),
            settingsRate = voiceRate,
            text = newText,
            lastPosition = (current.lastPosition - removedWords).coerceAtLeast(0),
            bookmarks = current.bookmarks
                .filter { removedWords == 0 || it.position >= removedWords }
                .map { if (removedWords == 0) it else it.copy(position = it.position - removedWords) }
                .toMutableList()
        )
    }

    is AudioBook -> current.copy(
        title = title,
        author = author,
        voiceRate = current.speedAfterEdit(voiceRate),
        settingsRate = voiceRate
    )
}

/**
 * A speed changed in settings is also the speed to play at. An unchanged one leaves the
 * speed set in the player alone, for example when only the title was edited.
 */
private fun RunAndReadBook.speedAfterEdit(edited: Float): Float =
    if (edited == settingsSpeed) voiceRate else edited

@HiltViewModel
class BookSettingsViewModel @Inject constructor(
    @ApplicationContext private val application: Context,
    private val repository: LibraryRepository,
    private val prefsStore: PrefsStore,
    private val voiceRepository: VoiceRepository
) : ViewModel() {

    private var textToSpeech: SimpleSpeechProvider? = null
    private var mediaPlayer: MediaPlayer? = null
    val recentSelectionsL: LimitedDictionary = LimitedDictionary(limit = 5U)

    fun payTextSample(language: Locale, voice: Voice?, rate: Float) {
        voice?.let {
            if (bookState.value.book is Book) {
                val sampleText = currentPage().substring(0, min(currentPage().length, 100))

                if (textToSpeech == null) {
                    textToSpeech = SimpleSpeechProvider(
                        application,
                        currentLocale = language,
                        currentVoice = voice,
                        speechRate = rate,
                        speakingCallBack = object : SimpleSpeakingCallBack {
                            override fun onError(utteranceId: String?, errorCode: Int) {
                                Timber.d("textToSpeech=>1 onError=>$errorCode")
                                if (errorCode == TextToSpeech.ERROR_NETWORK_TIMEOUT ||
                                    errorCode == TextToSpeech.ERROR_NETWORK ||
                                    errorCode == TextToSpeech.ERROR_SERVICE
                                ) {
                                    Timber.e("Network error1, retrying with offline voice...")
                                    // Retry with offline voices or notify the user
                                    viewModelScope.launch {
                                        _viewState.emit(_viewState.value.copy(showVoiceError = true))
                                    }
                                }
                            }
                        }
                    )
                }
                if (textToSpeech?.isSpeaking() == true) {
                    textToSpeech?.stop()
                } else {
                    textToSpeech?.updateLocale(language, voice, rate)
                    textToSpeech?.speak(sampleText)
                }
            }
        } ?: run {
            Toast.makeText(
                application,
                "Please select a voice first!",
                Toast.LENGTH_SHORT
            ).show()
        }


    }

    fun payAudioSample() {
        if (bookState.value.book is AudioBook) {
            val book = (bookState.value.book as AudioBook)
            if (mediaPlayer == null) {
                try {
                    mediaPlayer = MediaPlayer().apply {
                        setDataSource(book.audioFilePath)
                        prepare()
                    }
                } catch (e: Exception) {
                    Timber.e(e, "Unable to play the audio sample")
                    mediaPlayer?.release()
                    mediaPlayer = null
                    _viewState.value = _viewState.value.copy(showVoiceError = true)
                    return
                }
            }

            if (mediaPlayer?.isPlaying == true) {
                mediaPlayer?.apply {
                    stop()
                    release()
                }
                mediaPlayer = null
            } else {
                mediaPlayer?.apply {
                    playbackParams = playbackParams.setSpeed(bookState.value.voiceRate)
                    start()
                }
            }
        }
    }

    /** Samples must not keep playing after the settings screen is left. */
    private fun stopSamples() {
        textToSpeech?.stop()
        try {
            mediaPlayer?.apply {
                stop()
                release()
            }
        } catch (e: IllegalStateException) {
            Timber.e(e)
        }
        mediaPlayer = null
    }

    override fun onCleared() {
        stopSamples()
        textToSpeech?.shutdown()
        textToSpeech = null
        super.onCleared()
    }

    fun dismissVoiceError() {
        viewModelScope.launch {
            _viewState.emit(_viewState.value.copy(showVoiceError = false))
        }
    }

    data class BookUIState(
        val book: RunAndReadBook? = null,
        val title: String = "",
        val author: String = "",
        val language: String = "",
        val voiceIdentifier: String = "",
        val voiceRate: Float = 1.0f,
        val text: List<String> = emptyList(),


        val audioPath: String = "",
        val parts: List<TextPart> = emptyList(),
        val voice: String = "",
        val model: String = "",
        val bookSource: String = ""
    )

    data class SettingsUIState(
        val newBook: Boolean = false,
        val loading: Boolean = false,
        val showDeleteDialog: Boolean = false,
        val isSpeaking: Boolean = false,
        val selectedPage: Int = 0,
        val showVoiceError: Boolean = false
    )

    private val _state = MutableStateFlow(BookUIState())
    val bookState: StateFlow<BookUIState> get() = _state.asStateFlow()

    private val _viewState = MutableStateFlow(SettingsUIState())
    val viewState: StateFlow<SettingsUIState> get() = _viewState.asStateFlow()


    fun setUpBook() {
        Timber.d("setUpBook=>")
        viewModelScope.launch {
            if (viewState.value.newBook) {
                return@launch
            }
            _state.value = BookUIState()
            _viewState.emit(SettingsUIState(newBook = false, loading = true)) // Immediate UI update

            val book = withContext(Dispatchers.IO) {
                repository.getSelectedBook()
            }
            val recentSelections = prefsStore.selectedLanguages().first() // Get latest value only
            recentSelections.forEach { selected ->
                recentSelectionsL.push(value = selected)
            }
            Timber.d("setUpBook=>${book?.voiceRate}")

            withContext(Dispatchers.Main) {
                if (book is Book) {
                    _state.value = _state.value.copy(
                        book = book,
                        title = book.title,
                        author = book.author,
                        language = book.language,
                        voiceIdentifier = book.voiceIdentifier,
                        voiceRate = book.settingsSpeed,
                        text = book.text,
                        audioPath = "",
                        parts = emptyList(),
                        voice = "",
                        model = ""
                    )
                } else if (book is AudioBook) {
                    _state.value = _state.value.copy(
                        book = book,
                        title = book.title,
                        author = book.author,
                        language = book.language,
                        voiceIdentifier = "",
                        voiceRate = book.settingsSpeed,
                        text = emptyList(),
                        audioPath = book.audioFilePath,
                        parts = book.parts,
                        voice = book.voice,
                        model = book.model
                    )
                }
                _viewState.emit(_viewState.value.copy(loading = false)) // Ensure loading indicator stops
            }
        }
    }

    fun createANewBook(ebook: EBookFile) {
        Timber.d("BookSettingsScreenView.createANewBook=>")
        // Set before the first suspension point: setUpBook() of the settings screen checks it.
        _viewState.value = SettingsUIState(newBook = true, loading = true)
        viewModelScope.launch {

            val language = if (ebook.audioPath.isNotEmpty()) {
                ebook.language
            } else {
                Locale.getDefault().languageId()
            }
            voiceRepository.ensureLoaded()
            val voiceIdentifier = voiceRepository.bestVoiceFor(language)?.name ?: ""
            val book = if (ebook.audioPath.isNotEmpty()) {
                AudioBook(
                    title = ebook.title,
                    author = ebook.author,
                    language = language,
                    voiceRate = ebook.rate,
                    audioFilePath = ebook.audioPath,
                    parts = ebook.text,
                    lastPosition = 0,
                    voice = ebook.voice,
                    model = ebook.model,
                    bookSource = ebook.bookSource,
                    updated = System.currentTimeMillis(),
                    bookmarks = emptyList<Bookmark>().toMutableList()
                )
            } else {

                Book(
                    title = ebook.title,
                    author = ebook.author,
                    language = language,
                    voiceIdentifier = voiceIdentifier,
                    voiceRate = 1.0f,
                    text = ebook.content,
                    lastPosition = 0,
                    updated = System.currentTimeMillis(),
                    bookmarks = emptyList<Bookmark>().toMutableList(),
                )
            }
            _state.value = _state.value.copy(
                book = book,
                title = ebook.title,
                author = ebook.author,
                language = language,
                voiceIdentifier = voiceIdentifier,
                voiceRate = ebook.rate,
                text = ebook.content,

                audioPath = ebook.audioPath,
                parts = ebook.text,
                voice = ebook.voice,
                model = ebook.model,
                bookSource = ebook.bookSource
            )
            _viewState.value = SettingsUIState(newBook = true)
        }
    }

    private fun currentPage(): String {
        return if (viewState.value.selectedPage <= _state.value.text.size - 1) {
            _state.value.text[viewState.value.selectedPage]
        } else "1, 2, 3, 4, 5, 5, 4, 3, 2, 1!"
    }


    fun updateBookDetails(
        title: String? = null,
        author: String? = null,
        voiceRate: Float? = null,
        language: String? = null,
        voiceIdentifier: String? = null
    ) {
        _state.value = _state.value.copy(
            title = title ?: _state.value.title,
            author = author ?: _state.value.author,
            voiceRate = voiceRate ?: _state.value.voiceRate,
            language = language ?: _state.value.language,
            // The old voice belongs to the old language: pick the best one for the new language.
            voiceIdentifier = voiceIdentifier
                ?: language?.let { voiceRepository.bestVoiceFor(it)?.name ?: "" }
                ?: _state.value.voiceIdentifier
        )
        language?.let {
            recentSelectionsL.push(it)
        }
    }

    fun onCancel(onNewBook: () -> Unit, onUpdate: () -> Unit) {
        Timber.d("BookSettingsScreenView.onCancel=>")
        stopSamples()
        viewModelScope.launch {
            if (_viewState.value.newBook) {
                _viewState.value = _viewState.value.copy(newBook = false)
                onNewBook()
            } else {
                onUpdate()
            }
        }
    }

    fun onSave(completed: () -> Unit) {
        Timber.d("BookSettingsScreenView.onSave=>")
        stopSamples()
        viewModelScope.launch {
            _viewState.value = _viewState.value.copy(loading = true)
            val edited = bookState.value
            val skippedPages = _viewState.value.selectedPage
            val isNewBook = _viewState.value.newBook

            val saved = try {
                edited.book?.let { book ->
                    if (isNewBook) {
                        applyBookEdits(
                            book, edited.title, edited.author, edited.language,
                            edited.voiceIdentifier, edited.voiceRate, skippedPages
                        ).also {
                            repository.addBook(it)
                            repository.selectBook(it.id)
                        }
                    } else {
                        // Edit the version on disk, not the copy loaded when this screen opened:
                        // the player may have saved a newer position and bookmarks since then.
                        repository.updateBook(book.id) { current ->
                            applyBookEdits(
                                current, edited.title, edited.author, edited.language,
                                edited.voiceIdentifier, edited.voiceRate, skippedPages
                            )
                        }
                    }
                }
            } catch (e: IOException) {
                Timber.e(e, "Unable to save the book")
                null
            }
            prefsStore.saveSelectedLanguages(recentSelectionsL.values)

            if (saved != null) {
                _state.value = _state.value.copy(book = saved, text = (saved as? Book)?.text ?: _state.value.text)
            }
            // The book now exists in the library: the next visit of this screen edits a stored book.
            _viewState.value = _viewState.value.copy(loading = false, newBook = false, selectedPage = 0)
            completed()
        }
    }


    fun onPageSelected(page: Int) {
        viewModelScope.launch {
            _viewState.value = _viewState.value.copy(selectedPage = page)
        }

    }

    fun onShowDelete(show: Boolean) {
        viewModelScope.launch {
            _viewState.value = _viewState.value.copy(showDeleteDialog = show)
        }
    }

    fun onDelete(onBookDeleted: () -> Unit) {
        viewModelScope.launch {
            _viewState.value = _viewState.value.copy(showDeleteDialog = false)
            withContext(Dispatchers.IO) {
                _state.value.book?.let {
                    repository.deleteBook(it)
                }
                withContext(Dispatchers.Main) {
                    onBookDeleted()
                }
            }
        }
    }
}