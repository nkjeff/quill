package com.nkjeff.quill;

import android.app.*;
import android.os.Bundle;
import android.Manifest;
import android.content.pm.PackageManager;
import android.bluetooth.*;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import java.security.SecureRandom;
import java.util.*;

public final class MainActivity extends Activity {
    private static final int REQ_BT=77;
    private NotesDb db; private LinearLayout list; private BluetoothSync sync; private BluetoothAdapter adapter;
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK); getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR ^ View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        db=new NotesDb(this); sync=new BluetoothSync(this,db);
        adapter=BluetoothAdapter.getDefaultAdapter(); render();
    }
    private TextView text(String s,int size) { TextView t=new TextView(this); t.setText(s); t.setTextColor(Color.WHITE); t.setTextSize(size); t.setPadding(20,18,20,18); return t; }
    private void render() {
        LinearLayout root=new LinearLayout(this); root.setOrientation(1); root.setBackgroundColor(Color.BLACK);
        LinearLayout actions=new LinearLayout(this); actions.setOrientation(0);
        Button add=new Button(this); add.setText("+"); add.setTextColor(Color.WHITE); add.setBackgroundColor(Color.BLACK); add.setOnClickListener(v->edit(0,"",""));
        Button bt=new Button(this); bt.setText("蓝牙同步"); bt.setTextColor(Color.WHITE); bt.setBackgroundColor(Color.BLACK); bt.setOnClickListener(v->beginBluetooth());
        actions.addView(add,new LinearLayout.LayoutParams(0,56,1)); actions.addView(bt,new LinearLayout.LayoutParams(0,56,1));
        root.addView(actions);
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
    private void beginBluetooth() {
        if(adapter==null){ message("此设备不支持蓝牙"); return; }
        if(android.os.Build.VERSION.SDK_INT>=31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.BLUETOOTH_SCAN},REQ_BT); return;
        }
        if(!adapter.isEnabled()){ message("请先在系统设置中开启蓝牙"); return; }
        new AlertDialog.Builder(this).setTitle("蓝牙同步")
            .setItems(new String[]{"等待另一台设备连接","连接已配对设备"},(d,which)->{if(which==0)waitForPeer();else choosePeer();}).show();
    }
    private String newPin(){ return String.format(java.util.Locale.US,"%06d",new SecureRandom().nextInt(1000000)); }
    private void waitForPeer() {
        String pin=newPin();
        new AlertDialog.Builder(this).setTitle("等待连接")
            .setMessage("在另一台设备选择“连接已配对设备”，输入此配对码：\n\n"+pin+"\n\n请仅向你自己的设备提供此码。配对码仅本次连接有效。")
            .setPositiveButton("开始等待",(d,w)->{message("正在等待蓝牙连接…请保持本应用打开");sync.listen(pin,m->runOnUiThread(()->{message(m);refresh();}));})
            .setNegativeButton("取消",null).show();
    }
    private void choosePeer() {
        try {
            Set<BluetoothDevice> devices=adapter.getBondedDevices();
            if(devices.isEmpty()){message("没有已配对设备。请先在 Android 蓝牙设置中完成设备配对。");return;}
            ArrayList<BluetoothDevice> rows=new ArrayList<>(devices); String[] names=new String[rows.size()];
            for(int i=0;i<rows.size();i++){BluetoothDevice x=rows.get(i); names[i]=x.getName()+"  ("+x.getAddress()+")";}
            new AlertDialog.Builder(this).setTitle("选择已配对设备").setItems(names,(d,index)->enterPin(rows.get(index))).show();
        } catch(SecurityException e){message("缺少蓝牙连接权限，请允许后重试");}
    }
    private void enterPin(BluetoothDevice device) {
        EditText input=new EditText(this); input.setHint("输入另一台设备显示的6位配对码"); input.setInputType(2); input.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle("安全配对").setView(input).setPositiveButton("连接并同步",(d,w)->{
            String pin=input.getText().toString();
            if(!pin.matches("[0-9]{6}")){message("请输入6位数字配对码");return;}
            message("正在连接…请保持两台设备的应用打开");
            sync.connect(device,pin,m->runOnUiThread(()->{message(m);refresh();}));
        }).setNegativeButton("取消",null).show();
    }
    private void message(String s){new AlertDialog.Builder(this).setMessage(s).setPositiveButton("确定",null).show();}
    @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(requestCode,permissions,results);
        if(requestCode==REQ_BT){ if(results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED) beginBluetooth(); else message("需要蓝牙连接权限才能同步"); }
    }
    @Override protected void onDestroy(){ if(db!=null) db.close(); super.onDestroy(); }
}
