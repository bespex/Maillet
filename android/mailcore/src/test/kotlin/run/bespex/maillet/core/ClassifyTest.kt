package run.bespex.maillet.core

import org.json.JSONArray
import org.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertEquals

class ClassifyTest {
    /** The same cases as in `parse.rs`: both apps must classify person vs. bulk identically. */
    @Test
    fun theCasesSharedWithTheDesktop() {
        val cases = JSONArray(javaClass.getResource("/classify-cases.json")!!.readText())
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            fun opt(key: String): String? = if (c.isNull(key)) null else c.getString(key)
            val got = MailClient.classifyBulk(
                from = opt("from"),
                listUnsubscribe = opt("list_unsubscribe"),
                listId = opt("list_id"),
                precedence = opt("precedence"),
                autoSubmitted = opt("auto_submitted"),
            )
            assertEquals(opt("why"), got, c.getString("name"))
        }
    }
}
