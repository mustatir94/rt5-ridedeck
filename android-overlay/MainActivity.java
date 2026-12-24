package com.ridedeck.rt5;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(InstalledAppsPlugin.class);
        registerPlugin(DeviceLinkPlugin.class);
        super.onCreate(savedInstanceState);
    }
}
