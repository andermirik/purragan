package dev.univ.nyanui;

import android.content.Intent;
import android.os.Parcel;
import android.os.ResultReceiver;

/** One confirmation between launcher and receiver APKs. */
public final class OpeningResult {
    private static final String KEY="dev.univ.nyanplay.OPENED";
    private static final String VISIBLE=KEY+".visible";
    private OpeningResult(){}

    public static void attach(Intent target,ResultReceiver callback) {
        // The receiver APK cannot load the launcher's local subclass.
        Parcel parcel=Parcel.obtain();
        try {
            callback.writeToParcel(parcel,0);
            parcel.setDataPosition(0);
            target.removeExtra(VISIBLE);
            target.putExtra(KEY,ResultReceiver.CREATOR.createFromParcel(parcel));
        } finally {parcel.recycle();}
    }

    public static Intent forward(Intent from,Intent to) {
        to.removeExtra(VISIBLE);
        if(from.hasExtra(KEY))to.putExtra(KEY,(ResultReceiver)from.getParcelableExtra(KEY));
        return to;
    }

    public static void leave(Intent intent){
        if(intent==null || !intent.hasExtra(KEY))return;
        Object callback=intent.getParcelableExtra(KEY);
        if(callback instanceof ResultReceiver)((ResultReceiver)callback).send(2,null);
    }

    public static void report(Intent intent,boolean visible) {
        if(intent==null || !intent.hasExtra(KEY))return;
        Object callback=intent.getParcelableExtra(KEY);
        // A first frame is provisional during IPO. Keep the exit signal until
        // the user leaves, without resending success after every focus change.
        if(visible){
            if(intent.getBooleanExtra(VISIBLE,false))return;
            intent.putExtra(VISIBLE,true);
        }else{
            intent.removeExtra(KEY);
            intent.removeExtra(VISIBLE);
        }
        if(callback instanceof ResultReceiver)((ResultReceiver)callback).send(visible?1:0,null);
    }
}
