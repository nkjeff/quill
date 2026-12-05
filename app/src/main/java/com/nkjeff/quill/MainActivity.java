package com.nkjeff.quill;

import android.app.*;
import android.os.Bundle;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class MainActivity extends Activity {
    private NotesDb db; private LinearLayout list;
    @Override public void onCreate(Bundle b) { super.onCreate(b); getWindow().setStatusBarColor(Color.BLACK); getWindow().setNavigationBarColor(Color.BLACK); getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR ^ View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR); db=new NotesDb(this); render(); }
    private TextView text(String s,int size) { TextView t=new TextView(this); t.setText(s); t.setTextColor(Color.WHITE); t.setTextSize(size); t.setPadding(20,18,20,18); return t; }
    private void render() {
        LinearLayout root=new LinearLayout(this); root.setOrientation(1); root.setBackgroundColor(Color.BLACK);
        Button add=new Button(this); add.setText("+"); add.setTextColor(Color.WHITE); add.setBackgroundColor(Color.BLACK); add.setOnClickListener(v->edit(0,"","")); root.addView(add,new LinearLayout.LayoutParams(-1,56));
        ScrollView scroll=new ScrollView(this); list=new LinearLayout(this); list.setOrientation(1); scroll.addView(list); root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1)); setContentView(root); refresh();
    }
    private void refresh() {
        list.removeAllViews();
        for (NotesDb.Note n:db.all()) {
            String label=n.title.trim().isEmpty() ? n.body : n.title;
            TextView row=text(label,17); list.addView(row,new LinearLayout.LayoutParams(-1,-2));
            row.setOnClickListener(v->edit(n.id,n.title,n.body));
            row.setOnLongClickListener(v->{ new AlertDialog.Builder(this).setItems(new String[]{"删除"},(d,w)->{db.delete(n.id);refresh();}).show(); return true; });
        }
    }
    private void edit(long id,String title,String body) {
        LinearLayout box=new LinearLayout(this); box.setOrientation(1); box.setPadding(18,8,18,8); box.setBackgroundColor(Color.BLACK);
        EditText t=new EditText(this); t.setSingleLine(true); t.setTextColor(Color.WHITE); t.setHintTextColor(0xff888888); t.setHint("标题"); t.setText(title);
        EditText b=new EditText(this); b.setTextColor(Color.WHITE); b.setHintTextColor(0xff888888); b.setHint("笔记"); b.setGravity(Gravity.TOP); b.setMinLines(8); b.setText(body);
        box.addView(t); box.addView(b);
        new AlertDialog.Builder(this).setView(box).setPositiveButton("保存",(d,w)->{db.save(id,t.getText().toString(),b.getText().toString());refresh();}).setNegativeButton("取消",null).show();
    }
    @Override protected void onDestroy(){ if(db!=null) db.close(); super.onDestroy(); }
}
