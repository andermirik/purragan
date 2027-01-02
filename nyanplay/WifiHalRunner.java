package dev.univ.nyanplay;

import android.os.IBinder;
import android.os.SystemClock;
import org.json.JSONObject;

// Runs via the same system UID app_process path as NyanWifiRegion.
// No HAL writes, chip reconfiguration, SSIDs or credentials.
public final class WifiHalRunner {
    public static void main(String[] args)throws Exception {
        boolean mutation="start".equals(args[0]) || "stop".equals(args[0]);
        if(!mutation){run(args,null);return;}
        try(WifiCommandLock order=new WifiCommandLock(Long.parseLong(args[3]))){
            run(args,order);
        }catch(Exception failure){
            System.out.println("NYAN_HAL "+new JSONObject().put("error","WIFI")
                    .put("reason",failure.getClass().getSimpleName()));
        }
    }
    private static void run(String[] args,WifiCommandLock order)throws Exception {
        JSONObject out=new JSONObject();
        String phase="HAL";
        try {
            String action=args[0];
            boolean start="start".equals(action);
            if(order!=null){
                if(start && !order.canStart()){out.put("error","CANCELLED");return;}
                if(!start && !order.stopping()){
                    out.put("accepted",true).put("superseded",true);return;
                }
            }
            if(!"stop".equals(action)){
                WifiHal.Result r=WifiHal.inspect();
                out.put("chip",r.chip).put("mode",r.mode).put("ap",r.ap).put("sta",r.sta)
                    .put("p2p",r.p2p).put("nan",r.nan).put("ap0",r.ap0)
                    .put("pair",r.pair).put("available",r.available).put("current",r.current);
                if(!start || !r.ready())return;
            }
            phase="WIFI";
            Class<?> api=Class.forName("android.net.wifi.IWifiManager");
            Object binder=Class.forName("android.os.ServiceManager").getMethod("getService",String.class).invoke(null,"wifi");
            Object wifi=Class.forName("android.net.wifi.IWifiManager$Stub").getMethod("asInterface",IBinder.class).invoke(null,binder);
            if(start && ((Integer)api.getMethod("getWifiApEnabledState").invoke(wifi)!=13
                    || (Integer)api.getMethod("getWifiEnabledState").invoke(wifi)!=1)){
                out.put("error","STATE");
                return;
            }
            if(start && out.getInt("sta")==1 && !(Boolean)api.getMethod("isScanAlwaysAvailable").invoke(wifi)){
                out.put("error","OCCUPIED");return;
            }
            if(!start){
                android.net.wifi.WifiInfo info=(android.net.wifi.WifiInfo)api.getMethod("getConnectionInfo",String.class).invoke(wifi,"android");
                if(info==null || (info.getNetworkId()>=0 && info.getNetworkId()!=Integer.parseInt(args[2]))){
                    out.put("error","CHANGED");return;
                }
            }
            if(SystemClock.elapsedRealtime()>Long.parseLong(args[1])){
                out.put("error","EXPIRED");
                return;
            }
            phase="DISPATCH";
            if(start)order.starting();
            boolean accepted=(Boolean)api.getMethod("setWifiEnabled",String.class,boolean.class).invoke(wifi,"android",start);
            out.put("accepted",accepted);
        } catch(Exception | LinkageError failure){
            out.put("error",phase).put("reason",failure.getClass().getSimpleName());
        } finally {
            System.out.println("NYAN_HAL "+out);
        }
    }
}
