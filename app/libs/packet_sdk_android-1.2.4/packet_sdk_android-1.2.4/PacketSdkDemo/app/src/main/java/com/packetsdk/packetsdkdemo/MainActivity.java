package com.packetsdk.packetsdkdemo;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import com.packet.sdk.PacketSdk;


public class MainActivity extends AppCompatActivity {

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        PacketSdk.setStatusListener((code, msg) -> {
            //status code and msg
        });
        //start sdk
        PacketSdk.start();
    }
}