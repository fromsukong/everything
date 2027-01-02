package com.fromsukong.everything

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BackupRulesTest {
    private val everyDomain = setOf(
        "root", "file", "database", "sharedpref", "external",
        "device_root", "device_file", "device_database", "device_sharedpref",
    )

    /** Domains excluded whole, per section. Any include rule fails the test. */
    private fun excluded(resource: Int, sections: Set<String>): Map<String, Set<String>> {
        val parser = ApplicationProvider.getApplicationContext<Application>().resources.getXml(resource)
        val found = mutableMapOf<String, MutableSet<String>>()
        var section = ""
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when {
                parser.name in sections -> section = parser.name
                parser.name == "exclude" && parser.getAttributeValue(null, "path") == "." ->
                    found.getOrPut(section) { mutableSetOf() }
                        .add(parser.getAttributeValue(null, "domain"))
                parser.name != "data-extraction-rules" -> error("unexpected rule <${parser.name}>")
            }
        }
        return found
    }

    @Test
    fun cloudBackupAndDeviceTransferExcludeEveryDomain() {
        val sections = setOf("cloud-backup", "device-transfer")
        assertEquals(
            sections.associateWith { everyDomain },
            excluded(R.xml.data_extraction_rules, sections),
        )
    }

    @Test
    fun legacyFullBackupExcludesEveryDomain() {
        val sections = setOf("full-backup-content")
        assertEquals(
            sections.associateWith { everyDomain },
            excluded(R.xml.backup_rules, sections),
        )
    }
}
