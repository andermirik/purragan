import android.os.IBinder;

public final class NyanWifiRegion {
    // Android owns the credentials. Changing the radio band must preserve both fields.
    private static boolean sameNetwork(Class<?> config,Object original,Object actual) throws Exception {
        for(String field:new String[]{"SSID","preSharedKey"}) {
            java.lang.reflect.Field value=config.getField(field);
            if(!java.util.Objects.equals(value.get(original),value.get(actual)))return false;
        }
        return true;
    }
    private static Object invoke(Class<?> api,Object wifi,String method) throws Exception {
        return api.getMethod(method).invoke(wifi);
    }
    private static boolean waitState(Class<?> api,Object wifi,int target) throws Exception {
        for(int i=0;i<60;i++) {
            if((Integer)invoke(api,wifi,"getWifiApEnabledState")==target) return true;
            Thread.sleep(200);
        }
        return false;
    }
    public static void main(String[] args) {
        int targetBand=args.length>0 && "0".equals(args[0])?0:1;
        Object wifi=null,original=null;
        Class<?> api=null,config=null;
        boolean stopped=false,written=false;
        String oldRegion=null;
        String failure="NYAN_WIFI_DENIED";
        try {
            Class<?> properties=Class.forName("android.os.SystemProperties");
            String build=(String)properties.getMethod("get",String.class).invoke(null,"ro.build.display.id");
            if(!"SWC.281O.000012_20240604_Car_Y".equals(build)) {
                System.out.println("NYAN_WIFI_WRONG_BUILD");
                return;
            }
            api=Class.forName("android.net.wifi.IWifiManager");
            Object binder=Class.forName("android.os.ServiceManager").getMethod("getService",String.class)
                    .invoke(null,"wifi");
            wifi=Class.forName("android.net.wifi.IWifiManager$Stub")
                    .getMethod("asInterface",IBinder.class).invoke(null,binder);
            oldRegion=(String)invoke(api,wifi,"getCountryCode");
            int state=(Integer)invoke(api,wifi,"getWifiApEnabledState");
            if(args.length>1 && "check".equals(args[1])) {
                if(state!=13) {
                    System.out.println("NYAN_WIFI_CHECK_OFF");
                    return;
                }
                Object current=invoke(api,wifi,"getWifiApConfiguration");
                int band=current==null?-2:current.getClass().getField("apBand").getInt(current);
                System.out.println(band==targetBand && (targetBand==0 || "RU".equalsIgnoreCase(oldRegion))?
                        "NYAN_WIFI_CHECK_READY":"NYAN_WIFI_CHECK_MISMATCH");
                return;
            }
            for(int i=0;i<60 && (state==10 || state==12);i++) {
                Thread.sleep(200);
                state=(Integer)invoke(api,wifi,"getWifiApEnabledState");
            }
            // FAILED is an inactive AP. The firmware can try the saved 5 GHz
            // profile before the region is available during boot.
            if(state!=11 && state!=13 && state!=14) {
                System.out.println("NYAN_WIFI_AP_ACTIVE");
                return;
            }
            failure="NYAN_WIFI_PROFILE_READ";
            original=invoke(api,wifi,"getWifiApConfiguration");
            if(original==null) throw new IllegalStateException();
            config=original.getClass();
            int band=config.getField("apBand").getInt(original);
            if(state==13 && band==targetBand && (targetBand==0 || "RU".equalsIgnoreCase(oldRegion))) {
                System.out.println(targetBand==1?"NYAN_WIFI_RU_OK_ACTIVE":"NYAN_WIFI_24_OK_ACTIVE");
                return;
            }
            // Read the full profile before disrupting the network. Keep an untouched rollback copy.
            Object wanted=config.getConstructor(config).newInstance(original);
            if(state==13) {
                failure="NYAN_WIFI_AP_ACTIVE";
                boolean ok=(Boolean)invoke(api,wifi,"stopSoftAp");
                if(!ok) throw new IllegalStateException();
                stopped=true;
                if(!waitState(api,wifi,11)) throw new IllegalStateException();
            }
            failure="NYAN_WIFI_RU_FAILED";
            if(targetBand==1 && !"RU".equalsIgnoreCase(oldRegion))
                api.getMethod("setCountryCode",String.class).invoke(wifi,"RU");
            if(targetBand==1 && !"RU".equalsIgnoreCase((String)invoke(api,wifi,"getCountryCode")))
                throw new IllegalStateException();
            if(band!=targetBand) {
                failure="NYAN_WIFI_PROFILE_WRITE";
                config.getField("apBand").setInt(wanted,targetBand);
                config.getField("apChannel").setInt(wanted,0);
                String caller=android.os.Process.myUid()==2000?"com.android.shell":"android";
                boolean accepted=(Boolean)api.getMethod("setWifiApConfiguration",config,String.class)
                        .invoke(wifi,wanted,caller);
                if(!accepted) throw new IllegalStateException();
                written=true;
            }
            failure="NYAN_WIFI_PROFILE_VERIFY";
            Object actual=written?invoke(api,wifi,"getWifiApConfiguration"):original;
            if(actual==null || config.getField("apBand").getInt(actual)!=targetBand
                    || (written && !sameNetwork(config,original,actual)))
                throw new IllegalStateException();
            int uid=android.os.Process.myUid();
            System.out.println(targetBand==0?"NYAN_WIFI_24_OK":uid==0?"NYAN_WIFI_RU_OK_ROOT":uid==1000?"NYAN_WIFI_RU_OK_SYSTEM":"NYAN_WIFI_RU_OK_SHELL");
        } catch(Exception error) {
            if((stopped || written) && wifi!=null && original!=null) {
                try {
                    if(stopped && oldRegion!=null && !oldRegion.isEmpty())
                        api.getMethod("setCountryCode",String.class).invoke(wifi,oldRegion);
                    String caller=android.os.Process.myUid()==2000?"com.android.shell":"android";
                    boolean saved=(Boolean)api.getMethod("setWifiApConfiguration",config,String.class)
                            .invoke(wifi,original,caller);
                    if(!stopped) {
                        System.out.println(saved?failure:"NYAN_WIFI_ROLLBACK_FAILED");
                        return;
                    }
                    boolean started=(Boolean)api.getMethod("startSoftAp",config).invoke(wifi,original);
                    System.out.println(saved && started && waitState(api,wifi,13)?
                            "NYAN_WIFI_ROLLBACK_OK":"NYAN_WIFI_ROLLBACK_FAILED");
                } catch(Exception restore) { System.out.println("NYAN_WIFI_ROLLBACK_FAILED"); }
            } else System.out.println(failure);
        }
    }
}
