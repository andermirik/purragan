package dev.univ.nyanui;

import android.content.Intent;
import android.os.Parcel;
import android.os.ResultReceiver;

/** One confirmation between launcher and receiver APKs. */
public final class OpeningResult {
    private static final String KEY="dev.univ.nyanplay.OPENED";
    private OpeningResult(){}

    public static void attach(Intent target,ResultReceiver callback) {
        // The receiver APK cannot load the launcher's local subclass.
        Parcel parcel=Parcel.obtain();
        try {
            callback.writeToParcel(parcel,0);
            parcel.setDataPosition(0);
            target.putExtra(KEY,ResultReceiver.CREATOR.createFromParcel(parcel));
        } finally {parcel.recycle();}
    }

    public static Intent forward(Intent from,Intent to) {
        if(from.hasExtra(KEY))to.putExtra(KEY,(ResultReceiver)from.getParcelableExtra(KEY));
        return to;
    }

    public static void report(Intent intent,boolean visible) {
        if(intent==null || !intent.hasExtra(KEY))return;
        Object callback=intent.getParcelableExtra(KEY);
        intent.removeExtra(KEY);
        if(callback instanceof ResultReceiver)((ResultReceiver)callback).send(visible?1:0,null);
    }
}
