package com.friday.wimm.data.database

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import androidx.core.database.sqlite.transaction
import com.friday.wimm.MyApplication
import com.friday.wimm.ui.theme.DetailLayout
import com.friday.wimm.ui.theme.Skin
import com.friday.wimm.ui.theme.LedgerDisplayMode
import org.json.JSONArray
import org.json.JSONObject
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class LedgerBackup(private val app: MyApplication) {
    private val tables = listOf("categories", "merchant_categories", "keyword_categories", "import_records", "cards",
        "card_categories", "card_merchant_categories", "transactions")
    private val prefs = app.getSharedPreferences("wimm_prefs", Context.MODE_PRIVATE)

    fun write(uri: Uri) {
        val doc = JSONObject().put("format", "wimm-1").put("schema", DatabaseHelper.DATABASE_VERSION)
            .put("skin", prefs.getString("skin", "PINE")).put("mode", prefs.getString("mode", "SYSTEM"))
            .put("detail_layout", DetailLayout.fromName(prefs.getString("detail_layout", null)).name)
            .put("hidden_home_cards", JSONArray(prefs.getStringSet("hidden_home_cards", emptySet()).orEmpty()))
            .put("card", prefs.getLong("selected_card_id", -1))
        app.databaseHelper.readableDatabase.transaction {
            for (table in tables) {
                val rows = JSONArray()
                query(table, null, null, null, null, null, null).use { cursor ->
                    val names = cursor.columnNames
                    while (cursor.moveToNext()) {
                        val row = JSONObject()
                        names.forEachIndexed { i, name ->
                            when (cursor.getType(i)) {
                                Cursor.FIELD_TYPE_NULL -> row.put(name, JSONObject.NULL)
                                Cursor.FIELD_TYPE_INTEGER -> row.put(name, cursor.getLong(i))
                                else -> row.put(name, cursor.getString(i))
                            }
                        }
                        rows.put(row)
                    }
                }
                doc.put(table, rows)
            }
        }
        val bytes = doc.toString().toByteArray()
        require(bytes.size <= MAX_SIZE)
        GZIPOutputStream(requireNotNull(app.contentResolver.openOutputStream(uri, "wt"))).use { it.write(bytes) }
    }

    fun read(uri: Uri): JSONObject {
        val bytes = java.io.ByteArrayOutputStream()
        requireNotNull(app.contentResolver.openInputStream(uri)).use { input ->
            GZIPInputStream(input).use { stream ->
                val buf = ByteArray(8192)
                while (true) {
                    val count = stream.read(buf)
                    if (count < 0) break
                    require(bytes.size() + count <= MAX_SIZE)
                    bytes.write(buf, 0, count)
                }
            }
        }
        val doc = JSONObject(bytes.toString("UTF-8"))
        require(doc.getString("format") == "wimm-1" && doc.getInt("schema") in 8..DatabaseHelper.DATABASE_VERSION)
        Skin.valueOf(doc.getString("skin"))
        LedgerDisplayMode.valueOf(doc.getString("mode"))
        doc.getLong("card")
        if (doc.has("hidden_home_cards")) {
            val hidden = doc.getJSONArray("hidden_home_cards")
            for (i in 0 until hidden.length()) hidden.getLong(i)
        }
        val db = app.databaseHelper.readableDatabase
        if (doc.getInt("schema") < 10) doc.put("keyword_categories", JSONArray())
        tables.forEach { table ->
            val cols = db.rawQuery("SELECT * FROM $table LIMIT 0", null).use { it.columnNames.toSet() }
            val rows = doc.getJSONArray(table)
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                require(row.keys().asSequence().toSet() == cols)
                if (table == "transactions") {
                    require(row.getLong("timestamp") >= 0 && row.getLong("amountCents") >= 0)
                    require(row.getString("type") in setOf("income", "expense"))
                }
            }
        }
        return doc
    }

    fun restore(doc: JSONObject) {
        app.databaseHelper.writableDatabase.transaction {
            for (table in tables.asReversed()) delete(table, null, null)
            for (table in tables) {
                val columns = rawQuery("SELECT * FROM $table LIMIT 0", null).use { it.columnNames }
                val rows = doc.getJSONArray(table)
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    val values = ContentValues()
                    for (name in columns) {
                        when (val value = row.get(name)) {
                            JSONObject.NULL -> values.putNull(name)
                            is String -> values.put(name, value)
                            is Int -> values.put(name, value)
                            is Long -> values.put(name, value)
                            else -> error("备份字段类型不正确")
                        }
                    }
                    insertOrThrow(table, null, values)
                }
            }
            if (doc.getInt("schema") == 8) app.databaseHelper.initializeCategories(this)
            if (doc.getInt("schema") < 11) app.databaseHelper.initializeKeywords(this, doc.getInt("schema"))
            val hidden = doc.optJSONArray("hidden_home_cards") ?: JSONArray()
            val hiddenIds = (0 until hidden.length()).map { hidden.getLong(it).toString() }.toSet()
            check(prefs.edit().putStringSet("hidden_home_cards", hiddenIds)
                .putLong("selected_card_id", doc.getLong("card"))
                .putString("skin", doc.getString("skin")).putString("mode", doc.getString("mode"))
                .putString("detail_layout", DetailLayout.fromName(doc.optString("detail_layout")).name).commit())
        }
        app.databaseHelper.changed()
        app.getSystemService(android.app.NotificationManager::class.java).cancelAll()
    }

    companion object {
        private const val MAX_SIZE = 32 * 1024 * 1024
    }
}
