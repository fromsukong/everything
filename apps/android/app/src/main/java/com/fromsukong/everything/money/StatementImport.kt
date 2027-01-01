package com.fromsukong.everything.money

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.serialization.encodeToString

data class ParsedStatement(
    val sha256: String,
    val filename: String,
    val sourcePackage: String?,
    val pageCount: Int,
    val text: String,
)

sealed interface StatementParseResult {
    data object NeedsPassword : StatementParseResult
    data object WrongPassword : StatementParseResult
    data class Failed(val message: String) : StatementParseResult
    data class Parsed(val statement: ParsedStatement) : StatementParseResult
}

/** Reads shared PDF statements, extracts text, and queues a sha-referenced request file. */
object StatementImport {
    const val MAX_BYTES: Int = 20 * 1024 * 1024
    const val MAX_TEXT_CHARS: Int = 800_000
    const val TOO_LARGE_MESSAGE = "This PDF is larger than 20 MB"
    const val NO_TEXT_MESSAGE = "This PDF has no readable text"
    const val TOO_LONG_MESSAGE = "This statement has too much text to import"
    const val UNREADABLE_MESSAGE = "Could not open this PDF"
    const val WRONG_PASSWORD_MESSAGE = "That password did not open this PDF"
    const val READ_ERROR_MESSAGE = "Could not read this file"
    const val SAVE_ERROR_MESSAGE = "Could not save this statement"
    private const val MAX_PAGE_COUNT = 10_000
    private const val STATEMENTS_SUBDIR = "money/statements"
    private val Sha256Pattern = Regex("^[0-9a-f]{64}$")

    class StatementTooLargeException : IOException("statement exceeds size limit")

    @Volatile
    private var pdfBoxReady = false
    private val pdfBoxLock = Any()

    fun ensurePdfBox(context: Context) {
        if (pdfBoxReady) return
        synchronized(pdfBoxLock) {
            if (!pdfBoxReady) {
                PDFBoxResourceLoader.init(context.applicationContext)
                pdfBoxReady = true
            }
        }
    }

    fun parse(
        context: Context,
        bytes: ByteArray,
        filename: String,
        sourcePackage: String?,
        password: String?,
    ): StatementParseResult {
        if (bytes.size > MAX_BYTES) return StatementParseResult.Failed(TOO_LARGE_MESSAGE)
        val sha256 = CaptureRules.sha256Hex(bytes)
        val safeFilename = sanitizeFilename(filename)
        val safeSource = sourcePackage
            ?.takeIf { it.isNotBlank() && it.none { ch -> ch.isISOControl() } }
        ensurePdfBox(context)
        val document = try {
            ByteArrayInputStream(bytes).use { input ->
                if (password == null) PDDocument.load(input) else PDDocument.load(input, password)
            }
        } catch (_: InvalidPasswordException) {
            return if (password == null) {
                StatementParseResult.NeedsPassword
            } else {
                StatementParseResult.WrongPassword
            }
        } catch (_: Exception) {
            return StatementParseResult.Failed(UNREADABLE_MESSAGE)
        }
        document.use { doc ->
            return try {
                val pageCount = doc.numberOfPages
                if (pageCount !in 1..MAX_PAGE_COUNT) {
                    return StatementParseResult.Failed("This PDF has an unsupported page count")
                }
                val stripper = PDFTextStripper().apply { sortByPosition = true }
                val text = stripper.getText(doc)
                if (text.isBlank()) {
                    return StatementParseResult.Failed(NO_TEXT_MESSAGE)
                }
                if (text.codePointCount(0, text.length) > MAX_TEXT_CHARS) {
                    return StatementParseResult.Failed(TOO_LONG_MESSAGE)
                }
                StatementParseResult.Parsed(
                    ParsedStatement(
                        sha256 = sha256,
                        filename = safeFilename,
                        sourcePackage = safeSource,
                        pageCount = pageCount,
                        text = text,
                    ),
                )
            } catch (_: Exception) {
                StatementParseResult.Failed(UNREADABLE_MESSAGE)
            }
        }
    }

    fun sanitizeFilename(raw: String?): String {
        val cleaned = raw.orEmpty()
            .filterNot { it.isISOControl() }
            .trim()
        if (cleaned.isEmpty()) return "statement.pdf"
        return CaptureRules.truncateCodePoints(cleaned, 255)
    }

    fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            }
    }.getOrNull()

    fun readStatementBytes(context: Context, uri: Uri): ByteArray {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException(READ_ERROR_MESSAGE)
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_BYTES) throw StatementTooLargeException()
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }

    suspend fun queue(
        dao: OutboxDao,
        filesDir: File,
        statement: ParsedStatement,
        nowMs: Long,
    ) {
        require(isValidSha256(statement.sha256)) { "Invalid statement reference" }
        val request = MoneyStatementRequest(
            deviceId = "",
            sha256 = statement.sha256,
            filename = statement.filename,
            sourcePackage = statement.sourcePackage,
            pageCount = statement.pageCount,
            text = statement.text,
        )
        val dir = statementsDir(filesDir)
        if (!dir.exists() && !dir.mkdirs()) throw IOException(SAVE_ERROR_MESSAGE)
        val target = statementFile(filesDir, statement.sha256)
        val temp = File(dir, "${statement.sha256}.json.tmp")
        temp.outputStream().use { it.write(MoneyStatementJson.encodeToString(request).toByteArray(Charsets.UTF_8)) }
        if (!temp.renameTo(target)) {
            temp.delete()
            throw IOException(SAVE_ERROR_MESSAGE)
        }
        // Upsert, so sharing the same statement again retries one that had failed.
        dao.upsertByIdempotencyKey(
            OutboxEntity(
                idempotencyKey = "stmt:${statement.sha256}",
                kind = OutboxKind.MONEY_STATEMENT,
                payloadJson = EverythingJson.encodeToString(MoneyStatementOutboxPayload(statement.sha256)),
                createdAtMs = nowMs,
            ),
        )
    }

    fun readStoredRequest(filesDir: File, sha256: String): MoneyStatementRequest? {
        if (!isValidSha256(sha256)) return null
        val file = statementFile(filesDir, sha256)
        if (!file.isFile) return null
        return MoneyStatementJson.decodeFromString<MoneyStatementRequest>(file.readText(Charsets.UTF_8))
    }

    fun deleteStoredStatement(filesDir: File, sha256: String) {
        if (!isValidSha256(sha256)) return
        runCatching { statementFile(filesDir, sha256).delete() }
    }

    fun statementsDir(filesDir: File): File = File(filesDir, STATEMENTS_SUBDIR)

    fun statementFile(filesDir: File, sha256: String): File =
        File(statementsDir(filesDir), "$sha256.json")

    fun isValidSha256(value: String): Boolean = Sha256Pattern.matches(value)
}
