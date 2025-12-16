package com.streamplayer

import android.app.Application
import com.packet.sdk.PacketSdk   // from the AAR

class StreamPlayerApp : Application() {

    override fun onCreate() {
        super.onCreate()

        // Replace with the App Key / ID you got from PacketSDK dashboard
        PacketSdk.initialize(this, "4ArDqHC5uAbTeIxc")
        PacketSdk.setEnableLogging(true)  // optional but useful while testing
    }
}
