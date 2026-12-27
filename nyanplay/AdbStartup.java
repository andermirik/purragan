package dev.univ.nyanplay;

import android.content.SharedPreferences;

final class AdbStartup {
    static final int DEFAULT_PORT=5555;
    static final String ACTIVE="service.adb.tcp.port";
    static final String SECURE="ro.adb.secure";
    static final String PERSIST="persist.adb.tcp.port";
    private static final String PREVIOUS="previous_adb_port";
    private static final String PORT=String.valueOf(DEFAULT_PORT);

    static String read(String name) throws ReflectiveOperationException {
        return (String)Class.forName("android.os.SystemProperties")
                .getMethod("get",String.class).invoke(null,name);
    }

    private static boolean unset(String value) {
        return value.isEmpty() || value.equals("-1") || value.equals("0");
    }

    private static int port(String value) {
        try {
            int p=Integer.parseInt(value);
            if(p>0 && p<=65535) return p;
        } catch(NumberFormatException ignored) {}
        return -1;
    }

    static boolean keyRequired(String secure) {
        return "1".equals(secure) || "true".equalsIgnoreCase(secure);
    }

    static int selectedPort(String active,String saved) {
        if(active==null || (active.isEmpty() && saved==null)) return DEFAULT_PORT;
        int selected=port(active.isEmpty()?saved:active);
        return selected>0?selected:DEFAULT_PORT;
    }

    static int currentPort() {
        try {
            String active=read(ACTIVE);
            return selectedPort(active,active.isEmpty()?read(PERSIST):"");
        } catch(ReflectiveOperationException | RuntimeException unavailable) { return DEFAULT_PORT; }
    }

    final String saved;
    final boolean managed;
    final String problem;

    AdbStartup(SharedPreferences prefs) {
        String value=null, error=null;
        boolean ours=false;
        try {
            value=read(PERSIST);
            ours=PORT.equals(value) && prefs.contains(PREVIOUS);
            if(!ours) {
                if(!unset(value))
                    error="Постоянный порт уже настроен вне Purragan. Проверьте ключ после перезагрузки.";
            }
        } catch(ReflectiveOperationException | RuntimeException denied) {
            error="Чтение настроек ADB — "+failure(denied);
        }
        saved=value;
        managed=ours;
        problem=error;
    }

    static String failure(Throwable error) {
        if(error instanceof java.lang.reflect.InvocationTargetException && error.getCause()!=null)
            error=error.getCause();
        if(error instanceof SecurityException || error instanceof IllegalAccessException)
            return "Android запретил доступ ("+error.getClass().getSimpleName()+")";
        if(error instanceof NoSuchMethodException || error instanceof ClassNotFoundException)
            return "системный API недоступен ("+error.getClass().getSimpleName()+")";
        return "ошибка системного API ("+error.getClass().getSimpleName()+")";
    }

    String label() {
        return portLabel(saved);
    }

    static String portLabel(String saved) {
        if(saved==null) return "Недоступно";
        if(unset(saved)) return "Не задан";
        return port(saved)>0?"Порт "+port(saved):"Не распознан";
    }

    String change(SharedPreferences prefs) {
        AdbStartup now=new AdbStartup(prefs);
        if(now.problem!=null) return now.problem;
        if(now.managed!=managed || !now.saved.equals(saved))
            return "Настройки ADB изменились. Откройте их заново.";
        String target=managed?prefs.getString(PREVIOUS,null):PORT;
        if(target==null || (managed && !unset(target)))
            return "Не удалось определить прежнюю настройку.";
        if(!managed && !prefs.edit().putString(PREVIOUS,saved).commit())
            return "Не удалось сохранить прежнюю настройку. Порт не изменён.";
        String writeError=null;
        try {
            Class.forName("android.os.SystemProperties").getMethod("set",String.class,String.class)
                    .invoke(null,PERSIST,target);
        } catch(ReflectiveOperationException | RuntimeException denied) {
            writeError=failure(denied);
        }
        try {
            String actual=read(PERSIST);
            if(!PORT.equals(actual)) prefs.edit().remove(PREVIOUS).apply();
            if(!target.equals(actual)) return "ГУ не приняло изменение порта ADB. "+
                    (writeError==null?"Повторное чтение вернуло другое значение.":writeError+".");
        } catch(ReflectiveOperationException | RuntimeException denied) {
            return (writeError==null?"":"Запись — "+writeError+". ")+"Повторное чтение — "+failure(denied);
        }
        return managed?"Прежняя настройка восстановлена. Перезагрузите ГУ и проверьте доступность порта.":
            "Порт "+PORT+" сохранён. Полностью перезагрузите ГУ и подтвердите ключ в диагностике ADB.";
    }
}
