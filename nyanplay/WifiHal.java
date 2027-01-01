package dev.univ.nyanplay;

import java.lang.reflect.Proxy;
import java.util.List;

// Android 9 HIDL bindings live in the HU's wifi-service.jar, outside the app class loader.
final class WifiHal {
    private static final String HAL="android.hardware.wifi.V1_0.";
    static final class Result {
        int chip,mode,ap,sta,p2p,nan;
        boolean pair,current,available,ap0;
        boolean ready(){return ap0 && current && sta<=1;}
    }

    private static Object call(Class<?> api,Object target,String name,Object... input)throws Exception {
        Class<?> callback=Class.forName(api.getName()+"$"+name+"Callback");
        Object[] result=new Object[1];
        Object listener=Proxy.newProxyInstance(callback.getClassLoader(),new Class<?>[]{callback},(proxy,method,args)->{
            if("onValues".equals(method.getName()) && number(args[0],"code")==0)result[0]=args[1];
            return null;
        });
        if(input.length==0)api.getMethod(name,callback).invoke(target,listener);
        else api.getMethod(name,int.class,callback).invoke(target,input[0],listener);
        if(result[0]==null)throw new IllegalStateException(name);
        return result[0];
    }
    private static int number(Object obj,String field)throws Exception {
        return obj.getClass().getField(field).getInt(obj);
    }
    private static List<?> list(Object obj,String field)throws Exception {
        return (List<?>)obj.getClass().getField(field).get(obj);
    }

    // A limit is a pool of slots shared by all its types. Every subset of types
    // must fit in the union of its pools, including overlapping limits (Hall).
    static boolean fits(Object combination,int... demand)throws Exception {
        List<?> limits=list(combination,"limits");
        int[] masks=new int[limits.size()],sizes=new int[limits.size()];
        for(int i=0;i<limits.size();i++){
            Object limit=limits.get(i);
            sizes[i]=number(limit,"maxIfaces");
            if(sizes[i]<0)throw new IllegalArgumentException();
            for(Object item:list(limit,"types")){
                int type=(Integer)item;
                if(type<0 || type>=4)throw new IllegalArgumentException();
                masks[i]|=1<<type;
            }
        }
        for(int subset=1;subset<16;subset++){
            int need=0;
            for(int t=0;t<4;t++)if((subset & (1<<t))!=0)need+=demand[t];
            long capacity=0;
            for(int i=0;i<masks.length;i++)if((masks[i]&subset)!=0)capacity+=sizes[i];
            if(need>capacity)return false;
        }
        return true;
    }

    static Result inspect()throws Exception {
        Class<?> wifi=Class.forName(HAL+"IWifi"),chip=Class.forName(HAL+"IWifiChip");
        Object service=wifi.getMethod("getService",boolean.class).invoke(null,false);
        if(service==null || !(Boolean)wifi.getMethod("isStarted").invoke(service))
            throw new IllegalStateException("service");
        Result chosen=null;
        for(Object id:(List<?>)call(wifi,service,"getChipIds")){
            Object device=call(wifi,service,"getChip",id);
            List<?> aps=(List<?>)call(chip,device,"getApIfaceNames");
            if(chosen!=null && !aps.contains("ap0"))continue;
            Result r=new Result();
            r.chip=(Integer)id;
            r.ap0=aps.contains("ap0");
            r.ap=aps.size();
            r.sta=((List<?>)call(chip,device,"getStaIfaceNames")).size();
            r.p2p=((List<?>)call(chip,device,"getP2pIfaceNames")).size();
            r.nan=((List<?>)call(chip,device,"getNanIfaceNames")).size();
            r.mode=(Integer)call(chip,device,"getMode");
            boolean found=false;
            for(Object mode:(List<?>)call(chip,device,"getAvailableModes")){
                boolean active=number(mode,"id")==r.mode;
                found|=active;
                for(Object combo:list(mode,"availableCombinations")){
                    if(!fits(combo,1,1,0,0))continue;
                    r.available=true;
                    if(!active)continue;
                    r.pair=true;
                    r.current|=fits(combo,Math.max(1,r.sta),Math.max(1,r.ap),r.p2p,r.nan);
                }
            }
            if(!found)throw new IllegalStateException("mode");
            chosen=r;
            if(r.ap0)break;
        }
        if(chosen==null)throw new IllegalStateException("chip");
        return chosen;
    }
}
