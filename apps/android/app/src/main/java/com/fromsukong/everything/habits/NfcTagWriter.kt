package com.fromsukong.everything.habits

import android.app.Activity
import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import java.io.IOException
import java.util.UUID

sealed interface NfcLinkResult {
    data class Success(val tagId: String, val usedFallbackUid: Boolean) : NfcLinkResult
    data class Error(val message: String, val openNfcSettings: Boolean = false) : NfcLinkResult
}

sealed interface NfcLinkStatus {
    data object Scanning : NfcLinkStatus
    data object Writing : NfcLinkStatus
    data class Success(val message: String) : NfcLinkStatus
    data class Error(val message: String, val openNfcSettings: Boolean = false) : NfcLinkStatus
}

enum class NfcAvailability {
    AVAILABLE,
    DISABLED,
    UNAVAILABLE,
}

fun checkNfcAvailability(activity: Activity): NfcAvailability {
    val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return NfcAvailability.UNAVAILABLE
    return if (adapter.isEnabled) NfcAvailability.AVAILABLE else NfcAvailability.DISABLED
}

private const val READER_FLAGS =
    NfcAdapter.FLAG_READER_NFC_A or
        NfcAdapter.FLAG_READER_NFC_B or
        NfcAdapter.FLAG_READER_NFC_F or
        NfcAdapter.FLAG_READER_NFC_V

fun enableNfcReader(activity: Activity, onTag: (Tag) -> Unit): NfcAvailability {
    val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return NfcAvailability.UNAVAILABLE
    if (!adapter.isEnabled) return NfcAvailability.DISABLED
    return try {
        adapter.enableReaderMode(
            activity,
            { tag -> onTag(tag) },
            READER_FLAGS,
            null,
        )
        NfcAvailability.AVAILABLE
    } catch (_: SecurityException) {
        NfcAvailability.UNAVAILABLE
    }
}

fun disableNfcReader(activity: Activity) {
    val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return
    runCatching { adapter.disableReaderMode(activity) }
}

/**
 * Extracts a validated tagId from a discovered tag when the app is open:
 * prefers an existing `everything://nfc/<id>` NDEF URI record, else falls back to the hardware UID hex.
 */
fun readTagIdForFallback(tag: Tag): String? {
    val ndef = Ndef.get(tag)
    if (ndef != null) {
        val uriFromRecord = runCatching {
            val msg = ndef.cachedNdefMessage ?: run {
                ndef.connect()
                try {
                    ndef.ndefMessage
                } finally {
                    runCatching { ndef.close() }
                }
            }
            msg?.records
                ?.firstNotNullOfOrNull { record ->
                    record.toUri()?.toString()?.let(::parseNfcUri)
                }
        }.getOrNull()
        if (uriFromRecord != null) return uriFromRecord
    }
    return uidBytesToHex(tag.id)
}

/**
 * Writes `everything://nfc/<newUuid>` + Android Application Record to a writable NTAG/NDEF tag.
 * If the tag is read-only or not NDEF-writable, falls back to its hardware UID in hex.
 * Plain errors are returned for tags that are too small or pulled away too fast.
 * Never logs tag ids.
 */
fun writeOrFallbackTagId(tag: Tag): NfcLinkResult {
    val newUuid = UUID.randomUUID().toString()
    val uriRecord = NdefRecord.createUri(encodeNfcUri(newUuid))
    val aarRecord = NdefRecord.createApplicationRecord(NFC_APP_PACKAGE)
    val message = NdefMessage(arrayOf(uriRecord, aarRecord))
    val requiredBytes = message.toByteArray().size

    val ndef = Ndef.get(tag)
    if (ndef != null) {
        if (!ndef.isWritable) {
            return fallbackUidResult(tag)
        }
        if (ndef.maxSize in 1 until requiredBytes) {
            return NfcLinkResult.Error("This tag is too small to store a link.")
        }
        return try {
            ndef.connect()
            ndef.writeNdefMessage(message)
            NfcLinkResult.Success(tagId = newUuid, usedFallbackUid = false)
        } catch (_: TagLostException) {
            NfcLinkResult.Error("Moved away too fast. Hold the phone on the tag until it finishes.")
        } catch (_: FormatException) {
            fallbackUidResult(tag)
        } catch (_: IOException) {
            fallbackUidResult(tag)
        } catch (_: SecurityException) {
            fallbackUidResult(tag)
        } finally {
            runCatching { ndef.close() }
        }
    }

    val formatable = NdefFormatable.get(tag)
    if (formatable != null) {
        return try {
            formatable.connect()
            formatable.format(message)
            NfcLinkResult.Success(tagId = newUuid, usedFallbackUid = false)
        } catch (_: TagLostException) {
            NfcLinkResult.Error("Moved away too fast. Hold the phone on the tag until it finishes.")
        } catch (_: FormatException) {
            NfcLinkResult.Error("This tag is too small to store a link.")
        } catch (_: IOException) {
            fallbackUidResult(tag)
        } catch (_: SecurityException) {
            fallbackUidResult(tag)
        } finally {
            runCatching { formatable.close() }
        }
    }

    return fallbackUidResult(tag)
}

private fun fallbackUidResult(tag: Tag): NfcLinkResult {
    val uidHex = uidBytesToHex(tag.id)
        ?: return NfcLinkResult.Error("This tag could not be written or read. Try another tag.")
    return NfcLinkResult.Success(tagId = uidHex, usedFallbackUid = true)
}
