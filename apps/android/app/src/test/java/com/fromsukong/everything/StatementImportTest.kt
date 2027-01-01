package com.fromsukong.everything

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.money.CaptureRules
import com.fromsukong.everything.money.MoneyStatementJson
import com.fromsukong.everything.money.MoneyStatementOutboxPayload
import com.fromsukong.everything.money.MoneyStatementRequest
import com.fromsukong.everything.money.ParsedStatement
import com.fromsukong.everything.money.StatementImport
import com.fromsukong.everything.money.StatementParseResult
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class StatementImportTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
    }

    private fun buildPdf(userPassword: String?, text: String?): ByteArray {
        val document = PDDocument()
        try {
            val page = PDPage()
            document.addPage(page)
            if (text != null) {
                PDPageContentStream(document, page).use { content ->
                    content.beginText()
                    content.setFont(PDType1Font.HELVETICA, 12f)
                    content.newLineAtOffset(72f, 700f)
                    content.showText(text)
                    content.endText()
                }
            }
            if (userPassword != null) {
                val policy = StandardProtectionPolicy("synthetic-owner", userPassword, AccessPermission())
                policy.encryptionKeyLength = 128
                document.protect(policy)
            }
            val output = ByteArrayOutputStream()
            document.save(output)
            return output.toByteArray()
        } finally {
            document.close()
        }
    }

    @Test
    fun passwordProtectedPdfNeedsPasswordThenWrongThenRight() {
        val bytes = buildPdf("synthetic-password", "Synthetic statement page one")
        val expectedSha = CaptureRules.sha256Hex(bytes)
        assertEquals(64, expectedSha.length)

        assertEquals(
            StatementParseResult.NeedsPassword,
            StatementImport.parse(context, bytes, "synthetic statement.pdf", null, password = null),
        )
        assertEquals(
            StatementParseResult.WrongPassword,
            StatementImport.parse(context, bytes, "synthetic statement.pdf", null, password = "wrong-password"),
        )
        val result = StatementImport.parse(
            context,
            bytes,
            "synthetic statement.pdf",
            sourcePackage = "com.example.bank",
            password = "synthetic-password",
        )
        assertTrue(result is StatementParseResult.Parsed)
        val statement = (result as StatementParseResult.Parsed).statement
        assertEquals(expectedSha, statement.sha256)
        assertEquals(1, statement.pageCount)
        assertEquals("synthetic statement.pdf", statement.filename)
        assertEquals("com.example.bank", statement.sourcePackage)
        assertTrue(statement.text.contains("Synthetic statement page one"))
    }

    @Test
    fun unprotectedPdfParsesAndEmptyPdfFails() {
        val parsed = StatementImport.parse(
            context,
            buildPdf(null, "Synthetic plain text"),
            "synthetic.pdf",
            null,
            password = null,
        )
        assertTrue(parsed is StatementParseResult.Parsed)
        assertEquals(1, (parsed as StatementParseResult.Parsed).statement.pageCount)

        val empty = StatementImport.parse(context, buildPdf(null, null), "blank.pdf", null, password = null)
        assertEquals(StatementParseResult.Failed(StatementImport.NO_TEXT_MESSAGE), empty)
    }

    @Test
    fun filenameSanitizationRemovesControlsAndFallsBack() {
        assertEquals("statement.pdf", StatementImport.sanitizeFilename(null))
        assertEquals("statement.pdf", StatementImport.sanitizeFilename("\u0000\n "))
        assertEquals("synthetic.pdf", StatementImport.sanitizeFilename("syn\u0000thetic\n.pdf"))
        val longName = "x".repeat(300) + ".pdf"
        assertEquals(255, CaptureRules.truncateCodePoints(longName, 255).length)
        assertEquals(255, StatementImport.sanitizeFilename(longName).length)
    }

    @Test
    fun requestJsonOmitsAbsentSourcePackageAndBlankStoredDeviceId() {
        val request = MoneyStatementRequest(
            deviceId = "",
            sha256 = "a".repeat(64),
            filename = "synthetic.pdf",
            sourcePackage = null,
            pageCount = 1,
            text = "Synthetic text",
        )
        val encoded = MoneyStatementJson.encodeToString(request)
        assertFalse(encoded.contains("sourcePackage"))
        assertTrue(encoded.contains("\"deviceId\":\"\""))
        val decoded = MoneyStatementJson.decodeFromString<MoneyStatementRequest>(encoded)
        assertEquals(request, decoded)
    }

    @Test
    fun queueWritesStatementFileAndOutboxPayloadContainsOnlySha() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, EverythingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val sha = "b".repeat(64)
            val statement = ParsedStatement(
                sha256 = sha,
                filename = "synthetic statement.pdf",
                sourcePackage = "com.example.bank",
                pageCount = 2,
                text = "Synthetic statement body",
            )
            val target = StatementImport.statementFile(context.filesDir, sha)
            target.delete()

            StatementImport.queue(db.outboxDao(), context.filesDir, statement, nowMs = 1234L)

            val row = db.outboxDao().listAll().single()
            assertEquals("stmt:$sha", row.idempotencyKey)
            assertEquals(OutboxKind.MONEY_STATEMENT, row.kind)
            assertFalse(row.payloadJson.contains("Synthetic statement body"))
            assertFalse(row.payloadJson.contains("synthetic statement.pdf"))
            val payload = EverythingJson.decodeFromString<MoneyStatementOutboxPayload>(row.payloadJson)
            assertEquals(sha, payload.sha256)

            assertTrue(target.isFile)
            val stored = MoneyStatementJson.decodeFromString<MoneyStatementRequest>(target.readText())
            assertEquals("", stored.deviceId)
            assertEquals(sha, stored.sha256)
            assertEquals("synthetic statement.pdf", stored.filename)
            assertEquals("com.example.bank", stored.sourcePackage)
            assertEquals(2, stored.pageCount)
            assertEquals("Synthetic statement body", stored.text)
            assertEquals(stored, StatementImport.readStoredRequest(context.filesDir, sha))

            db.outboxDao().markDead(row.id, "Money request rejected (HTTP 400)")
            StatementImport.queue(db.outboxDao(), context.filesDir, statement, nowMs = 5678L)
            val revived = db.outboxDao().listAll().single()
            assertFalse(revived.dead)
            assertEquals(null, revived.lastError)

            StatementImport.deleteStoredStatement(context.filesDir, sha)
            assertFalse(target.exists())
        } finally {
            db.close()
        }
    }
}
