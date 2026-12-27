package dev.univ.nyanplay;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.provider.Settings;

final class AdbReport {
    private static final String LAST="adb_port_last_attempt";

    private static int setting(Context context,String name) {
        try {
            return Settings.Global.getInt(context.getContentResolver(),name,-1);
        } catch(RuntimeException unavailable) { return -1; }
    }

    private static String boot(Context context) {
        int count=setting(context,"boot_count");
        return count<0?"номер загрузки недоступен":"загрузка "+count;
    }

    static void remember(Context context,SharedPreferences prefs,boolean restore,String result) {
        String operation=restore?"Восстановление":"Включение";
        prefs.edit().putString(LAST,operation+", "+boot(context)+"\n"+result).apply();
    }

    private static final class Property {
        String value;
        String label;

        Property(String key) {
            try {
                value=AdbStartup.read(key);
                label=value.isEmpty()?"нет данных":AdbStartup.portLabel(value);
            } catch(ReflectiveOperationException | RuntimeException error) {
                label=AdbStartup.failure(error);
            }
        }

        String authorization() {
            if(value==null) return label;
            if(AdbStartup.keyRequired(value)) return "требуется ключ";
            if(value.equals("0") || value.equalsIgnoreCase("false")) return "выключено";
            return "нет данных";
        }

        String service() {
            if(value==null) return label;
            switch(value) {
                case "running":return "запущена";
                case "stopped":return "остановлена";
                case "restarting":return "перезапускается";
                case "stopping":return "останавливается";
                default:return "нет данных";
            }
        }
    }

    private static String hint(Property service,Property active,Property saved,int enabled) {
        if("stopped".equals(service.value))
            return "Служба ADB остановлена. Проверьте включение отладки в настройках ГУ.";
        if("restarting".equals(service.value) || "stopping".equals(service.value))
            return "Служба ADB меняет состояние. Повторите проверку после загрузки.";
        if(enabled==0) return "В Android выключена отладка. Проверьте настройки ГУ.";
        if("".equals(active.value) && "".equals(saved.value))
            return "Порт не виден. Проверьте «ADB после перезагрузки» и результат записи ниже.";
        if("running".equals(service.value))
            return "Служба запущена, но TCP недоступен. Если порт только что сохранён, перезагрузите ГУ.";
        return "Точную причину Android не сообщил. Проверьте результат записи порта ниже.";
    }

    private static void permissions(Context context,StringBuilder text) {
        try {
            PackageInfo app=context.getPackageManager().getPackageInfo(
                    context.getPackageName(),PackageManager.GET_PERMISSIONS);
            text.append("\n\nPurragan ").append(app.versionName).append(" · права пакета\n");
            if(app.requestedPermissions==null) {
                text.append("Нет сведений о разрешениях");
                return;
            }
            for(String name:app.requestedPermissions) {
                String status;
                try {
                    status=context.checkSelfPermission(name)==PackageManager.PERMISSION_GRANTED?"Да":"Нет";
                } catch(RuntimeException unknown) { status="?"; }
                text.append(status).append("   ").append(name.startsWith("android.permission.")?
                        name.substring("android.permission.".length()):name).append('\n');
            }
            text.append("\nДля WRITE_SETTINGS важен специальный доступ выше. ")
                .append("Права приложения не показывают права shell или разрешение на запись порта.");
        } catch(PackageManager.NameNotFoundException | RuntimeException unknown) {
            text.append("\n\nСписок разрешений недоступен");
        }
    }

    static String collect(Context context,SharedPreferences prefs) {
        Property service=new Property("init.svc.adbd");
        Property active=new Property(AdbStartup.ACTIVE);
        Property saved=new Property(AdbStartup.PERSIST);
        Property secure=new Property(AdbStartup.SECURE);
        int port=AdbStartup.selectedPort(active.value,saved.value);
        StringBuilder text=new StringBuilder("127.0.0.1:").append(port).append(" · ").append(boot(context));
        int enabled=setting(context,Settings.Global.ADB_ENABLED);
        String result=AdbProbe.run(false,port);
        text.append("\n").append(result);
        if(AdbProbe.TCP_FAILED.equals(result)) text.append("\n").append(hint(service,active,saved,enabled));
        text.append("\n\nСлужба adbd — ").append(service.service())
            .append("\nОтладка Android — ").append(enabled==1?"вкл":enabled==0?"выкл":"нет данных")
            .append("\nАвторизация ADB — ").append(secure.authorization())
            .append("\nПорт текущего сеанса — ").append(active.label)
            .append("\nПостоянный порт — ").append(saved.label);
        if(!AdbStartup.keyRequired(secure.value))
            text.append("\nТребование ключа не подтверждено свойством. Режим авторизации задаёт прошивка.");
        text.append("\n\nПоследняя попытка изменить порт\n")
            .append(prefs.getString(LAST,"Нет записанных попыток"))
            .append("\n\nИзменение системных настроек — ");
        try { text.append(Settings.System.canWrite(context)?"разрешено":"нет доступа"); }
        catch(RuntimeException unknown) { text.append("нет данных"); }
        text.append("\nПодготовка Wi-Fi — ");
        try { text.append(LocalWifiService.last(context)); }
        catch(RuntimeException unknown) { text.append("нет данных"); }
        permissions(context,text);
        return text.toString();
    }
}
