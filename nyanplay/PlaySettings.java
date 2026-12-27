package dev.univ.nyanplay;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.*;
import android.widget.*;
import dev.univ.nyanui.NyanDialog;
import dev.univ.nyanui.NyanHome;
import static dev.univ.nyanui.NyanHome.*;

public final class PlaySettings extends Activity {
    static final String PREFERENCES="nyanplay";
    static final String WIFI_AUDIO="carplay", BLUETOOTH_AUDIO="bluetooth", HYBRID="hybrid";
    private static final int PANEL=0xff192938, INK=0xff06252a, GOLD=0xffffc476;
    private static final int INTERNET=6, VEHICLE=7;
    private static final String[] TABS={"Сеть CarPlay","Звук и запуск","Экран CarPlay","Диагностика","Микрофон","Обновления","Wi-Fi iPhone","Автомобиль"};
    private static final String[] ICONS={"purr_network","purr_sound","purr_display","purr_diagnostics",
            "purr_mic","purr_updates","purr_wifi","purr_car"};
    private final LinearLayout[] tabTiles=new LinearLayout[TABS.length];
    private TextView raceStatus,isgStatus;
    private final TextView[] tabs=new TextView[TABS.length];
    private NyanHome screen;
    private int fullscreenFlags;
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if(focused && fullscreenFlags!=0)getWindow().getDecorView().setSystemUiVisibility(fullscreenFlags);
    }
    private LinearLayout list,phoneOptions,modeControls;
    private TextView internetConnect,internetReturn,internetHint;
    private boolean installingInternet;
    private UpdatePanel releases;
    private final LinearLayout[] pages=new LinearLayout[TABS.length];
    private LinearLayout failureBanner;
    private FrameLayout content;
    private TextView applyButton,connectionTitle,connectionDetail,networkWarning,wifiStatus,displaySave,displayHint,autoplayStatus;
    private SharedPreferences prefs;
    private int page,pendingMode,dock,fps;
    private boolean settingsActive,hadPassword,saving,ap,observed;
    private HandlerThread worker;
    private Handler background;
    private int generation;
    private boolean checkNeeded,backAfterSave;

    private static boolean flag(Context c,String key,boolean fallback) {
        return c.getSharedPreferences(PREFERENCES,MODE_PRIVATE).getBoolean(key,fallback);
    }
    static String audioRoute(Context c) { return flag(c,"wifi_audio",false)?WIFI_AUDIO:flag(c,"carplay_voice",true)?HYBRID:BLUETOOTH_AUDIO; }
    static boolean phoneHotspotTest(Context c) { return flag(c,"iphone_hotspot_test",false); }
    static boolean boot(Context c) { return flag(c,"boot",true); }
    static boolean localWifi(Context c) { return flag(c,"local_wifi",true); }
    static boolean join(Context c) { return flag(c,"auto_wifi",true); }
    private int selectedMode() {return phoneHotspotTest(this)?2:localWifi(this)?1:0;}

    static Intent receiverOptions(Context c,Intent intent) {
        SharedPreferences p=c.getSharedPreferences(PREFERENCES,MODE_PRIVATE);
        return intent.putExtra("audio_route",audioRoute(c)).putExtra("auto_wifi",join(c))
                .putExtra("bt_on_open",p.getBoolean("bt_on_open",false))
                .putExtra("dock",p.getInt("dock",0)).putExtra("fps",p.getInt("fps",0));
    }

    private int px(int n) {return screen.px(n);}
    private LinearLayout box(boolean column) {
        LinearLayout v=new LinearLayout(this);
        v.setOrientation(column?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    private GradientDrawable tile(int color,int radius) {
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(px(radius));
        return bg;
    }
    private void add(LinearLayout parent,View child,int height,int gap) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,height<0?-2:px(height));
        lp.topMargin=px(gap);
        parent.addView(child,lp);
    }
    private TextView text(String value,int size,int color) {
        TextView v=screen.label(value,size,color);
        v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        return v;
    }
    private View category(int index) {
        LinearLayout tile=tabTiles[index]=box(true);
        tile.setGravity(Gravity.CENTER);
        tile.setFocusable(true);
        tile.setContentDescription(TABS[index]);
        int width=px(116),height=px(78);
        tile.addView(screen.artwork(ICONS[index],width,height),width,height);
        TextView title=tabs[index]=screen.label(TABS[index],21,WHITE);
        title.setSingleLine();
        tile.addView(title,-1,px(32));
        tile.setOnClickListener(v->{
            if(page==index)return;
            if(page==MIC)leaveMic();
            page=index;
            render();
            if(index==MIC && !bluetoothPanel)showMicPanel(true);
        });
        return tile;
    }

    private void navigation(LinearLayout root) {
        LinearLayout rail=box(true);
        rail.setBackgroundColor(0x70060f18);
        rail.setPadding(px(16),px(12),px(16),px(14));
        root.addView(rail,new LinearLayout.LayoutParams(px(414),-1));
        LinearLayout top=box(false);
        top.addView(CarMenu.backButton(screen,this::onBackPressed),px(160),px(58));
        TextView title=CarMenu.heading(screen,"Purragan");
        title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(29));
        title.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        title.setPadding(0,0,px(12),0);
        top.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        add(rail,top,64,0);
        // Keep stable page IDs for restored state, update links and iPhone Wi-Fi.
        int[] order={0,INTERNET,1,MIC,2,VEHICLE,5,3};
        for(int i=0;i<order.length;i+=2) {
            LinearLayout pair=box(false);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,0,1);
            lp.topMargin=px(8);
            rail.addView(pair,lp);
            pair.addView(category(order[i]),new LinearLayout.LayoutParams(0,-1,1));
            pair.addView(new Space(this),px(8),0);
            pair.addView(category(order[i+1]),new LinearLayout.LayoutParams(0,-1,1));
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs=getSharedPreferences(PREFERENCES,MODE_PRIVATE);
        pendingMode=selectedMode();
        if(getIntent().getBooleanExtra("updates",false))page=5;
        if(getIntent().getBooleanExtra(INTERNET_ONLY,false))page=INTERNET;
        dock=prefs.getInt("dock",0);
        fps=prefs.getInt("fps",0);
        if(state!=null) {
            pendingMode=state.getInt("mode",pendingMode);
            dock=state.getInt("dock",dock);
            fps=state.getInt("fps",fps);
            page=state.getInt("page");
        }
        worker=new HandlerThread("nyan-network-state");
        worker.start();
        background=new Handler(worker.getLooper());
        screen=new NyanHome(this,true);
        fullscreenFlags=getWindow().getDecorView().getSystemUiVisibility();
        LinearLayout root=box(false);
        screen.addView(root,new FrameLayout.LayoutParams(-1,-1));
        CarMenu.backdrop(screen);
        navigation(root);
        content=new FrameLayout(this);
        root.addView(content,new LinearLayout.LayoutParams(0,-1,1));
        setContentView(screen);
        render();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("mode",pendingMode);
        state.putInt("dock",dock);
        state.putInt("fps",fps);
        state.putInt("page",page);
    }

    private void render() {
        for(int i=0;i<tabs.length;i++) {
            LinearLayout tile=tabTiles[i];
            boolean active=i==page;
            if(tile.getBackground()!=null && tile.isSelected()==active)continue;
            tile.setSelected(active);
            tabs[i].setTextColor(active?MINT:WHITE);
            tile.setBackground(active?CarMenu.panel(screen,0xff215155,0xff16313e,0xb069efd5,23)
                    :CarMenu.panel(screen,0xff172835,0xff111e2a,0x12ffffff,23));
        }
        for(int i=0;i<pages.length;i++) {
            if(pages[i]!=null) ((View)pages[i].getParent()).setVisibility(i==page?View.VISIBLE:View.GONE);
        }
        list=pages[page];
        if(list!=null) {
            if(page==5)releases.resume();
            if(page==VEHICLE){putText(raceStatus,SuperRaceService.label());putText(isgStatus,IsgMemory.label());}
            if(page==INTERNET)refreshInternet();
            if(page==MIC)enterMic();
            if(page==0) { startCheck(); updateNetworkUi(); }
            return;
        }
        list=pages[page]=box(true);
        list.setGravity(Gravity.TOP);
        list.setPadding(px(38),px(24),px(38),px(36));
        ScrollView scroll=new ScrollView(this);
        scroll.addView(list);
        content.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        if(page!=5)add(list,heading(TABS[page]),56,0);
        switch(page) {
            case 0: network(); break;
            case 1: sound(); break;
            case 2: display(); break;
            case 3: diagnostics(); break;
            case MIC: microphone(); break;
            case 5: updates(); break;
            case INTERNET: internet(); break;
            case VEHICLE: vehicle(); break;
        }
    }

    private TextView heading(String value) {
        TextView title=CarMenu.heading(screen,value);
        title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        return title;
    }

    void section(String title) {
        TextView name=text(title,25,WHITE);
        name.setTypeface(android.graphics.Typeface.create("sans-serif",android.graphics.Typeface.BOLD));
        add(list,name,38,24);
    }

    TextView note(String value) {
        TextView v=text(value,21,DIM);
        add(list,v,-1,12);
        return v;
    }
    TextView row(String name,String value,Runnable tap) {
        LinearLayout row=box(false);
        row.setBackground(CarMenu.panel(screen,0xff1a2c3b,0xff152433,0x11ffffff,19));
        row.setPadding(px(24),0,px(24),0);
        row.addView(text(name,24,WHITE),new LinearLayout.LayoutParams(0,-1,1));
        TextView tail=text(value,23,MINT);
        row.addView(tail);
        row.setFocusable(true);
        row.setOnClickListener(v->tap.run());
        add(list,row,74,12);
        return tail;
    }
    private void toggle(String title,String key,boolean fallback) {
        boolean current=prefs.getBoolean(key,fallback);
        LinearLayout row=box(false);
        row.setPadding(px(24),0,px(24),0);
        row.setBackground(CarMenu.panel(screen,0xff1a2c3b,0xff152433,0x11ffffff,19));
        row.addView(text(title,24,WHITE),new LinearLayout.LayoutParams(0,-1,1));
        Switch control=new Switch(this);
        control.setChecked(current);
        control.setFocusable(false);
        control.setClickable(false);
        control.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        control.setSwitchMinWidth(px(72));
        int[][] states={{android.R.attr.state_checked},{}};
        control.setThumbTintList(new ColorStateList(states,new int[]{MINT,DIM}));
        control.setTrackTintList(new ColorStateList(states,new int[]{0x8069efd5,0x405e798c}));
        row.addView(control);
        row.setFocusable(true);
        row.setContentDescription(title+(current?", включено":", выключено"));
        row.setOnClickListener(v->{
            control.toggle();
            prefs.edit().putBoolean(key,control.isChecked()).apply();
            if("boot".equals(key)) LocalWifiService.watch(this);
            if(SuperRaceService.KEY.equals(key) || "super_race_sound".equals(key) || "bt_on_open".equals(key)) SuperRaceService.sync(this);
            if(HfpGainService.KEY.equals(key)) {
                HfpGainService.sync(this);
                gainNote.setText(HfpGainService.label(this));
            }
            row.setContentDescription(title+(control.isChecked()?", включено":", выключено"));
        });
        add(list,row,80,10);
    }

    interface Choice {void pick(int index);}

    LinearLayout segments(String[] options,int selected,Choice change) {
        return options(options,selected,change,false);
    }

    private void slider(String[] options,int selected,Choice change) {
        options(options,selected,change,true);
    }

    private LinearLayout options(String[] options,int selected,Choice change,boolean draggable) {
        LinearLayout track=box(false);
        track.setBackground(tile(PANEL,21));
        track.setPadding(px(6),px(6),px(6),px(6));
        TextView[] items=new TextView[options.length];
        Choice choose=index->{
            if(items[index].isSelected())return;
            highlight(items,index);
            change.pick(index);
        };
        for(int i=0;i<items.length;i++) {
            final int index=i;
            TextView item=items[i]=screen.label(options[i],24,WHITE);
            item.setFocusable(true);
            item.setOnClickListener(v->choose.pick(index));
            if(draggable)item.setOnTouchListener((v,e)->{
                if(e.getActionMasked()==MotionEvent.ACTION_MOVE) {
                    int x=(int)e.getX()+v.getLeft()-track.getPaddingLeft();
                    choose.pick(Math.max(0,Math.min(items.length-1,x/Math.max(1,v.getWidth()))));
                }
                return false;
            });
            track.addView(item,new LinearLayout.LayoutParams(0,-1,1));
        }
        highlight(items,selected);
        add(list,track,86,14);
        return track;
    }
    private void highlight(TextView[] items,int selected) {
        for(int i=0;i<items.length;i++) {
            items[i].setSelected(i==selected);
            items[i].setTextColor(i==selected?INK:WHITE);
            items[i].setBackground(i==selected?tile(MINT,16):null);
        }
    }

    private void startCheck() {
        if(!settingsActive || !checkNeeded)return;
        checkNeeded=false;
        background.post(()->LocalWifiService.check(getApplicationContext()));
    }

    private void network() {
        startCheck();
        String failure=getIntent().getStringExtra("connection_failure");
        if(failure!=null) {
            failureBanner=box(true);
            failureBanner.setBackground(tile(0xff382d23,18));
            failureBanner.setPadding(px(22),px(12),px(22),px(12));
            String reason="receiver".equals(failure)?"Приёмник недоступен. Проверьте установку приёмника в Purragan.":
                    "permission".equals(failure)?"Для запуска точки разрешите изменение системных настроек.":
                    "bluetooth".equals(failure)?"Bluetooth недоступен. Проверьте разрешения приёмника.":
                    "video".equals(failure)?"CarPlay отключился до появления изображения. Повторите подключение.":
                    "phone".equals(failure)?"Не удалось подключиться к точке iPhone. Проверьте сеть и пароль.":
                    "Не удалось запустить точку ГУ.";
            add(failureBanner,text(reason,21,GOLD),-1,0);
            if("permission".equals(failure)) {
                TextView allow=screen.button("Дать разрешение",false,()->open(new Intent(
                        android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS,android.net.Uri.parse("package:"+getPackageName()))));
                add(failureBanner,allow,64,10);
            }
            if("network".equals(failure)) {
                TextView retry=screen.button("Варианты запуска",false,()->open(new Intent(this,MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("show_options",true)));
                add(failureBanner,retry,64,10);
            }
            add(list,failureBanner,-1,12);
        }
        LinearLayout status=box(false);
        status.setBackground(tile(0xff102d35,22));
        status.setPadding(px(26),px(18),px(26),px(18));
        View signal=new View(this);
        signal.setBackground(tile(MINT,3));
        LinearLayout.LayoutParams bar=new LinearLayout.LayoutParams(px(5),px(54));
        bar.rightMargin=px(20);
        status.addView(signal,bar);
        LinearLayout body=box(true);
        connectionTitle=text("",27,WHITE);
        connectionDetail=text("",21,DIM);
        add(body,connectionTitle,-1,0);
        add(body,connectionDetail,-1,4);
        status.addView(body,new LinearLayout.LayoutParams(0,-2,1));
        add(list,status,-1,18);
        section("Источник Wi-Fi");
        LinearLayout connectionList=list;
        modeControls=box(true);
        list=modeControls;
        slider(new String[]{"ГУ  ·  2,4 ГГц","ГУ  ·  5 ГГц","Точка iPhone"},pendingMode,i->{
            pendingMode=i;
            updateNetworkUi();
        });
        phoneOptions=box(true);
        LinearLayout parent=list;
        list=phoneOptions;
        row("Сеть iPhone и пароль","Выбрать  ›",()->open(new Intent().setClassName(
                "dev.fio.livi","dev.fio.livi.PhoneJoin").putExtra("edit_profile",true)));
        toggle("Подключаться автоматически","auto_wifi",true);
        list=parent;
        add(list,phoneOptions,-1,0);
        networkWarning=note("");
        applyButton=screen.button("Применить",true,this::applyMode);
        add(list,applyButton,76,18);
        list=connectionList;
        add(list,modeControls,-1,0);
        updateNetworkUi();
    }

    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        if(intent.getBooleanExtra("updates",false)||intent.getBooleanExtra(INTERNET_ONLY,false)){
            if(page==MIC)leaveMic();
            page=intent.getBooleanExtra(INTERNET_ONLY,false)?INTERNET:5;
            render();
        }
    }

    boolean updatesVisible(){return page==5 && settingsActive;}

    private void updates(){
        LinearLayout header=box(false);
        header.addView(heading("Обновления"),new LinearLayout.LayoutParams(0,-1,1));
        TextView sync=screen.button("Обновить список",false,()->releases.refresh());
        header.addView(sync,-2,px(64));
        add(list,header,68,0);
        LinearLayout catalog=box(true);
        add(list,catalog,-1,8);
        releases=new UpdatePanel(this,screen,catalog,sync);

        releases.attachHistory(list);
        if(settingsActive)releases.resume();
        add(list,screen.button("Wi-Fi iPhone",false,()->tabTiles[INTERNET].performClick()),68,22);
    }

    private void internet(){
        internetHint=note("");
        internetConnect=screen.button("Подключиться к iPhone",true,this::connectInternet);
        add(list,internetConnect,76,24);
        internetReturn=screen.button("Вернуться в CarPlay",false,()->InternetSession.request(this,false,true));
        add(list,internetReturn,72,12);
        section("Если iPhone не виден");
        note("Откройте на iPhone «Настройки → Режим модема», включите «Разрешать другим» и оставьте экран открытым до подключения.");
        note("Если сеть не появилась, попробуйте «Максимальную совместимость». При смене диапазона другие устройства могут потерять связь.");
        refreshInternet();
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(releases!=null && request==UpdatePanel.INSTALL)releases.result(result);
    }

    private void refreshInternet(){
        boolean held=InternetSession.active(this),busy=saving || LocalWifiService.isBusy() || (releases!=null && releases.installing);
        internetReturn.setVisibility(held?View.VISIBLE:View.GONE);
        internetReturn.setEnabled(!busy && !installingInternet);
        internetConnect.setEnabled(!busy && !installingInternet);
        internetConnect.setAlpha(internetConnect.isEnabled()?1f:.6f);
        putText(internetConnect,installingInternet?"Подготавливаем…":LocalWifiService.internetSwitching()?"Переключаем Wi-Fi…":held?"Переподключиться":"Подключиться к iPhone");
        putText(internetHint,held && InternetSession.ready(this)?"CarPlay приостановлен. Можно подключиться к сохранённой точке или выбрать другую сеть.":held?InternetSession.status(this):"ГУ временно отключит CarPlay и подключится к сохранённой сети. При первом подключении выберите точку и введите пароль.");

    }

    private void connectInternet() {
        if(installingInternet || LocalWifiService.isBusy() || saving || (releases!=null && releases.installing))return;
        installingInternet=true;
        refreshInternet();
        ReceiverInstaller.ensure(this,error->{
            installingInternet=false;
            if(!settingsActive || page!=INTERNET || isFinishing() || isDestroyed())return;
            if(error!=null)Toast.makeText(this,error,Toast.LENGTH_LONG).show();
            else if(InternetSession.ready(this) && !MainActivity.hotspot())InternetSession.open(this);
            else InternetSession.request(this,true,true);
            if(settingsActive && page==INTERNET)refreshInternet();
        });
    }

    private void applyMode() {
        if(saving || LocalWifiService.isBusy() || InternetSession.active(this) || !observed)return;
        if(failureBanner!=null)failureBanner.setVisibility(View.GONE);
        int target=pendingMode;
        if(target==selectedMode() && target==2) {
            open(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
            return;
        }
        saving=true;
        updateNetworkUi();
        background.post(()->{
            boolean saved=target==selectedMode() || prefs.edit().putBoolean("iphone_hotspot_test",target==2)
                    .putBoolean("local_wifi",target==1).commit();
            runOnUiThread(()->{
                saving=false;
                if(!saved) Toast.makeText(this,"Не удалось сохранить режим",Toast.LENGTH_LONG).show();
                else if(target!=2) LocalWifiService.prepare(getApplicationContext(),target);
                else if(settingsActive) open(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
                if(settingsActive && page==0) updateNetworkUi();
                if(backAfterSave) {
                    backAfterSave=false;
                    if(saved && settingsActive && target!=2)onBackPressed();
                }
            });
        });
    }

    private static void putText(TextView view,String value) {
        if(!value.contentEquals(view.getText()))view.setText(value);
    }

    private static void setControlsEnabled(View view,boolean enabled) {
        view.setEnabled(enabled);
        if(view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group=(android.view.ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)setControlsEnabled(group.getChildAt(i),enabled);
        }
    }

    private void updateNetworkUi() {
        boolean held=InternetSession.active(this);
        boolean busy=saving || LocalWifiService.isBusy() || (releases!=null && releases.installing);
        modeControls.setAlpha(held?.45f:1f);
        setControlsEnabled(modeControls,!held);
        if(held) {
            putText(connectionTitle,"CarPlay приостановлен");
            connectionTitle.setTextColor(WHITE);
            putText(connectionDetail,"Интернет через точку iPhone · обычный режим сохранён");
            putText(applyButton,"Сначала вернитесь в CarPlay");
            applyButton.setEnabled(false);
            phoneOptions.setVisibility(View.GONE);
            putText(networkWarning,"Вернуться в CarPlay можно в разделе «Wi-Fi iPhone».");
            return;
        }
        int saved=selectedMode();
        NetworkUi state=NetworkUi.view(pendingMode,saved,LocalWifiService.checkedBand(this),
                LocalWifiService.phase(this),busy,ap,LocalWifiService.last(this));
        phoneOptions.setVisibility(pendingMode==2?View.VISIBLE:View.GONE);
        boolean waiting=!observed && !busy;
        boolean enabled=!waiting && state.enabled;
        putText(applyButton,waiting?"Проверяем…":state.button);
        if(applyButton.isEnabled()!=enabled) {
            applyButton.setEnabled(enabled);
            applyButton.setAlpha(enabled?1f:.6f);
        }
        putText(connectionTitle,waiting?"Проверяем сеть…":state.title);
        int color=waiting || busy?WHITE:state.good?MINT:state.enabled && pendingMode!=saved?GOLD:WHITE;
        if(connectionTitle.getCurrentTextColor()!=color) connectionTitle.setTextColor(color);
        putText(connectionDetail,waiting?"Сохранено · "+NetworkUi.name(saved):state.detail);
        boolean warn=enabled && ap && (pendingMode!=saved || saved!=2);
        String hint=warn?"При переключении устройства временно потеряют связь.":
                pendingMode==2?"ГУ подключится к сети iPhone.":
                pendingMode==1?"Для 5 ГГц используется регион RU. Точка iPhone не нужна.":
                "Для устройств с поддержкой 2,4 ГГц. Точка iPhone не нужна.";
        putText(networkWarning,hint);
    }

    private void sound() {
        section("Звук с iPhone");
        String route=audioRoute(this);
        int selected=HYBRID.equals(route)?1:WIFI_AUDIO.equals(route)?2:0;
        String[] hints={"Музыка и голос по Bluetooth.",
                "Музыка по Bluetooth. Микрофон CarPlay, если его выберет iPhone.",
                "Музыка и голос через CarPlay по Wi-Fi."};
        TextView hint=text(hints[selected],21,DIM);
        slider(new String[]{"Bluetooth","Bluetooth + микрофон CarPlay","CarPlay по Wi-Fi"},selected,i->{
            prefs.edit().putBoolean("wifi_audio",i==2).putBoolean("carplay_voice",i==1).apply();
            hint.setText(hints[i]+" Применится при возврате в CarPlay.");
        });
        add(list,hint,-1,12);
        row("Баланс салона и эквалайзер","Открыть на ГУ  ›",()->open(new Intent()
                .setClassName("com.incall.apps.setting","com.incall.apps.setting.mvp.MvpDetailActivityPage")
                .putExtra("destination_page","sound_effect_page"),
                "Откройте настройки звука в штатном меню автомобиля."));
        note("В Sound Field поставьте точку по центру. В Equalizer начните с профиля Standard.");
        toggle("Запускать музыку iPhone при старте","bt_on_open",false);
        section("Когда ГУ просыпается");
        toggle("Открывать CarPlay","boot",true);
        row("Громкость на руле","Службы Android  ›",()->open(
                new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)));
    }

    private void vehicle() {
        section("Super Race");
        toggle("Свой экран Super Race",SuperRaceService.KEY,true);
        toggle("Звук Super Race","super_race_sound",true);
        raceStatus=note(SuperRaceService.label());
        isgStatus=IsgMemory.controls(this);
    }

    private static final int MIC=4, MIC_PERMISSION=71;
    private volatile int micSession;
    private int micChannel, micChoice, meterId;
    private int[] currentMic;
    private final int[] originalMic={-1,-1,-1,-1};
    private final int[] writtenMic={-1,-1,-1,-1};
    private boolean micBusy;
    private TextView micState,micTitle,micApply,micUndo,micLevel,micStart;
    private LinearLayout micValues;
    private MicMeter meter;
    private ProgressBar micBar;

    private HfpMic hfp;
    private LinearLayout btPanel,mixerPanel;
    private TextView gainNote,dspNote,hfpTitle;
    private boolean bluetoothPanel=true;

    private void enterMic() {
        if(!settingsActive)return;
        if(!bluetoothPanel){readMic();return;}
        HfpGainService.sync(this);
        if(hfp==null)hfp=new HfpMic(this,state->{
            putText(gainNote,HfpGainService.label(this));
            putText(dspNote,HfpDsp.label());
            putText(hfpTitle,state);
        });
    }
    private void showMicPanel(boolean normal) {
        leaveMic();
        bluetoothPanel=normal;
        btPanel.setVisibility(normal?View.VISIBLE:View.GONE);
        mixerPanel.setVisibility(normal?View.GONE:View.VISIBLE);
        enterMic();
    }
    private void microphone() {
        LinearLayout outer=list;
        btPanel=box(true);
        mixerPanel=box(true);
        add(outer,btPanel,-1,0);
        add(outer,mixerPanel,-1,0);
        mixerPanel.setVisibility(View.GONE);
        list=btPanel;
        toggle("Усиление микрофона",HfpGainService.KEY,true);
        gainNote=note(HfpGainService.label(this));
        section("Обработка голоса");
        slider(new String[]{"Штатная","Эхоподавление","Направленная запись"},HfpDsp.choice(this),i->{
            prefs.edit().putInt(HfpDsp.KEY,i).apply();
            HfpGainService.sync(this);
        });
        dspNote=note(HfpDsp.label());
        hfpTitle=note("Проверяем Bluetooth…");
        list=mixerPanel;
        row("Диагностика микрофона","Закрыть",()->showMicPanel(true));
        mixerControls();
        list=outer;
        enterMic();
    }

    private void mixerControls() {

        note("Уровень входа Android. Громкость на телефоне может отличаться.");
        micLevel=row("Уровень на ГУ","Нет замера",this::toggleMeter);
        micBar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        micBar.setMax(72);
        micBar.setProgressTintList(android.content.res.ColorStateList.valueOf(MINT));
        add(list,micBar,18,4);
        micStart=screen.button("Измерить  ·  15 с",false,this::toggleMeter);
        add(list,micStart,68,6);
        slider(MicControls.LABELS,micChannel,i->{micChannel=i;showMic();});
        micTitle=note("");
        micValues=box(true);
        add(list,micValues,-1,0);
        micState=note("Читаем параметры ГУ…");
        LinearLayout actions=box(false);
        micUndo=screen.button("Вернуть",false,()->changeMic(originalMic[micChannel]));
        micApply=screen.button("Обновить",true,()->{
            if(currentMic==null || currentMic[micChannel]==micChoice) readMic();
            else changeMic(micChoice);
        });
        actions.addView(micUndo,new LinearLayout.LayoutParams(0,-1,1));
        actions.addView(new Space(this),px(16),1);
        actions.addView(micApply,new LinearLayout.LayoutParams(0,-1,2));
        add(list,actions,76,15);
        showMic();

    }

    private void showMic() {
        micValues.removeAllViews();
        micTitle.setText(currentMic==null?"Параметры микшера":micChannel<2?
                "Усиление, дБ   ·   сейчас "+MicControls.GAIN[currentMic[micChannel]]:
                micChannel==2?"Источник первого канала   ·   сейчас "+MicControls.INPUT[currentMic[2]]:
                "Маршрут каналов 1 и 2   ·   "+MicControls.PAIR[currentMic[3]]);
        if(currentMic!=null && !micBusy) {
            micChoice=currentMic[micChannel];
            LinearLayout parent=list;
            list=micValues;
            slider(MicControls.OPTIONS[micChannel],micChoice,i->{micChoice=i;micButtons();});
            list=parent;
        }
        micButtons();
    }
    private void micButtons() {
        boolean undo=currentMic!=null && writtenMic[micChannel]==currentMic[micChannel]
                && currentMic[micChannel]!=originalMic[micChannel];
        micUndo.setEnabled(undo&&!micBusy);
        micUndo.setAlpha(micUndo.isEnabled()?1f:.45f);
        micApply.setEnabled(!micBusy);
        micApply.setText(micBusy?"Подождите…":currentMic==null || currentMic[micChannel]==micChoice?"Обновить":"Применить");
    }
    private void readMic(){requestMic(-1,-1,-1);}
    private void changeMic(int value) {
        if(currentMic!=null && value!=currentMic[micChannel])requestMic(micChannel,currentMic[micChannel],value);
    }
    private void requestMic(int channel,int expected,int value) {
        if(micBusy || !settingsActive || page!=MIC)return;
        final int session=micSession;
        micBusy=true;
        micState.setText(channel<0?"Читаем параметры ГУ…":"Проверяем изменение на ГУ…");
        showMic();
        background.post(()->{
            if(session!=micSession)return;
            String result=HfpGainService.manual(this,channel,expected,value,()->session==micSession);
            runOnUiThread(()->{
                int[] snapshot=MicControls.parse(result);
                boolean applied=channel>=0 && snapshot!=null && result.startsWith("NYAN_MIC ok ") && snapshot[channel]==value;
                if(applied) {
                    if(writtenMic[channel]!=expected)originalMic[channel]=expected;
                    writtenMic[channel]=value==originalMic[channel]?-1:value;
                }
                if(session!=micSession)return;
                micBusy=false;
                currentMic=snapshot;
                if(currentMic==null) {
                    micState.setText("Нет подтверждения. Проверьте локальный ADB в диагностике.");
                } else {
                    for(int i=0;i<currentMic.length;i++) if(writtenMic[i]!=currentMic[i])writtenMic[i]=-1;
                    if(channel<0)micState.setText("Текущие параметры ГУ");
                    else if(applied) {
                        micState.setText(MicControls.LABELS[channel]+"  ·  "+MicControls.OPTIONS[channel][value]+"  ·  подтверждено ГУ");
                    } else micState.setText("Изменение не подтверждено. Показаны фактические значения.");
                }
                showMic();
            });
        });
    }
    private void leaveMic() {
        if(hfp!=null){hfp.close();hfp=null;}
        micSession++;
        micBusy=false;
        currentMic=null;
        stopMeter();
    }
    private void stopMeter() {
        meterId++;
        if(meter!=null) {
            meter.cancel();
            meter=null;
            micStart.setText("Измерить  ·  15 с");
            micLevel.setText("Замер остановлен");
            micBar.setProgress(0);
        }
    }
    private void toggleMeter() {
        if(meter!=null){stopMeter();return;}
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},MIC_PERMISSION);
            return;
        }
        int id=++meterId;
        micStart.setText("Остановить");
        micLevel.setText("Слушаем…");
        meter=new MicMeter((db,clip,end)->runOnUiThread(()->{
            if(id!=meterId)return;
            if(end!=null) {
                stopMeter();
                micLevel.setText(end);
            } else {
                micBar.setProgress(Math.max(0,72+db));
                micLevel.setText(clip?"Перегрузка":db<=-96?"Тишина":db+" dBFS");
            }
        }));
        new Thread(meter,"nyan-mic-level").start();
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] grants) {
        super.onRequestPermissionsResult(code,names,grants);
        if(code!=MIC_PERMISSION || page!=MIC)return;
        if(grants.length>0 && grants[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)
            screen.post(()->{if(settingsActive && page==MIC && !bluetoothPanel && meter==null)toggleMeter();});
        else micLevel.setText("Нет доступа к микрофону");
    }

    private void display() {
        section("Панель приложений");
        slider(new String[]{"Авто","Сбоку","Снизу"},dock-1,i->{dock=i+1; displayStatus();});
        section("Частота кадров");
        slider(new String[]{"30 кадр/с","60 кадр/с"},fps==0?-1:fps==30?0:1,
                i->{fps=i==0?30:60;displayStatus();});
        note("30 кадров снижают нагрузку на ГУ. В режиме 60 кадров прокрутка плавнее.");
        displayHint=note("");
        displaySave=screen.button("",true,()->{
            prefs.edit().putInt("dock",dock).putInt("fps",fps).apply();
            displayStatus();
        });
        add(list,displaySave,76,20);
        displayStatus();
    }

    private void displayStatus() {
        boolean dirty=dock!=prefs.getInt("dock",0) || fps!=prefs.getInt("fps",0);
        displaySave.setEnabled(dirty);
        displaySave.setAlpha(dirty?1f:.55f);
        displaySave.setText(dirty?"Сохранить":dock==0 && fps==0?"Текущие параметры":"Сохранено");
        displayHint.setText(dirty?"При возврате или запуске CarPlay может переподключиться.":
                dock==0 || fps==0?"Без выбора сохраняется прежнее значение.":"Настройки передаются при открытии CarPlay.");
    }

    private void resetDiagnostics() {
        if(pages[3]!=null) {
            content.removeView((View)pages[3].getParent());
            pages[3]=null;
        }
        if(page==3)render();
    }

    private void diagnostics() {
        row("Микрофон","Проверить  ›",()->{
            page=MIC;
            render();
            showMicPanel(false);
        });
        wifiStatus=note("При запуске ГУ · "+LocalWifiService.bootStatus(this));
        autoplayStatus=note(SuperRaceService.musicLabel());
        row("Проверить сеть","Обновить  ›",()->{
            if(phoneHotspotTest(this)) {
                open(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS));
                return;
            }
            page=0;
            observed=false;
            checkNeeded=false;
            render();
            background.post(()->LocalWifiService.refreshState(getApplicationContext()));
        });
        row("Настройки Wi-Fi на ГУ","Android  ›",()->open(new Intent(
                phoneHotspotTest(this)?android.provider.Settings.ACTION_WIFI_SETTINGS:"com.android.settings.WIFI_TETHER_SETTINGS")
                .setPackage("com.android.settings")));
        AdbStartup startup=new AdbStartup(prefs);
        row("ADB после перезагрузки",startup.label(),()->adbStartup(startup,prefs));
        row("Права и состояние ADB","Отчёт  ›",this::adbReport);
        row("Проверка входа ADB","Открыть  ›",this::adbDiagnostic);
        ShellPassword password=new ShellPassword(this);
        hadPassword=password.saved();
        if(hadPassword) row("Пароль ADB shell","Забыть",()->{
            password.forget();
            LocalWifiService.invalidate(this,"Для проверки нужен пароль ADB");
            resetDiagnostics();
        });
        String build="Purragan";
        try {build+="   ·   "+getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
        catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
        TextView version=note(build);
        version.setGravity(Gravity.CENTER);
        version.setPadding(0,px(22),0,px(22));
        version.setOnLongClickListener(v->{
            NyanDialog dialog=new NyanDialog(this,"Сервисное меню","Открыть исходный интерфейс приёмника вне активного CarPlay?");
            dialog.action("Отмена",false,dialog::dismiss);
            dialog.action("Открыть",true,()->{
                dialog.dismiss();
                open(receiverOptions(this,new Intent().setClassName("dev.fio.livi","dev.fio.livi.LiviActivity"))
                    .putExtra("original_ui",true).putExtra("iphone_hotspot_test",phoneHotspotTest(this)));
            });
            dialog.show();
            return true;
        });
    }

    private android.app.AlertDialog passwordDialog;
    private ShellLogin displayed;

    @Override protected void onResume() {
        super.onResume();
        dev.univ.nyanui.NyanHome.foreground(this,true);
        settingsActive=true;
        if(page==5)releases.resume();
        if(page==MIC)enterMic();
        observed=false;
        checkNeeded=true;
        resetDiagnostics();
        if(failureBanner!=null && "permission".equals(getIntent().getStringExtra("connection_failure"))
                && android.provider.Settings.System.canWrite(this)) failureBanner.setVisibility(View.GONE);
        if(page==0) {
            startCheck();
            updateNetworkUi();
        }
        screen.post(refresh);
    }

    private final Runnable refresh=new Runnable() {
        public void run() {
            if(!settingsActive)return;
            ShellLogin request=LocalWifiService.pending;
            if(request!=displayed) {
                if(passwordDialog!=null) passwordDialog.dismiss();
                displayed=request;
                if(request!=null) askPassword(request);
            }
            if(page==3) {
                if(hadPassword!=new ShellPassword(PlaySettings.this).saved()) resetDiagnostics();
                putText(wifiStatus,"При запуске ГУ · "+LocalWifiService.bootStatus(PlaySettings.this));
                putText(autoplayStatus,SuperRaceService.musicLabel());
            }
            if(page==VEHICLE){putText(raceStatus,SuperRaceService.label());putText(isgStatus,IsgMemory.label());}
            if(page==INTERNET)refreshInternet();
            if(page!=0) {
                screen.postDelayed(this,500);
                return;
            }
            int token=generation;
            background.post(()->{
                boolean up=MainActivity.hotspot();
                runOnUiThread(()->{
                    if(token!=generation || !settingsActive)return;
                    if(page==0) {
                        ap=up;
                        observed=true;
                        LocalWifiService.observe(PlaySettings.this,ap,saving || LocalWifiService.isBusy());
                        updateNetworkUi();
                    }
                    screen.postDelayed(this,LocalWifiService.isBusy()?400:1500);
                });
            });
        }
    };

    @Override protected void onDestroy() {
        if(releases!=null)releases.close();
        worker.quitSafely();
        super.onDestroy();
    }
    private void askPassword(ShellLogin request) {
        EditText field=new EditText(this);
        field.setSingleLine(true);
        field.setSaveEnabled(false);
        field.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        passwordDialog=new android.app.AlertDialog.Builder(this).setTitle("Пароль ADB shell магнитолы")
            .setMessage("После подтверждения выбранного диапазона Purragan сохранит пароль на этом ГУ для автозапуска.").setView(field)
            .setNegativeButton("Отмена",null).setPositiveButton("Войти",null).create();
        passwordDialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        passwordDialog.setOnDismissListener(d->{field.getText().clear(); request.submit(null);});
        passwordDialog.show();
        passwordDialog.getButton(-1).setOnClickListener(v->{
            android.text.Editable value=field.getText();
            if(value.length()==0) return;
            for(int i=0;i<value.length();i++) if(Character.isISOControl(value.charAt(i))) {
                field.setError("Уберите управляющие символы");
                return;
            }
            java.nio.ByteBuffer encoded=java.nio.charset.StandardCharsets.UTF_8.encode(java.nio.CharBuffer.wrap(value));
            byte[] line=new byte[encoded.remaining()+1];
            encoded.get(line,0,line.length-1);
            encoded.clear();
            while(encoded.hasRemaining()) encoded.put((byte)0);
            line[line.length-1]='\n';
            field.getText().clear();
            request.submit(line);
            passwordDialog.dismiss();
        });
    }

    @Override protected void onPause() {
        settingsActive=false;
        if(page==MIC)leaveMic();
        generation++;
        displayed=null;
        if(screen!=null) screen.removeCallbacks(refresh);
        if(passwordDialog!=null) passwordDialog.dismiss();
        dev.univ.nyanui.NyanHome.foreground(this,false);
        super.onPause();
    }

    private boolean adbBusy;

    private void adbStartup(AdbStartup startup,SharedPreferences prefs) {
        if(adbBusy) return;
        String title="ADB после перезагрузки";
        String message=startup.problem!=null?startup.problem:startup.managed?
                "Вернуть прежнюю настройку порта? Текущий сеанс ADB может остаться доступным до перезагрузки.":
                "После перезагрузки порт "+AdbStartup.DEFAULT_PORT+" может быть доступен другим устройствам сети. "
                +"Если проверка ключа отключена прошивкой, другие устройства сети могут подключиться без подтверждения. Используйте только в доверенной сети.";
        NyanDialog dialog=new NyanDialog(this,title,message);
        dialog.action("Закрыть",false,dialog::dismiss);
        if(startup.problem!=null) dialog.action("Отчёт",true,()->{dialog.dismiss();adbReport();});
        else dialog.action(startup.managed?"Восстановить":"Включить",true,()->{
            dialog.dismiss();
            adbBusy=true;
            new Thread(()->{
                String status=startup.change(prefs);
                AdbReport.remember(this,prefs,startup.managed,status);
                runOnUiThread(()->{
                    adbBusy=false;
                    if(isDestroyed() || isFinishing()) return;
                    resetDiagnostics();
                    NyanDialog done=new NyanDialog(this,title,status);
                    done.action("Отчёт",false,()->{done.dismiss();adbReport();});
                    done.action("Закрыть",true,done::dismiss);
                    done.show();
                });
            },"nyan-adb-settings").start();
        });
        dialog.show();
    }

    private void adbReport() {
        if(adbBusy) return;
        adbBusy=true;
        String title="Права и состояние ADB";
        NyanDialog progress=new NyanDialog(this,title,"Проверяем права, порт и ключ без ввода пароля.");
        progress.waiting();
        progress.show();
        new Thread(()->{
            String report=AdbReport.collect(this,getSharedPreferences(PREFERENCES,MODE_PRIVATE));
            runOnUiThread(()->{
                adbBusy=false;
                if(isDestroyed() || isFinishing() || !progress.isShowing()) return;
                progress.dismiss();
                NyanDialog done=new NyanDialog(this,title,report);
                done.action("Обновить",true,()->{done.dismiss();adbReport();});
                done.action("Закрыть",false,done::dismiss);
                done.show();
            });
        },"nyan-adb-report").start();
    }

    private void adbDiagnostic() {
        dev.univ.nyanui.NyanDialog dialog=new dev.univ.nyanui.NyanDialog(this,"Локальный ADB",
                "Сначала подтвердите ключ на ГУ. После перезагрузки выберите проверку ключа. "
                +"Тест не отправляет команды и не вводит пароль.");
        dialog.action("Подтвердить ключ",false,()->{dialog.dismiss();probe(true);});
        dialog.action("Проверить ключ",true,()->{dialog.dismiss();probe(false);});
        dialog.show();
    }

    private void probe(boolean enroll) {
        if(adbBusy) return;
        adbBusy=true;
        dev.univ.nyanui.NyanDialog pending=new dev.univ.nyanui.NyanDialog(this,"Локальный ADB",
            enroll?"Если Android покажет отпечаток ключа Purragan, выберите «Всегда разрешать»."
                :"Проверяем TCP, сохранённый ключ и приглашение оболочки.");
        pending.waiting();
        pending.show();
        new Thread(()->{
            String result=AdbProbe.run(enroll);
            runOnUiThread(()->{
                adbBusy=false;
                if(isDestroyed() || isFinishing()) return;
                pending.dismiss();
                int boot=android.provider.Settings.Global.getInt(getContentResolver(),"boot_count",-1);
                String title=boot<0?"Локальный ADB":"Локальный ADB · загрузка "+boot;
                dev.univ.nyanui.NyanDialog done=new dev.univ.nyanui.NyanDialog(this,title,result);
                done.action("Закрыть",true,done::dismiss);
                done.show();
            });
        },"nyan-adb-probe").start();
    }

    @Override public void onBackPressed() {
        if(saving){backAfterSave=true;return;}
        if(InternetSession.active(this)){finish();return;}
        Intent source=getIntent();
        SharedPreferences saved=getSharedPreferences(PREFERENCES,MODE_PRIVATE);
        if (source.getBooleanExtra("from_carplay",false)
                && source.getBooleanExtra("iphone_hotspot_test",false)==phoneHotspotTest(this)) {
            // Keep the receiver underneath us. A change to boot alone needs no receiver intent.
            if (!audioRoute(this).equals(source.getStringExtra("audio_route"))
                    || source.getBooleanExtra("auto_wifi",true)!=join(this)
                    || source.getBooleanExtra("bt_on_open",false)!=saved.getBoolean("bt_on_open",false)
                    || source.getIntExtra("dock",0)!=saved.getInt("dock",0)
                    || source.getIntExtra("fps",0)!=saved.getInt("fps",0)) {
                open(receiverOptions(this,new Intent().setClassName("dev.fio.livi","dev.fio.livi.LiviActivity"))
                        .putExtra("iphone_hotspot_test",phoneHotspotTest(this)));
            }
        } else if (source.getBooleanExtra("from_home",false)
                || source.getBooleanExtra("from_carplay",false)) {
            startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
        }
        finish();
    }

    private void open(Intent intent) {
        open(intent,"Экран недоступен. Проверьте версию приёмника.");
    }

    private void open(Intent intent,String unavailableMessage) {
        try { startActivity(intent); }
        catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(this,unavailableMessage,Toast.LENGTH_LONG).show();
        }
    }
}
