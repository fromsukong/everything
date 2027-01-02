package com.fromsukong.everything

import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TaskItemDto
import com.fromsukong.everything.domain.GROCERY_TASK_TITLE
import com.fromsukong.everything.domain.findGroceryTask
import com.fromsukong.everything.domain.parseSharedGroceryText
import com.fromsukong.everything.domain.planGroceryAdd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroceryListTest {
    private fun parsed(raw: String) = parseSharedGroceryText(raw)

    @Test
    fun splitsASingleLineOnCommas() {
        assertEquals(listOf("milk", "eggs", "brown bread"), parsed("milk, eggs,brown bread,"))
        assertEquals(listOf("นมสด", "ไข่ไก่", "ขนมปัง"), parsed("นมสด, ไข่ไก่、ขนมปัง"))
    }

    @Test
    fun keepsCommasWhenThereAreSeveralLines() {
        assertEquals(listOf("rice, jasmine", "eggs"), parsed("rice, jasmine\neggs,\n\n"))
        assertEquals(listOf("หมู ไม่ติดมัน, ครึ่งกิโล", "ผักชี"), parsed("หมู ไม่ติดมัน, ครึ่งกิโล\r\nผักชี"))
    }

    @Test
    fun keepsTheCommaInsideANumber() {
        assertEquals(listOf("1,000 napkins", "cups"), parsed("1,000 napkins, cups"))
    }

    @Test
    fun stripsBulletsNumberingAndCheckboxes() {
        assertEquals(
            listOf("milk", "eggs", "bread", "jam", "salt", "tea"),
            parsed("- milk\n* eggs\n• bread\n1. [ ] jam\n2) ☐ salt\n- [x] tea"),
        )
        assertEquals(
            listOf("นม", "ไข่", "น้ำปลา", "ข้าวสาร", "กระเทียม"),
            parsed("-นม\n1.ไข่\n๒. น้ำปลา\n✅ข้าวสาร\n☑️ กระเทียม"),
        )
    }

    @Test
    fun keepsQuantitiesThatOnlyLookLikeNumbering() {
        assertEquals(
            listOf("1.5 L milk", "2 eggs", "7-Up", "1/2 กก. หมู"),
            parsed("1.5 L milk\n2 eggs\n7-Up\n1/2 กก. หมู"),
        )
    }

    @Test
    fun dropsTheNoiseOfALineChatExport() {
        val copy = """
            [LINE] ประวัติการแชทกับ Nok
            บันทึกเมื่อ: 2027/01/02, 10:05
            2027.01.02 Saturday
            ส., 02/01/2027
            10:01${'\t'}Nok${'\t'}นมสด
            10:02${'\t'}Nok${'\t'}[สติกเกอร์]
            10:03 น.${'\t'}Nok${'\t'}ไข่ไก่ 10 ฟอง
        """.trimIndent()
        assertEquals(listOf("นมสด", "ไข่ไก่ 10 ฟอง"), parsed(copy))
    }

    @Test
    fun dropsSenderNamesAndTimes() {
        assertEquals(listOf("milk", "eggs"), parsed("10:01 Somchai milk\n10:02 Somchai eggs"))
        assertEquals(listOf("milk", "eggs"), parsed("[10:01] Somchai: milk\n[1/2, 10:02 PM] Nok: eggs"))
        assertEquals(listOf("น้ำตาล", "เกลือ"), parsed("Nok: น้ำตาล\nNok: เกลือ"))
        assertEquals(listOf("milk", "eggs", "bread"), parsed("Mom: milk, eggs, bread"))
    }

    @Test
    fun dropsHeadingLines() {
        assertEquals(listOf("นม", "ไข่"), parsed("ของที่ต้องซื้อ:\nนม\nไข่"))
        assertEquals(listOf("นม", "ไข่"), parsed("ซื้อของ: นม, ไข่"))
    }

    @Test
    fun leavesPlainItemsAlone() {
        assertEquals(listOf("green apples", "green tea"), parsed("green apples\ngreen tea"))
        assertEquals(listOf("ผงซักฟอก: ขนาดใหญ่"), parsed("ผงซักฟอก: ขนาดใหญ่"))
        // One time in front of one message: drop the time, keep the words.
        assertEquals(listOf("oat milk"), parsed("18:00 oat milk"))
    }

    @Test
    fun cutsAnItemToTheServerLimitAndIgnoresInvisibleMarks() {
        assertEquals(200, parsed("a".repeat(250)).single().length)
        assertEquals(listOf("นม", "ไข่"), parsed("\u200Bนม\u00A0\n\u200B\nไข่\uFEFF"))
        assertTrue(parsed("  \n10:01\n[Photo]").isEmpty())
    }

    private fun task(
        id: String,
        title: String,
        status: String = "inbox",
        paraItemId: String? = null,
        createdAt: String = "2027-01-01T00:00:00Z",
        items: List<TaskItemDto> = emptyList(),
        externalSource: String? = null,
    ) = TaskDto(
        id = id,
        title = title,
        status = status,
        paraItemId = paraItemId,
        createdAt = createdAt,
        items = items,
        externalSource = externalSource,
    )

    @Test
    fun findsTheOpenGroceryTask() {
        assertNull(
            findGroceryTask(
                listOf(
                    task("done", "Groceries", status = "done"),
                    task("archived", "ซื้อของ", status = "archived"),
                    task("github", "Groceries", externalSource = "github"),
                    task("other", "Pay grocery bill"),
                ),
            ),
        )
        val found = findGroceryTask(
            listOf(
                task("project", "Groceries", paraItemId = "p", createdAt = "2027-01-05T00:00:00Z"),
                task("old", "ซื้อของ"),
                task("new", " GROCERIES ", createdAt = "2027-01-02T00:00:00Z"),
            ),
        )
        assertEquals("new", found?.id)
    }

    @Test
    fun aChecklistThatMentionsGroceriesIsUsedWhenNoTitleMatchesExactly() {
        val items = listOf(TaskItemDto("1", "Milk", 0, done = false))
        val weekly = task("weekly", "Weekly groceries", items = items)
        assertEquals("weekly", findGroceryTask(listOf(task("bill", "Pay grocery bill"), weekly))?.id)
        assertEquals("exact", findGroceryTask(listOf(weekly, task("exact", "Grocery list")))?.id)
    }

    @Test
    fun plansOnlyWhatIsNotAlreadyWaiting() {
        val list = task(
            "g",
            "Groceries",
            items = listOf(
                TaskItemDto("1", "Milk", 0, done = false),
                TaskItemDto("2", "ไข่ไก่", 1, done = false),
                TaskItemDto("3", "Bread", 2, done = true),
            ),
        )
        val plan = planGroceryAdd(listOf(list), listOf(" milk ", "ไข่ไก่", "bread", "ข้าว", "ข้าว", "", "  "))
        assertEquals("g", plan.target?.id)
        assertEquals(listOf("bread", "ข้าว"), plan.newItems)
        assertEquals(3, plan.skipped)
    }

    @Test
    fun plansANewListWhenThereIsNone() {
        val plan = planGroceryAdd(emptyList(), listOf("นม", "eggs", "EGGS"))
        assertNull(plan.target)
        assertEquals(GROCERY_TASK_TITLE, plan.listTitle)
        assertEquals(listOf("นม", "eggs"), plan.newItems)
    }
}
