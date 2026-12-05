package com.nkjeff.quill;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import org.json.*;
import java.util.*;

final class NotesDb extends SQLiteOpenHelper {
    static final class Note { long id, updated; String uuid, title, body; }
    NotesDb(Context c) { super(c, "notes.db", null, 2); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE notes (_id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE, title TEXT NOT NULL, body TEXT NOT NULL, updated INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0)");
    }
    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if(oldVersion<2) {
            db.execSQL("ALTER TABLE notes ADD COLUMN uuid TEXT");
            try(Cursor c=db.rawQuery("SELECT _id FROM notes",null)) {
                while(c.moveToNext()) { ContentValues v=new ContentValues(); v.put("uuid",UUID.randomUUID().toString()); db.update("notes",v,"_id=?",new String[]{String.valueOf(c.getLong(0))}); }
            }
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_notes_uuid ON notes(uuid)");
        }
    }
    List<Note> all() {
        ArrayList<Note> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT _id,uuid,title,body,updated FROM notes WHERE deleted=0 ORDER BY updated DESC", null)) {
            while (c.moveToNext()) { Note n=new Note(); n.id=c.getLong(0); n.uuid=c.getString(1); n.title=c.getString(2); n.body=c.getString(3); n.updated=c.getLong(4); out.add(n); }
        }
        return out;
    }
    void save(long id, String title, String body) {
        ContentValues v=new ContentValues(); v.put("title", title); v.put("body", body); v.put("updated", System.currentTimeMillis()); v.put("deleted", 0);
        if (id == 0) { v.put("uuid",UUID.randomUUID().toString()); getWritableDatabase().insert("notes", null, v); }
        else getWritableDatabase().update("notes", v, "_id=?", new String[]{String.valueOf(id)});
    }
    void delete(long id) {
        ContentValues v=new ContentValues(); v.put("deleted",1); v.put("updated",System.currentTimeMillis());
        getWritableDatabase().update("notes",v,"_id=?",new String[]{String.valueOf(id)});
    }
    JSONArray snapshot() throws JSONException {
        JSONArray out=new JSONArray();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT uuid,title,body,updated,deleted FROM notes",null)) {
            while(c.moveToNext()) {
                JSONObject o=new JSONObject(); o.put("uuid",c.getString(0)); o.put("title",c.getString(1)); o.put("body",c.getString(2)); o.put("updated",c.getLong(3)); o.put("deleted",c.getInt(4)); out.put(o);
            }
        }
        return out;
    }
    void merge(JSONArray incoming) throws JSONException {
        SQLiteDatabase d=getWritableDatabase(); d.beginTransaction();
        try {
            for(int i=0;i<incoming.length();i++) {
                JSONObject o=incoming.getJSONObject(i);
                String uuid=o.getString("uuid");
                if(uuid.length()>64) continue;
                long updated=o.getLong("updated");
                try(Cursor c=d.rawQuery("SELECT updated FROM notes WHERE uuid=?",new String[]{uuid})) {
                    if(c.moveToFirst() && c.getLong(0)>=updated) continue;
                }
                ContentValues v=new ContentValues(); v.put("uuid",uuid); v.put("title",o.optString("title","")); v.put("body",o.optString("body","")); v.put("updated",updated); v.put("deleted",o.optInt("deleted",0)==1?1:0);
                int changed=d.update("notes",v,"uuid=?",new String[]{uuid});
                if(changed==0) d.insert("notes",null,v);
            }
            d.setTransactionSuccessful();
        } finally { d.endTransaction(); }
    }
}
