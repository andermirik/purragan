package dev.univ.nyanplay;

// Pure presentation of an operation result. Saved preferences are not a live network state.
final class NetworkUi {
    static final int UNKNOWN=0,CHECKING=1,APPLYING=2,READY=3,ERROR=4;
    final String title,detail,button;
    final boolean enabled,good;

    private NetworkUi(String title,String detail,String button,boolean enabled,boolean good) {
        this.title=title;this.detail=detail;this.button=button;this.enabled=enabled;this.good=good;
    }

    static String name(int mode) {return mode==2?"Точка iPhone":mode==1?"Wi-Fi 5 ГГц":"Wi-Fi 2,4 ГГц";}

    // A previous APK can leave an error in local_wifi_result until the next boot.
    static boolean needsPassword(String last) {
        return ShellLogin.REQUIRED.equals(last) || ShellLogin.CANCELLED.equals(last)
                || AdbProbe.LOGIN_FAILED.equals(last)
                || "Нужен пароль shell. В настройках Purragan нажмите «Применить»".equals(last)
                || "Вход не подтверждён. Нажмите «Применить» для нового ввода".equals(last);
    }

    static NetworkUi view(int wanted,int saved,int checked,int phase,boolean busy,boolean ap,String last) {
        if(busy) return new NetworkUi(phase==CHECKING?"Проверяем сеть…":"Применяем режим…",
                phase==CHECKING?"Настройки сети не переключаются.":last,
                phase==CHECKING?"Проверяю…":"Применяется…",false,false);
        boolean ready=phase==READY && checked==saved && ap;
        if(wanted!=saved) return new NetworkUi("Изменения не применены",
                "Выбрано — "+name(wanted)+(ready?". Сейчас работает — "+name(saved):". Нажмите «Применить»."),
                "Применить",true,false);
        if(saved==2) return new NetworkUi("Выбрана точка iPhone",
                "Результат подключения показывается на экране CarPlay.","Открыть подключение",true,false);
        if(ready) return new NetworkUi("Точка работает",
                saved==1?"Профиль 5 ГГц · регион RU":"Профиль 2,4 ГГц","Применено",false,true);
        if(phase==ERROR && checked==saved) {
            if(needsPassword(last)) {
                String title=ShellLogin.CANCELLED.equals(last)?"Ввод пароля ADB прерван":
                        AdbProbe.LOGIN_FAILED.equals(last) || last.startsWith("Вход не подтверждён.")?
                                "Магнитола не подтвердила вход в ADB":"Нужен пароль ADB магнитолы";
                return new NetworkUi(title,"Для запуска точки нужен пароль ADB shell. Пароль сети Wi-Fi здесь не подойдёт.",
                        "Ввести пароль",true,false);
            }
            return new NetworkUi("Не удалось применить режим",last,"Повторить",true,false);
        }
        return new NetworkUi(ap?"Точка включена · параметры не проверены":"Точка не работает",
                phase==READY || checked!=saved || last==null || last.isEmpty()?"Нажмите «Применить» для подготовки сети.":last,"Применить",true,false);
    }
}
