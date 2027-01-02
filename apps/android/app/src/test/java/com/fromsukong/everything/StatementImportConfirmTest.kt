package com.fromsukong.everything

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.money.CaptureRules
import com.fromsukong.everything.money.StatementImport
import com.fromsukong.everything.money.StatementImportScreen
import com.fromsukong.everything.money.StatementImportUiState
import com.fromsukong.everything.money.StatementImportViewModel
import com.fromsukong.everything.ui.EverythingTheme
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A PDF another app sends in, counting how often its bytes are opened. */
class SharedPdfProvider : ContentProvider() {
    lateinit var pdf: File

    @Volatile
    var opens = 0

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        opens++
        return ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME))
        .apply { addRow(arrayOf<Any>("synthetic statement.pdf")) }

    override fun onCreate(): Boolean = true
    override fun getType(uri: Uri): String = "application/pdf"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class StatementImportConfirmTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()

    private fun writePdf(): File {
        PDFBoxResourceLoader.init(app)
        val file = File(app.cacheDir, "shared.pdf")
        PDDocument().use { document ->
            val page = PDPage()
            document.addPage(page)
            PDPageContentStream(document, page).use { content ->
                content.beginText()
                content.setFont(PDType1Font.HELVETICA, 12f)
                content.newLineAtOffset(72f, 700f)
                content.showText("Synthetic statement to confirm")
                content.endText()
            }
            document.save(file)
        }
        return file
    }

    private fun await(viewModel: StatementImportViewModel, done: (StatementImportUiState) -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!done(viewModel.uiState.value)) {
            check(System.currentTimeMillis() < deadline) { "state stayed ${viewModel.uiState.value}" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun isQueued(sha256: String): Boolean = runBlocking {
        EverythingDatabase.getInstance(app).outboxDao().listAll()
            .any { it.idempotencyKey == "stmt:$sha256" }
    }

    @Test
    fun nothingIsReadStoredOrQueuedUntilConfirmed() {
        val authority = "com.example.sharer.files"
        val provider = Robolectric.buildContentProvider(SharedPdfProvider::class.java)
            .create(authority)
            .get()
        provider.pdf = writePdf()
        val sha256 = CaptureRules.sha256Hex(provider.pdf.readBytes())
        val stored = StatementImport.statementFile(app.filesDir, sha256)
        val viewModel = StatementImportViewModel(app)

        viewModel.start(Uri.parse("content://$authority/1"), "com.example.sharer")
        await(viewModel) { it is StatementImportUiState.Confirm }

        assertEquals(StatementImportUiState.Confirm("synthetic statement.pdf"), viewModel.uiState.value)
        assertEquals(0, provider.opens)
        assertFalse(stored.exists())
        assertFalse(isQueued(sha256))

        viewModel.confirm()
        viewModel.confirm()
        await(viewModel) { it is StatementImportUiState.Saved || it is StatementImportUiState.Error }

        assertEquals(StatementImportUiState.Saved(1), viewModel.uiState.value)
        assertEquals(1, provider.opens)
        assertTrue(stored.isFile)
        assertTrue(isQueued(sha256))
    }

    @Test
    fun confirmScreenShowsTheFileNameAndWaitsForTheTap() {
        var confirmed = 0
        var cancelled = 0
        composeRule.setContent {
            EverythingTheme {
                StatementImportScreen(
                    state = StatementImportUiState.Confirm("synthetic statement.pdf"),
                    onConfirm = { confirmed++ },
                    onSubmitPassword = {},
                    onDone = { cancelled++ },
                )
            }
        }

        composeRule.onNodeWithText("synthetic statement.pdf").assertIsDisplayed()
        composeRule.waitForIdle()
        assertEquals(0, confirmed)

        composeRule.onNodeWithText("Import").performClick()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()
        assertEquals(1, confirmed)
        assertEquals(1, cancelled)
    }
}
