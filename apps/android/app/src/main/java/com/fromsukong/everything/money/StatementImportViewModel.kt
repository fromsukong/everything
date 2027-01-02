package com.fromsukong.everything.money

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.sync.SyncWorker
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface StatementImportUiState {
    data object Loading : StatementImportUiState
    data class Confirm(val filename: String) : StatementImportUiState
    data class NeedsPassword(val wrongPassword: Boolean = false) : StatementImportUiState
    data class Saved(val pageCount: Int) : StatementImportUiState
    data class Error(val message: String) : StatementImportUiState
}

class StatementImportViewModel(application: Application) : AndroidViewModel(application) {
    private val app: Application = application
    private val dao = EverythingDatabase.getInstance(application.applicationContext).outboxDao()
    private val _uiState = MutableStateFlow<StatementImportUiState>(StatementImportUiState.Loading)
    val uiState: StateFlow<StatementImportUiState> = _uiState.asStateFlow()

    private var started = false
    private var passwordAttemptRunning = false
    private var pending: PendingFile? = null
    private var offered: OfferedFile? = null

    private data class OfferedFile(
        val uri: Uri,
        val filename: String,
        val sourcePackage: String?,
    )

    private data class PendingFile(
        val bytes: ByteArray,
        val filename: String,
        val sourcePackage: String?,
    )

    fun start(uri: Uri?, sourcePackage: String?) {
        if (started) return
        started = true
        if (uri == null) {
            _uiState.value = StatementImportUiState.Error("No PDF to import")
            return
        }
        // The activity is exported: accept only a content grant, never a path into our own files.
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            _uiState.value = StatementImportUiState.Error(StatementImport.READ_ERROR_MESSAGE)
            return
        }
        // Any app can send a PDF here, so only its name is read until the owner confirms.
        viewModelScope.launch {
            val filename = withContext(Dispatchers.IO) {
                StatementImport.sanitizeFilename(StatementImport.queryDisplayName(app, uri))
            }
            offered = OfferedFile(uri, filename, sourcePackage)
            _uiState.value = StatementImportUiState.Confirm(filename)
        }
    }

    fun confirm() {
        val file = offered ?: return
        offered = null
        _uiState.value = StatementImportUiState.Loading
        viewModelScope.launch {
            when (val loaded = withContext(Dispatchers.IO) { loadFile(file) }) {
                is LoadOutcome.Failed -> _uiState.value = StatementImportUiState.Error(loaded.message)
                is LoadOutcome.Loaded -> handleParseResult(
                    result = loaded.result,
                    file = PendingFile(loaded.bytes, file.filename, file.sourcePackage),
                )
            }
        }
    }

    fun submitPassword(password: String) {
        val file = pending ?: return
        if (passwordAttemptRunning) return
        passwordAttemptRunning = true
        _uiState.value = StatementImportUiState.Loading
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    StatementImport.parse(app, file.bytes, file.filename, file.sourcePackage, password)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    StatementParseResult.Failed(StatementImport.UNREADABLE_MESSAGE)
                }
            }
            passwordAttemptRunning = false
            handleParseResult(result, file)
        }
    }

    private sealed interface LoadOutcome {
        data class Loaded(
            val bytes: ByteArray,
            val result: StatementParseResult,
        ) : LoadOutcome

        data class Failed(val message: String) : LoadOutcome
    }

    private fun loadFile(file: OfferedFile): LoadOutcome {
        return try {
            val bytes = StatementImport.readStatementBytes(app, file.uri)
            val result = StatementImport.parse(app, bytes, file.filename, file.sourcePackage, password = null)
            LoadOutcome.Loaded(bytes, result)
        } catch (_: StatementImport.StatementTooLargeException) {
            LoadOutcome.Failed(StatementImport.TOO_LARGE_MESSAGE)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            LoadOutcome.Failed(StatementImport.READ_ERROR_MESSAGE)
        }
    }

    private fun handleParseResult(result: StatementParseResult, file: PendingFile) {
        when (result) {
            StatementParseResult.NeedsPassword -> {
                pending = file
                _uiState.value = StatementImportUiState.NeedsPassword(wrongPassword = false)
            }

            StatementParseResult.WrongPassword -> {
                pending = file
                _uiState.value = StatementImportUiState.NeedsPassword(wrongPassword = true)
            }

            is StatementParseResult.Failed -> {
                pending = null
                _uiState.value = StatementImportUiState.Error(result.message)
            }

            is StatementParseResult.Parsed -> {
                pending = null
                queueStatement(result.statement)
            }
        }
    }

    private fun queueStatement(statement: ParsedStatement) {
        viewModelScope.launch {
            val queued = withContext(Dispatchers.IO) {
                try {
                    StatementImport.queue(dao, app.filesDir, statement, System.currentTimeMillis())
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    StatementImport.deleteStoredStatement(app.filesDir, statement.sha256)
                    false
                }
            }
            if (!queued) {
                _uiState.value = StatementImportUiState.Error(StatementImport.SAVE_ERROR_MESSAGE)
                return@launch
            }
            withContext(Dispatchers.IO) {
                runCatching { SyncWorker.enqueueOneTime(app) }
            }
            _uiState.value = StatementImportUiState.Saved(statement.pageCount)
        }
    }
}
