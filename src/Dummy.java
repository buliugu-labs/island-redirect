package dev.buliugu.islandredirect;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Toast;

/** 占位 Activity: 让模块扫描器/启动状态机看得见我们; 打开即自毁. */
public class Dummy extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Toast.makeText(this, "岛浏览器重定向: 模块已就位, 无需界面", Toast.LENGTH_SHORT).show();
        finish();
    }
}
