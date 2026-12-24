package com.gathin.tvhome;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import java.lang.reflect.Method;
import java.util.List;

/**
 * Watches connected Bluetooth audio devices (headphones / soundbars) and reads live battery %.
 * Stays completely silent if permission is absent or no audio device is connected.
 */
final class BluetoothAudioHelper {

    interface Listener {
        void onBluetoothAudioChanged(boolean connected, String name, int batteryPercent);
    }

    private final Context ctx;
    private final Listener listener;
    private BluetoothAdapter adapter;
    private BluetoothProfile a2dpProxy;
    private boolean started;

    private final BluetoothProfile.ServiceListener serviceListener = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (profile == BluetoothProfile.A2DP) {
                a2dpProxy = proxy;
                refresh();
            }
        }

        @Override
        public void onServiceDisconnected(int profile) {
            if (profile == BluetoothProfile.A2DP) {
                a2dpProxy = null;
                if (listener != null) listener.onBluetoothAudioChanged(false, "", -1);
            }
        }
    };

    BluetoothAudioHelper(Context context, Listener listener) {
        this.ctx = context.getApplicationContext();
        this.listener = listener;
        BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        this.adapter = bm != null ? bm.getAdapter() : null;
    }

    void start() {
        if (started || adapter == null || !hasPermission()) return;
        started = true;
        try {
            adapter.getProfileProxy(ctx, serviceListener, BluetoothProfile.A2DP);
        } catch (RuntimeException ignored) {
            started = false;
        }
    }

    void stop() {
        if (adapter != null && a2dpProxy != null) {
            try {
                adapter.closeProfileProxy(BluetoothProfile.A2DP, a2dpProxy);
            } catch (RuntimeException ignored) {
            }
        }
        a2dpProxy = null;
        started = false;
    }

    @SuppressLint("MissingPermission")
    void refresh() {
        if (listener == null) return;
        if (adapter == null || !adapter.isEnabled() || !hasPermission()) {
            listener.onBluetoothAudioChanged(false, "", -1);
            return;
        }
        try {
            BluetoothDevice dev = null;
            if (a2dpProxy != null) {
                List<BluetoothDevice> list = a2dpProxy.getConnectedDevices();
                if (list != null && !list.isEmpty()) dev = list.get(0);
            }
            if (dev == null) {
                listener.onBluetoothAudioChanged(false, "", -1);
                return;
            }
            String name = dev.getName();
            if (name == null || name.trim().isEmpty()) name = "BT Audio";
            int batt = readBattery(dev);
            listener.onBluetoothAudioChanged(true, name.trim(), batt);
        } catch (RuntimeException ignored) {
            listener.onBluetoothAudioChanged(false, "", -1);
        }
    }

    private boolean hasPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private static int readBattery(BluetoothDevice device) {
        try {
            Method m = device.getClass().getMethod("getBatteryLevel");
            Object res = m.invoke(device);
            if (res instanceof Integer) {
                int v = (Integer) res;
                if (v >= 0 && v <= 100) return v;
            }
        } catch (Exception ignored) {
        }
        return -1;
    }
}
