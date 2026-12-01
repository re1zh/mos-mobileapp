package ru.mos.food

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Entry(val recipe: Int, val portions: Int, val meal: String)

class DiaryDb(context: Context) : SQLiteOpenHelper(context, "diary.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE entry (id INTEGER PRIMARY KEY, day TEXT NOT NULL, recipe INTEGER NOT NULL, portions INTEGER NOT NULL, meal TEXT NOT NULL)")
        db.execSQL("CREATE TABLE favorite (recipe INTEGER PRIMARY KEY)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun favorites() = readableDatabase.rawQuery("SELECT recipe FROM favorite", null).use {
        buildSet { while (it.moveToNext()) add(it.getInt(0)) }
    }

    fun setFavorite(id: Int, enabled: Boolean) {
        if (enabled) writableDatabase.execSQL("INSERT OR IGNORE INTO favorite VALUES (?)", arrayOf(id))
        else writableDatabase.delete("favorite", "recipe=?", arrayOf(id.toString()))
    }

    fun add(day: String, entry: Entry) {
        writableDatabase.insertOrThrow("entry", null, ContentValues().apply {
            put("day", day)
            put("recipe", entry.recipe)
            put("portions", entry.portions)
            put("meal", entry.meal)
        })
    }

    fun entries(day: String) = readableDatabase.rawQuery(
        "SELECT recipe, portions, meal FROM entry WHERE day=? ORDER BY id", arrayOf(day)
    ).use { cursor ->
        buildList { while (cursor.moveToNext()) add(Entry(cursor.getInt(0), cursor.getInt(1), cursor.getString(2))) }
    }
}
