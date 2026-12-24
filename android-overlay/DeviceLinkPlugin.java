package com.ridedeck.rt5;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.provider.Settings;

import androidx.core.content.ContextCompat;

import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

@CapacitorPlugin(
    name = "DeviceLink",
    permissions = {
        @Permission(
            alias = "bluetooth",
            strings = { Manifest.permission.BLUETOOTH_CONNECT }
        )
    }
)
public class DeviceLinkPlugin extends Plugin {

    @PluginMethod
    public void getStatus(PluginCall call) {
        Context context = getContext();
        if (context == null) {
            call.reject("Context Android tidak tersedia");
            return;
        }

        JSObject ret = new JSObject();
        ret.put("wifi", readWifiStatus(context));
        ret.put("bluetooth", readBluetoothStatus(context));
        call.resolve(ret);
    }

    @PluginMethod
    public void requestBluetoothPermission(PluginCall call) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            JSObject ret = new JSObject();
            ret.put("granted", true);
            call.resolve(ret);
            return;
        }
        if (getPermissionState("bluetooth") == PermissionState.GRANTED) {
            JSObject ret = new JSObject();
            ret.put("granted", true);
            call.resolve(ret);
            return;
        }
        requestPermissionForAlias("bluetooth", call, "bluetoothPermissionCallback");
    }

    @PermissionCallback
    private void bluetoothPermissionCallback(PluginCall call) {
        boolean granted = getPermissionState("bluetooth") == PermissionState.GRANTED;
        JSObject ret = new JSObject();
        ret.put("granted", granted);
        call.resolve(ret);
    }

    @PluginMethod
    public void openWifiSettings(PluginCall call) {
        openSettingsIntent(call, Settings.ACTION_WIFI_SETTINGS);
    }

    @PluginMethod
    public void openBluetoothSettings(PluginCall call) {
        openSettingsIntent(call, Settings.ACTION_BLUETOOTH_SETTINGS);
    }

    private void openSettingsIntent(PluginCall call, String action) {
        try {
            Context context = getContext();
            if (context == null) {
                call.reject("Context Android tidak tersedia");
                return;
            }
            Intent intent = new Intent(action);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            JSObject ret = new JSObject();
            ret.put("opened", true);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("Gagal membuka tetapan sistem: " + e.getMessage());
        }
    }

    private JSObject readWifiStatus(Context context) {
        JSObject wifi = new JSObject();
        boolean enabled = false;
        boolean connected = false;
        try {
            WifiManager wm = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                enabled = wm.isWifiEnabled();
            }
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                Network[] networks = cm.getAllNetworks();
                for (Network net : networks) {
                    NetworkCapabilities caps = cm.getNetworkCapabilities(net);
                    if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                        connected = true;
                        break;
                    }
                }
            }
        } catch (Exception e) {
            wifi.put("error", e.getMessage());
        }
        wifi.put("enabled", enabled);
        wifi.put("connected", connected);
        return wifi;
    }

    private JSObject readBluetoothStatus(Context context) {
        JSObject bt = new JSObject();
        boolean enabled = false;
        boolean connected = false;
        boolean permissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                || ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;

        try {
            BluetoothManager bm = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter adapter = (bm != null) ? bm.getAdapter() : BluetoothAdapter.getDefaultAdapter();
            if (adapter != null) {
                enabled = adapter.isEnabled();
                if (enabled && permissionGranted) {
                    int a2dp = adapter.getProfileConnectionState(BluetoothProfile.A2DP);
                    int headset = adapter.getProfileConnectionState(BluetoothProfile.HEADSET);
                    connected = (a2dp == BluetoothProfile.STATE_CONNECTED
                            || headset == BluetoothProfile.STATE_CONNECTED);
                }
            }
        } catch (SecurityException se) {
            permissionGranted = false;
            bt.put("error", "Kebenaran Bluetooth diperlukan");
        } catch (Exception e) {
            bt.put("error", e.getMessage());
        }

        bt.put("enabled", enabled);
        bt.put("connected", connected);
        bt.put("permissionGranted", permissionGranted);
        return bt;
    }
}
