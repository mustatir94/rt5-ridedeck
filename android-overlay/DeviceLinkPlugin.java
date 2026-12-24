package com.ridedeck.rt5;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiNetworkSpecifier;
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

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

@CapacitorPlugin(
    name = "DeviceLink",
    permissions = {
        @Permission(
            alias = "bluetooth",
            strings = { Manifest.permission.BLUETOOTH_CONNECT }
        ),
        @Permission(
            alias = "camera",
            strings = { Manifest.permission.CAMERA }
        ),
        @Permission(
            alias = "location",
            strings = {
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            }
        )
    }
)
public class DeviceLinkPlugin extends Plugin {

    private ConnectivityManager.NetworkCallback activeWifiCallback = null;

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
    public void requestCameraPermission(PluginCall call) {
        if (getPermissionState("camera") == PermissionState.GRANTED) {
            JSObject ret = new JSObject();
            ret.put("granted", true);
            call.resolve(ret);
            return;
        }
        requestPermissionForAlias("camera", call, "cameraPermissionCallback");
    }

    @PermissionCallback
    private void cameraPermissionCallback(PluginCall call) {
        boolean granted = getPermissionState("camera") == PermissionState.GRANTED;
        JSObject ret = new JSObject();
        ret.put("granted", granted);
        call.resolve(ret);
    }

    @PluginMethod
    public void connectWifi(PluginCall call) {
        final String ssid = call.getString("ssid", "").trim();
        final String password = call.getString("password", "");
        final String security = call.getString("security", "WPA").trim().toUpperCase(Locale.US);
        final boolean hidden = call.getBoolean("hidden", false);

        if (ssid.isEmpty()) {
            call.reject("SSID Wi-Fi diperlukan");
            return;
        }

        if ("WEP".equals(security)) {
            JSObject ret = new JSObject();
            ret.put("connected", false);
            ret.put("needsSettings", true);
            ret.put("message", "Rangkaian jenis WEP tidak disokong secara automatik. Sila sambung melalui Tetapan Wi-Fi.");
            call.resolve(ret);
            return;
        }

        Context context = getContext();
        if (context == null) {
            call.reject("Context Android tidak tersedia");
            return;
        }

        WifiManager wm = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm != null && !wm.isWifiEnabled()) {
            JSObject ret = new JSObject();
            ret.put("connected", false);
            ret.put("needsSettings", true);
            ret.put("message", "Wi-Fi telefon dimatikan. Hidupkan Wi-Fi dahulu, kemudian tekan Reconnect.");
            call.resolve(ret);
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                call.reject("ConnectivityManager tidak tersedia");
                return;
            }

            releaseActiveWifiCallback(context);

            try {
                WifiNetworkSpecifier.Builder specBuilder = new WifiNetworkSpecifier.Builder().setSsid(ssid);
                if ("SAE".equals(security) && !password.isEmpty()) {
                    specBuilder.setWpa3Passphrase(password);
                } else if (!"NOPASS".equals(security) && !password.isEmpty()) {
                    specBuilder.setWpa2Passphrase(password);
                }
                if (hidden) {
                    specBuilder.setIsHiddenSsid(true);
                }

                NetworkRequest request = new NetworkRequest.Builder()
                        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .setNetworkSpecifier(specBuilder.build())
                        .build();

                final AtomicBoolean settled = new AtomicBoolean(false);

                ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
                    @Override
                    public void onAvailable(Network network) {
                        if (settled.compareAndSet(false, true)) {
                            JSObject ret = new JSObject();
                            ret.put("connected", true);
                            ret.put("ssid", ssid);
                            ret.put("message", "Tersambung ke Wi-Fi " + ssid + ".");
                            call.resolve(ret);
                        }
                    }

                    @Override
                    public void onUnavailable() {
                        if (settled.compareAndSet(false, true)) {
                            releaseActiveWifiCallback(context);
                            JSObject ret = new JSObject();
                            ret.put("connected", false);
                            ret.put("ssid", ssid);
                            ret.put("needsSettings", true);
                            ret.put("message", "Gagal atau dibatalkan semasa menyambung ke " + ssid + ".");
                            call.resolve(ret);
                        }
                    }
                };

                synchronized (this) {
                    activeWifiCallback = callback;
                }

