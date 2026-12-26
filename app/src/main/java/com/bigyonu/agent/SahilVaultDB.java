package com.bigyonu.agent;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class SahilVaultDB extends SQLiteOpenHelper {

    private static final String DB_NAME = "SahilVault.db";
    private static final int DB_VERSION = 1;

    private static final String TABLE_MEMORIES = "memories";
    private static final String TABLE_TASKS = "tasks";

    public SahilVaultDB(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE_MEMORIES + " (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "content TEXT NOT NULL, " +
                "is_summary INTEGER DEFAULT 0, " +
                "created_at TEXT)");

        db.execSQL("CREATE TABLE " + TABLE_TASKS + " (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "title TEXT NOT NULL, " +
                "status TEXT DEFAULT 'PENDING', " +
                "created_at TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_MEMORIES);
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_TASKS);
        onCreate(db);
    }

    public void saveMemory(String content) {
        if (content == null || content.trim().isEmpty()) return;
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("content", content.trim());
        cv.put("is_summary", 0);
        cv.put("created_at", now());
        db.insert(TABLE_MEMORIES, null, cv);
    }

    public String getFullVaultContext() {
        SQLiteDatabase db = this.getReadableDatabase();
        StringBuilder sb = new StringBuilder();
        Cursor c = db.rawQuery("SELECT content FROM " + TABLE_MEMORIES + " ORDER BY id DESC LIMIT 25", null);
        if (c != null) {
            while (c.moveToNext()) {
                sb.insert(0, "- " + c.getString(0) + "\n");
            }
            c.close();
        }
        return sb.toString();
    }

    public int getRawMemoryCount() {
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_MEMORIES + " WHERE is_summary = 0", null);
        int count = 0;
        if (c != null) {
            if (c.moveToFirst()) count = c.getInt(0);
            c.close();
        }
        return count;
    }

    public void replaceWithNightlySummary(String compressedSummary) {
        if (compressedSummary == null || compressedSummary.trim().isEmpty()) return;
        SQLiteDatabase db = this.getWritableDatabase();
        db.delete(TABLE_MEMORIES, "is_summary = 0", null);
        ContentValues cv = new ContentValues();
        cv.put("content", "[Compressed Summary]: " + compressedSummary.trim());
        cv.put("is_summary", 1);
        cv.put("created_at", now());
        db.insert(TABLE_MEMORIES, null, cv);
    }

    public void addTask(String title) {
        if (title == null || title.trim().isEmpty()) return;
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("title", title.trim());
        cv.put("status", "PENDING");
        cv.put("created_at", now());
        db.insert(TABLE_TASKS, null, cv);
    }

    public String getPendingTaskAlert() {
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor c = db.rawQuery("SELECT id, title FROM " + TABLE_TASKS + " WHERE status = 'PENDING' ORDER BY id ASC LIMIT 1", null);
        String task = null;
        if (c != null) {
            if (c.moveToFirst()) {
                task = c.getString(1);
            }
            c.close();
        }
        return task;
    }

    public void completeAllTasks() {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("status", "DONE");
        db.update(TABLE_TASKS, cv, "status = 'PENDING'", null);
    }

    private String now() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date());
    }
}

