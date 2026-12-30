// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.util.Log;

// Only the car AP owns the name. Never use a joined network (e.g. the iPhone).
final class CarName {
    enum State { SEPARATE, MATCH, OFF, FAILED }
    private static final CarNetwork car=CarNetwork.CAR;

    static boolean link(Context context,String shown,boolean enabled) {
        synchronized(car) {
            if(enabled && !shown.equals(car.savedName(context)))return false;
            return car.link(context,enabled);
        }
    }

    // Worker only. Serialize with profile saves, unlink and forget. A null
    // fallback means that only an explicitly linked name may be applied.
    static State apply(Context context,String fallback) {
        synchronized(car) {
            String name=fallback;
            if(car.linked(context)) {
                name=car.savedName(context);
                if(name==null || name.isEmpty())return State.FAILED;
            }
            if(name==null)return State.SEPARATE;
            try {
                BluetoothManager manager=context.getSystemService(BluetoothManager.class);
                BluetoothAdapter bt=manager==null?null:manager.getAdapter();
                if(bt==null)return State.FAILED;
                if(!bt.isEnabled())return State.OFF;
                if(name.equals(bt.getName()))return State.MATCH;
                if(bt.setName(name)) {
                    // Android may accept a change before the adapter reports it.
                    for(int i=0;i<5;i++) {
                        if(name.equals(bt.getName()))return State.MATCH;
                        Thread.sleep(100);
                    }
                    if(name.equals(bt.getName()))return State.MATCH;
                }
                Log.w("PURRAGAN","Bluetooth name not confirmed");
            } catch(InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch(RuntimeException denied) {
                Log.w("PURRAGAN","Bluetooth name unavailable "+denied.getClass().getSimpleName());
            }
            return State.FAILED;
        }
    }
}