                cm.requestNetwork(request, callback, 30000);
            } catch (Exception e) {
                releaseActiveWifiCallback(context);
                JSObject ret = new JSObject();
                ret.put("connected", false);
                ret.put("needsSettings", true);
                ret.put("message", "Gagal memulakan sambungan Wi-Fi: " + e.getMessage());
                call.resolve(ret);
            }
            return;
        }

        // Sokongan asas untuk Android 9 ke bawah
        connectWifiLegacy(wm, ssid, password, security, call);
    }

    @SuppressWarnings("deprecation")
    private void connectWifiLegacy(WifiManager wm, String ssid, String password, String security, PluginCall call) {
        JSObject ret = new JSObject();
        try {
            if (wm == null) {
                ret.put("connected", false);
                ret.put("needsSettings", true);
                ret.put("message", "Perkhidmatan Wi-Fi tidak tersedia.");
                call.resolve(ret);
                return;
            }
            WifiConfiguration conf = new WifiConfiguration();
            conf.SSID = "\"" + ssid.replace("\"", "\\\"") + "\"";
            if ("NOPASS".equals(security) || password.isEmpty()) {
                conf.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
            } else {
                conf.preSharedKey = "\"" + password.replace("\"", "\\\"") + "\"";
            }
            int netId = wm.addNetwork(conf);
            if (netId == -1) {
                ret.put("connected", false);
                ret.put("needsSettings", true);
                ret.put("message", "Tidak dapat menyimpan rangkaian " + ssid + ".");
                call.resolve(ret);
                return;
            }
            boolean enabled = wm.enableNetwork(netId, true);
            ret.put("connected", enabled);
            ret.put("ssid", ssid);
            ret.put("needsSettings", !enabled);
            ret.put("message", enabled
                    ? "Permintaan sambungan dihantar ke " + ssid + "."
                    : "Gagal mengaktifkan rangkaian " + ssid + ".");
            call.resolve(ret);
        } catch (Exception e) {
            ret.put("connected", false);
            ret.put("needsSettings", true);
            ret.put("message", "Ralat Wi-Fi: " + e.getMessage());
            call.resolve(ret);
        }
    }

    @PluginMethod
    public void disconnectWifi(PluginCall call) {
        boolean released = releaseActiveWifiCallback(getContext());
        JSObject ret = new JSObject();
        ret.put("disconnected", true);
        ret.put("nativeReleased", released);
        call.resolve(ret);
    }

    @PluginMethod
    public void connectBluetooth(PluginCall call) {
        String rawAddress = call.getString("address", "").trim().toUpperCase(Locale.US);
        String name = call.getString("name", "").trim();

        Context context = getContext();
        if (context == null) {
            call.reject("Context Android tidak tersedia");
            return;
        }

        boolean permissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                || ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;

        if (!permissionGranted) {
            JSObject ret = new JSObject();
            ret.put("initiated", false);
            ret.put("permissionRequired", true);
            ret.put("message", "Kebenaran Bluetooth diperlukan sebelum pairing.");
            call.resolve(ret);
            return;
        }

        BluetoothManager bm = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = (bm != null) ? bm.getAdapter() : BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            JSObject ret = new JSObject();
            ret.put("initiated", false);
            ret.put("needsSettings", true);
            ret.put("message", "Peranti ini tidak menyokong Bluetooth.");
            call.resolve(ret);
            return;
        }

        if (!adapter.isEnabled()) {
            JSObject ret = new JSObject();
            ret.put("initiated", false);
            ret.put("needsSettings", true);
            ret.put("message", "Bluetooth telefon dimatikan. Hidupkan Bluetooth dahulu, kemudian tekan Reconnect.");
            call.resolve(ret);
            return;
        }

        if (rawAddress.isEmpty() || !BluetoothAdapter.checkBluetoothAddress(rawAddress)) {
            JSObject ret = new JSObject();
            ret.put("initiated", false);
            ret.put("needsSettings", true);
            ret.put("message", name.isEmpty()
                    ? "QR Bluetooth tidak mengandungi alamat MAC yang sah. Sila pair melalui Tetapan Bluetooth."
                    : "QR hanya mengandungi nama (" + name + ") tanpa alamat MAC. Sila pilih dalam Tetapan Bluetooth.");
            call.resolve(ret);
            return;
        }

        try {
            BluetoothDevice device = adapter.getRemoteDevice(rawAddress);
            String resolvedName = name;
            try {
                String deviceName = device.getName();
                if (deviceName != null && !deviceName.isEmpty()) {
                    resolvedName = deviceName;
                }
            } catch (SecurityException ignored) {}

            int bondState = device.getBondState();
            JSObject ret = new JSObject();
            ret.put("address", rawAddress);
            ret.put("name", resolvedName);

            if (bondState == BluetoothDevice.BOND_BONDED) {
                ret.put("initiated", true);
                ret.put("state", "bonded");
                ret.put("message", "Peranti " + (resolvedName.isEmpty() ? rawAddress : resolvedName) + " sudah di-pair.");
                call.resolve(ret);
                return;
            }
            if (bondState == BluetoothDevice.BOND_BONDING) {
                ret.put("initiated", true);
                ret.put("state", "bonding");
                ret.put("message", "Proses pairing sedang berjalan untuk " + rawAddress + ".");
                call.resolve(ret);
                return;
            }

            boolean started = device.createBond();
            ret.put("initiated", started);
            ret.put("state", started ? "bonding" : "failed");
            ret.put("needsSettings", !started);
            ret.put("message", started
                    ? "Sahkan popup pairing Bluetooth untuk " + (resolvedName.isEmpty() ? rawAddress : resolvedName) + "."
                    : "Tidak dapat memulakan pairing secara automatik. Gunakan Tetapan Bluetooth.");
            call.resolve(ret);
        } catch (SecurityException se) {
            JSObject ret = new JSObject();
            ret.put("initiated", false);
            ret.put("permissionRequired", true);
            ret.put("needsSettings", true);
            ret.put("message", "Kebenaran Bluetooth ditolak oleh sistem.");
            call.resolve(ret);
        } catch (Exception e) {
            JSObject ret = new JSObject();
            ret.put("initiated", false);
            ret.put("needsSettings", true);
            ret.put("message", "Ralat pairing Bluetooth: " + e.getMessage());
            call.resolve(ret);
        }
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

    private synchronized boolean releaseActiveWifiCallback(Context context) {
        if (activeWifiCallback == null) return false;
        boolean released = false;
        if (context != null) {
            try {
                ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) {
                    cm.unregisterNetworkCallback(activeWifiCallback);
                    released = true;
                }
            } catch (Exception ignored) {}
        }
        activeWifiCallback = null;
        return released;
    }

    @Override
    protected void handleOnDestroy() {
        releaseActiveWifiCallback(getContext());
        super.handleOnDestroy();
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
