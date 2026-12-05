package com.nkjeff.quill;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;

final class NotesDb extends SQLiteOpenHelper {
    static final class Note { long id, updated; String title, body; }
    NotesDb(Context c) { super(c, "notes.db", null, 1); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE notes (_id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, body TEXT NOT NULL, updated INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0)");
    }
    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) { }
    List<Note> all() {
        ArrayList<Note> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT _id,title,body,updated FROM notes WHERE deleted=0 ORDER BY updated DESC", null)) {
            while (c.moveToNext()) { Note n=new Note(); n.id=c.getLong(0); n.title=c.getString(1); n.body=c.getString(2); n.updated=c.getLong(3); out.add(n); }
        }
        return out;
    }
    void save(long id, String title, String body) {
        ContentValues v=new ContentValues(); v.put("title", title); v.put("body", body); v.put("updated", System.currentTimeMillis()); v.put("deleted", 0);
        if (id == 0) getWritableDatabase().insert("notes", null, v); else getWritableDatabase().update("notes", v, "_id=?", new String[]{String.valueOf(id)});
    }
    void delete(long id) {
        ContentValues v=new ContentValues(); v.put("deleted",1); v.put("updated",System.currentTimeMillis());
        getWritableDatabase().update("notes",v,"_id=?",new String[]{String.valueOf(id)});
    }
}
