package dev.univ.nyanplay;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.*;
import android.widget.*;
import dev.univ.nyanui.NyanDialog;
import dev.univ.nyanui.NyanHome;
import static dev.univ.nyanui.NyanHome.*;

public final class PlaySettings extends PhoneWindowActivity {
    static final String PREFERENCES="nyanplay";
    static final String WIFI_AUDIO="carplay", BLUETOOTH_AUDIO="bluetooth", HYBRID="hybrid";
    private static final int GOLD=0xffffc476;
    private static final int MIC=4, INTERNET=6, VEHICLE=7, VOICE=8;
    private VoiceSettings assistant;
    private VoiceSettings.Updates voiceUpdates;
    private SeatPanel seats;
    private static final int RAIL_WIDTH=318;
    // IDs are saved in instance state. The display order is independent of them.
    private static final class Tab {
        final int id;
        final String title,art,icon;
        Tab(int id,String title,String art,String icon){
            this.id=id;this.title=title;this.art=art;this.icon=icon;
        }
    }
    private static final Tab[] TABS={
        new Tab(0,"CarPlay","purr_display","nav_display"),
        new Tab(1,"Звук и запуск","purr_sound","nav_audio"),
        new Tab(MIC,"Микрофон","purr_mic","nav_mic"),
        new Tab(VOICE,"Голосовой помощник","purr_mic","nav_voice"),
        new Tab(VEHICLE,"Автомобиль","purr_car","nav_car"),
        new Tab(INTERNET,"Интернет с iPhone","purr_wifi","nav_phone"),
        new Tab(5,"Обновления","purr_updates","nav_update"),
        new Tab(3,"Диагностика","purr_diagnostics","nav_pulse")
    };
    private TextView raceStatus,isgStatus,carName;
    private final TextView[] tabs=new TextView[VOICE+1];
    private NyanHome screen;
    private int fullscreenFlags;
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if(spectrum!=null)spectrum.refresh(focused && settingsActive && page==1 && proChoice);
        if(focused && fullscreenFlags!=0)getWindow().getDecorView().setSystemUiVisibility(fullscreenFlags);
    }
    private LinearLayout list,phoneOptions,carOptions,modeControls;
    private TextView internetConnect,internetReturn,internetHint;
    private boolean installingInternet;
    private UpdatePanel releases;
    private final SettingsPage[] pages=new SettingsPage[VOICE+1];
    private LinearLayout failureBanner;
    private FrameLayout content;
    private TextView applyButton,connectionTitle,connectionDetail,networkWarning,wifiStatus;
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
    static String audioRoute(Context c) { return flag(c,"wifi_audio",false)?WIFI_AUDIO:flag(c,"carplay_voice",false)?HYBRID:BLUETOOTH_AUDIO; }
    static boolean phoneHotspotTest(Context c) { return flag(c,"iphone_hotspot_test",false); }
    static boolean boot(Context c) { return flag(c,"boot",true); }
    static boolean localWifi(Context c) { return flag(c,"local_wifi",true); }
    static boolean join(Context c) { return flag(c,"auto_wifi",true); }
    private int selectedMode() {return phoneHotspotTest(this)?2:localWifi(this)?1:0;}

    // The receiver treats zero as "leave the native value alone". Earlier
    // versions could also save it when only one display option was set.
    private static int panel(int value) {return value==1 || value==3?value:2;}
    private static int frameRate(int value) {return value==30?30:60;}

    static Intent receiverOptions(Context c,Intent intent) {
        SharedPreferences p=c.getSharedPreferences(PREFERENCES,MODE_PRIVATE);
        boolean original=intent.getBooleanExtra("original_ui",false);
        int dock=p.getInt("dock",0),fps=p.getInt("fps",0);
        return intent.putExtra("audio_route",audioRoute(c)).putExtra("auto_wifi",join(c))
                .putExtra(NyanHome.WIFI_PROBE,p.getBoolean(WifiTrial.FLAG,false))
                .putExtra("bt_on_open",p.getBoolean("bt_on_open",false))
                .putExtra("dock",original?dock:panel(dock)).putExtra("fps",original?fps:frameRate(fps));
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
        v.setTypeface(Typeface.DEFAULT);
        v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        return v;
    }
    private TextView category(Tab tab) {
        TextView item=tabs[tab.id]=text(tab.title,22,WHITE);
        item.setMaxLines(1);
        item.setAutoSizeTextTypeUniformWithConfiguration(px(18),px(22),1,android.util.TypedValue.COMPLEX_UNIT_PX);
        item.setPadding(px(16),0,px(10),0);
        android.graphics.drawable.Drawable glyph=getDrawable(
                getResources().getIdentifier(tab.icon,"drawable",getPackageName())).mutate();
        glyph.setBounds(0,0,px(26),px(26));
        item.setCompoundDrawables(glyph,null,null,null);
        item.setCompoundDrawablePadding(px(14));
        item.setFocusable(true);
        item.setOnClickListener(v->{
            if(page==tab.id && (page!=MIC || micOrigin<0))return;
            if(page==MIC)leaveMic();
            micOrigin=-1;
            page=tab.id;
            render();
        });
        return item;
    }

    private void navigation(LinearLayout root) {
        LinearLayout rail=box(true);
        rail.setBackground(new Glass(screen,Glass.Style.RAIL));
        rail.setPadding(px(11),px(9),px(11),px(9));
        int inset=px(10);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(px(RAIL_WIDTH)-2*inset,-1);
        size.setMargins(inset,inset,inset,inset);
        root.addView(rail,size);
        TextView back=CarMenu.backButton(screen,this::onBackPressed);
        back.setText("Purragan");
        back.setContentDescription("Назад в Purragan");
        back.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        back.setPadding(px(16),0,0,0);
        back.setCompoundDrawablePadding(px(16));
        back.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        back.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(27));
        back.setBackground(Glass.tap(screen,Glass.Style.CLEAR));
        add(rail,back,66,0);
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        rail.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout links=box(true);
        links.setGravity(Gravity.TOP);
        scroll.addView(links);
        for(Tab tab:TABS){
            if(tab.id==INTERNET){
                View rule=new View(this);
                rule.setBackgroundColor(Glass.DIVIDER);
                LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(-1,Math.max(1,px(1)));
                gap.setMargins(px(16),px(10),px(16),px(10));
                links.addView(rule,gap);
            }
            links.addView(category(tab),new LinearLayout.LayoutParams(-1,px(60),1));
        }
    }

    private Tab selectTab(){
        Tab selected=TABS[0];
        for(Tab tab:TABS){
            boolean active=tab.id==page;
            if(active)selected=tab;
            TextView item=tabs[tab.id];
            if(item.getBackground()!=null && item.isSelected()==active)continue;
            item.setSelected(active);
            item.setTextColor(active?WHITE:0xffe9e5e3);
            item.setTypeface(active?Typeface.create("sans-serif-medium",Typeface.NORMAL):Typeface.DEFAULT);
            item.getCompoundDrawables()[0].setTint(active?Glass.ACCENT:0xffcfcac7);
            item.setBackground(Glass.tap(screen,active?Glass.Style.CURRENT:Glass.Style.CLEAR));
            if(active)item.post(()->{
                if(item.isSelected())item.requestRectangleOnScreen(
                        new Rect(0,0,item.getWidth(),item.getHeight()),true);
            });
        }
        return selected;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs=getSharedPreferences(PREFERENCES,MODE_PRIVATE);
        pendingMode=selectedMode();
        if(getIntent().getBooleanExtra("updates",false))page=5;
        if(getIntent().getBooleanExtra(INTERNET_ONLY,false))page=INTERNET;
        dock=panel(prefs.getInt("dock",0));
        fps=frameRate(prefs.getInt("fps",0));
        if(state!=null) {
            pendingMode=state.getInt("mode",pendingMode);
            dock=panel(state.getInt("dock",dock));
            fps=frameRate(state.getInt("fps",fps));
            page=state.getInt("page");
            if(page==MIC)micOrigin=state.getInt("micOrigin",-1);
            if(page<0 || page>=pages.length || page==2)page=0;
        }
        worker=new HandlerThread("nyan-network-state");
        worker.start();
        background=new Handler(worker.getLooper());
        screen=new NyanHome(this,true);
        fullscreenFlags=getWindow().getDecorView().getSystemUiVisibility();
        LinearLayout root=box(false);
        screen.addView(root,new FrameLayout.LayoutParams(-1,-1));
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
        if(page==MIC)state.putInt("micOrigin",micOrigin);
    }

    private void render() {
        if(page!=VEHICLE && seats!=null)seats.pause();
        if(page!=1 && spectrum!=null)spectrum.refresh(false);
        if(page!=1 && stockEq!=null){stockEq.pause();cabin.pause();}
        Tab selected=selectTab();
        for(int i=0;i<pages.length;i++) {
            if(pages[i]!=null)pages[i].setVisibility(i==page?View.VISIBLE:View.GONE);
        }
        if(pages[page]!=null) {
            list=pages[page].rows;
            if(page==5)releases.resume();
            if(page==1)showEq();
            if(page==VEHICLE){
                putText(raceStatus,SuperRaceService.label());
                putText(isgStatus,IsgMemory.label());
                if(settingsActive){seats.resume();readCarName();}
            }
            if(page==VOICE)assistant.refresh();
            if(page==5)voiceUpdates.refresh();
            if(page==INTERNET)refreshInternet();
            if(page==MIC)enterMic();
            if(page==0) { startCheck(); updateNetworkUi(); }
            return;
        }
        SettingsPage current=pages[page]=new SettingsPage(selected);
        content.addView(current,new FrameLayout.LayoutParams(-1,-1));
        list=current.rows;
        switch(page) {
            case 0: network(); list=current.right; display(); break;
            case 1: sound(); break;
            case 3:
                diagnostics();
                if(diagnosticsScroll>0)current.scroll.post(()->current.scroll.scrollTo(0,diagnosticsScroll));
                break;
            case MIC: microphone(); break;
            case 5: updates(current.sync); break;
            case INTERNET: internet(); break;
            case VEHICLE:
                seats=new SeatPanel(this,screen,list);
                if(settingsActive)seats.resume();
                isgStatus=IsgMemory.controls(this);
                carName=row("Имя машины","Изменить  ›",this::editCarNetwork);
                TextView caption=(TextView)((LinearLayout)carName.getParent()).getChildAt(0);
                sectionIcon(caption,"nav_car");
                if(settingsActive)readCarName();
                note("Имя точки доступа Wi-Fi и Bluetooth меняется вместе с именем машины.");
                list=current.right;
                vehicle();
                break;
            case VOICE:
                voiceVolume();
                list=current.right;
                assistant=new VoiceSettings(this);
                break;
        }
    }

    private final class SettingsPage extends LinearLayout {
        final LinearLayout rows;
        LinearLayout right;
        ScrollView other;
        final TextView sync;
        final ScrollView scroll;

        SettingsPage(Tab tab){
            super(PlaySettings.this);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            scroll=new ScrollView(PlaySettings.this);
            LinearLayout stack=box(true);
            stack.setGravity(Gravity.TOP);
            stack.setPadding(0,px(10),px(10),px(32));
            scroll.addView(stack);
            addView(scroll,new LinearLayout.LayoutParams(0,-1,1));
            if(tab.id==1){
                rows=stack;
                sync=null;
                return;
            }
            setBackground(new Glass(screen,Glass.Style.PANEL));
            scroll.setFillViewport(true);
            stack.setPadding(px(32),px(6),px(32),px(24));
            rows=stack;
            View divider=new View(PlaySettings.this);
            divider.setBackgroundColor(Glass.DIVIDER);
            addView(divider,Math.max(1,px(1)),-1);
            right=box(true);
            right.setGravity(Gravity.TOP);
            right.setPadding(px(32),px(6),px(32),px(24));
            other=new ScrollView(PlaySettings.this);
            other.addView(right);
            addView(other,new LayoutParams(0,-1,1));
            sync=tab.id==5?Glass.button(screen,"Проверить",false,()->releases.refresh()):null;
            if(tab.id==0){
                connectionTitle=text("",25,WHITE);
                connectionDetail=text("",21,Glass.SECONDARY);
                add(rows,connectionTitle,-1,24);
                add(rows,connectionDetail,-1,6);
            }
        }
    }

    private void section(String title,String icon){
        section(title);
        TextView header=(TextView)list.getChildAt(list.getChildCount()-1);
        sectionIcon(header,icon);
    }

    private void sectionIcon(TextView header,String icon){
        android.graphics.drawable.Drawable art=getDrawable(getResources().getIdentifier(icon,"drawable",getPackageName())).mutate();
        art.setTint(Glass.ACCENT);
        art.setBounds(0,0,px(29),px(29));
        header.setCompoundDrawables(art,null,null,null);
        header.setCompoundDrawablePadding(px(14));
    }

    void section(String title) {
        TextView name=text(title,26,WHITE);
        name.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        add(list,name,38,24);
    }

    TextView note(String value) {
        TextView v=text(value,21,Glass.SECONDARY);
        add(list,v,-1,12);
        return v;
    }
    private LinearLayout setting(String title){
        LinearLayout row=box(false);
        row.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Glass.RIPPLE),null,tile(0xffffffff,14)));
        TextView label=text(title,25,WHITE);
        label.setPadding(0,0,px(18),0);
        row.addView(label,new LinearLayout.LayoutParams(0,-1,1));
        row.setFocusable(true);
        return row;
    }
    TextView row(String name,String value,Runnable tap) {
        LinearLayout row=setting(name);
        TextView tail=text(value,22,0xffe1e1e4);
        tail.setMaxWidth(px(315));
        tail.setMaxLines(2);
        tail.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(tail);
        row.setOnClickListener(v->tap.run());
        add(list,row,70,6);
        return tail;
    }
    LinearLayout toggle(String title,String key,boolean fallback) {
        return toggle(title,prefs,key,fallback);
    }
    private LinearLayout toggle(String title,SharedPreferences store,String key,boolean fallback) {
        Switch control=new Switch(this);
        LinearLayout row=switchRow(title,store.getBoolean(key,fallback),control);
        row.setOnClickListener(v->{
            control.toggle();
            store.edit().putBoolean(key,control.isChecked()).apply();
            if(WifiTrial.FLAG.equals(key)){
                WifiChecks.configure(this,control.isChecked());
                refreshInternet();
            }
            if("boot".equals(key)) LocalWifiService.watch(this);
            if(VoiceService.KEEP.equals(key)) VoiceService.memoryChanged();
            if(BluetoothEqService.TONE.equals(key)){
                BluetoothEqService.toneChanged();
            }
            if(SuperRaceService.KEY.equals(key) || "super_race_sound".equals(key)) SuperRaceService.sync(this);
            if(HfpGainService.KEY.equals(key)) {
                HfpGainService.sync(this);
                gainNote.setText(HfpGainService.label(this));
            }
            row.setContentDescription(title+(control.isChecked()?", включено":", выключено"));
        });
        return row;
    }

    LinearLayout switchRow(String title,boolean current,Switch control){
        LinearLayout row=setting(title);
        control.setChecked(current);
        control.setFocusable(false);
        control.setClickable(false);
        control.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        Glass.toggle(screen,control);
        row.addView(control);
        row.setContentDescription(title+(current?", включено":", выключено"));
        add(list,row,72,6);
        return row;
    }

    interface Choice {void pick(int index);}

    LinearLayout segments(String[] options,int selected,Choice change) {
        return options(options,selected,change,false);
    }

    private void slider(String[] options,int selected,Choice change) {
        options(options,selected,change,true);
    }

    private LinearLayout options(String[] options,int selected,Choice change,boolean draggable) {
        LinearLayout track=optionTrack(options,selected,change,draggable);
        add(list,track,70,12);
        return track;
    }

    private LinearLayout optionTrack(String[] options,int selected,Choice change,boolean draggable) {
        LinearLayout track=box(false);
        track.setBackground(new Glass(screen,Glass.Style.TRACK));
        track.setPadding(px(6),px(6),px(6),px(6));
        TextView[] items=new TextView[options.length];
        View.OnTouchListener drag=draggable?new OptionDrag(track):null;
        Choice choose=index->{
            if(items[index].isSelected() && track!=sonyTrack)return;
            highlight(items,index);
            change.pick(index);
        };
        for(int i=0;i<items.length;i++) {
            final int index=i;
            TextView item=items[i]=screen.label(options[i],24,WHITE);
            item.setFocusable(true);
            item.setMaxLines(1);
            item.setAutoSizeTextTypeUniformWithConfiguration(px(15),px(22),1,android.util.TypedValue.COMPLEX_UNIT_PX);
            item.setOnClickListener(v->choose.pick(index));
            if(drag!=null)item.setOnTouchListener(drag);
            track.addView(item,new LinearLayout.LayoutParams(0,-1,1));
        }
        highlight(items,selected);
        return track;
    }
    // Commit once. A vertical scroll must not switch a microphone or network profile.
    private final class OptionDrag implements View.OnTouchListener {
        private final LinearLayout track;
        private final int slop=ViewConfiguration.get(PlaySettings.this).getScaledTouchSlop();
        private float x,y;
        private boolean horizontal,cancelled;
        OptionDrag(LinearLayout track){this.track=track;}

        @Override public boolean onTouch(View item,MotionEvent event){
            int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                x=event.getX();
                y=event.getY();
                horizontal=cancelled=false;
                item.setPressed(true);
            }else if(action==MotionEvent.ACTION_POINTER_DOWN || action==MotionEvent.ACTION_CANCEL){
                cancelled=true;
                item.setPressed(false);
                track.requestDisallowInterceptTouchEvent(false);
            }else if(!cancelled && (action==MotionEvent.ACTION_MOVE || action==MotionEvent.ACTION_UP)){
                float dx=Math.abs(event.getX()-x),dy=Math.abs(event.getY()-y);
                if(!horizontal && Math.max(dx,dy)>slop){
                    item.setPressed(false);
                    if(dy>=dx){cancelled=true;return true;}
                    horizontal=true;
                    track.requestDisallowInterceptTouchEvent(true);
                }
                if(action==MotionEvent.ACTION_UP){
                    item.setPressed(false);
                    track.requestDisallowInterceptTouchEvent(false);
                    if(!horizontal)return item.performClick();
                    int local=(int)event.getX()+item.getLeft()-track.getPaddingLeft();
                    int index=Math.max(0,Math.min(track.getChildCount()-1,local/Math.max(1,item.getWidth())));
                    View target=track.getChildAt(index);
                    if(target.isEnabled())target.performClick();
                }
            }
            return true;
        }
    }

    private void highlight(TextView[] items,int selected) {
        for(int i=0;i<items.length;i++)Glass.select(screen,items[i],i==selected);
    }

    private void startCheck() {
        if(!settingsActive || !checkNeeded)return;
        checkNeeded=false;
        background.post(()->LocalWifiService.check(getApplicationContext()));
    }

    private TextView networkAction() {
        int[][] states={{-android.R.attr.state_enabled},{}};
        int ink=0xff301d12;
        TextView button=screen.label("Применить",24,ink);
        button.setTextColor(new ColorStateList(states,new int[]{0xffb1afb4,ink}));
        GradientDrawable face=tile(Glass.ACCENT,32);
        face.setColor(new ColorStateList(states,new int[]{0xff39393d,Glass.ACCENT}));
        button.setBackground(new RippleDrawable(
                ColorStateList.valueOf(0x3424180f),face,null));
        button.setPadding(px(32),0,px(32),0);
        button.setFocusable(true);
        button.setOnClickListener(v->applyMode());
        return button;
    }

    private void network() {
        startCheck();
        String failure=getIntent().getStringExtra("connection_failure");
        if("network".equals(failure) && pendingMode!=2 && LocalWifiService.phase(this)==NetworkUi.ERROR
                && LocalWifiService.checkedBand(this)==pendingMode && NetworkUi.needsPassword(LocalWifiService.last(this)))
            failure=null;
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
                TextView allow=Glass.button(screen,"Дать разрешение",false,()->open(new Intent(
                        android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS,android.net.Uri.parse("package:"+getPackageName()))));
                add(failureBanner,allow,64,10);
            }
            if("network".equals(failure)) {
                TextView retry=Glass.button(screen,"Варианты запуска",false,()->open(new Intent(this,MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("show_options",true)));
                add(failureBanner,retry,64,10);
            }
            add(list,failureBanner,-1,12);
        }
        section("Источник Wi-Fi");
        LinearLayout connectionList=list;
        modeControls=box(true);
        list=modeControls;
        slider(new String[]{"ГУ  ·  2,4 ГГц","ГУ  ·  5 ГГц","Точка iPhone"},pendingMode,i->{
            pendingMode=i;
            updateNetworkUi();
        });
        LinearLayout parent=list;
        carOptions=box(true);
        list=carOptions;
        row("Имя машины","Автомобиль  ›",()->tabs[VEHICLE].performClick());
        list=parent;
        add(list,carOptions,-1,0);
        phoneOptions=box(true);
        list=phoneOptions;
        row("Сеть iPhone и пароль","Выбрать  ›",this::editPhoneNetwork);
        toggle("Подключаться автоматически","auto_wifi",true);
        list=parent;
        add(list,phoneOptions,-1,0);
        networkWarning=note("");
        LinearLayout footer=box(false);
        applyButton=networkAction();
        applyButton.setMinimumWidth(px(300));
        footer.addView(applyButton,-2,px(76));
        add(list,footer,-1,28);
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

    void openVoiceUpdates(){
        tabs[5].performClick();
        if(page==5)pages[5].other.scrollTo(0,0);
    }

    private void updates(TextView sync){
        LinearLayout app=list;
        list=pages[5].right;
        LinearLayout packHeader=box(false);
        packHeader.addView(screen.artwork("purr_mic",px(92),px(76)),px(92),px(76));
        packHeader.addView(text("  Голосовой пакет",29,WHITE));
        add(list,packHeader,88,16);
        voiceUpdates=new VoiceSettings.Updates(this);
        list=app;
        LinearLayout appHeader=box(false);
        appHeader.addView(screen.artwork("purr_car",px(103),px(76)),px(103),px(76));
        appHeader.addView(text("  Purragan",29,WHITE),new LinearLayout.LayoutParams(0,-1,1));
        appHeader.addView(sync,-2,px(64));
        add(list,appHeader,88,16);
        LinearLayout catalog=box(true);
        add(list,catalog,-1,8);
        releases=new UpdatePanel(this,screen,catalog,sync);

        row("История версий","Все изменения  ›",releases::showHistory);
        row("Голосовой помощник","Настроить  ›",()->tabs[VOICE].performClick());
        if(settingsActive)releases.resume();
    }

    private WifiTrial trial;
    private TextView halResult,halCheck,trialConnect,trialStop;
    private LinearLayout trialSwitch;
    private LinearLayout trialAuto;
    private TextView trialNetwork,trialAutoResult;
    private TextView phoneProbe,phoneResult,githubProbe,githubResult;

    private void trialProfiles(){
        trialProfiles(false);
    }
    private void trialProfiles(boolean rememberOnly){
        if(LocalWifiService.isBusy() || !trial.enabled() || InternetSession.active(this))return;
        background.post(()->{
            try {
                java.util.List<android.net.wifi.WifiConfiguration> saved=trial.profiles();
                runOnUiThread(()->{
                    if(!settingsActive || page!=INTERNET || !trial.enabled())return;
                    LinearLayout choices=box(true);
                    ScrollView scroll=new ScrollView(this);
                    scroll.addView(choices);
                    LinearLayout slot=box(true);
                    slot.addView(scroll,-1,-1);
                    NyanDialog dialog=new NyanDialog(this,"Выберите сохранённую сеть iPhone",
                            saved.isEmpty()?"Сначала сохраните сеть через обычное подключение и вернитесь в CarPlay.":
                            rememberOnly?"Выбранная сеть будет использоваться при запуске CarPlay.":
                            "На стоянке нажмите на сеть для запуска. Возможен обрыв CarPlay.",slot);
                    for(android.net.wifi.WifiConfiguration c:saved){
                        add(choices,Glass.button(screen,c.SSID,false,()->{
                            dialog.dismiss();
                            if(!trial.remember(c)){
                                Toast.makeText(this,"Не удалось сохранить выбор сети",Toast.LENGTH_LONG).show();return;
                            }
                            if(!rememberOnly && trial.enabled() && !trial.owned() && !InternetSession.active(this)){
                                java.util.function.BooleanSupplier valid=WifiTrial.guard();
                                runTrial(()->trial.connect(c,valid));
                            }
                            refreshInternet();
                        }),72,10);
                    }
                    dialog.action("Отмена",false,dialog::dismiss);
                    dialog.show();
                });
            }catch(RuntimeException e){
                runOnUiThread(()->Toast.makeText(this,"Не удалось получить сохранённые сети",Toast.LENGTH_LONG).show());
            }
        });
    }

    private void runTrial(Runnable operation){
        if(!LocalWifiService.trial(operation))Toast.makeText(this,"Дождитесь завершения операции Wi-Fi",Toast.LENGTH_SHORT).show();
        refreshInternet();
    }

    void connectForUpdates(){
        if(!updatesVisible() || installingInternet || releases.installing)return;
        tabs[INTERNET].performClick();
        if(page==INTERNET)connectInternet();
    }

    private void internet(){
        internetHint=note("");
        internetConnect=Glass.button(screen,"Подключиться к iPhone",true,this::connectInternet);
        add(list,internetConnect,76,24);
        internetReturn=Glass.button(screen,"Вернуться в CarPlay",false,()->InternetSession.request(this,false,true));
        add(list,internetReturn,72,12);
        list=pages[INTERNET].right;
        section("Интернет во время CarPlay");
        trial=new WifiTrial(this);
        halCheck=Glass.button(screen,"Проверить Wi-Fi HAL",false,this::checkHal);
        add(list,halCheck,72,12);
        halResult=note(WifiTrial.message());
        trialSwitch=toggle("Точка доступа и клиент Wi-Fi",WifiTrial.FLAG,false);
        trialAuto=toggle("Автоподключение после запуска CarPlay",WifiAuto.FLAG,false);
        trialNetwork=Glass.button(screen,"Сеть для автоподключения",false,()->trialProfiles(true));
        add(list,trialNetwork,72,12);
        trialAutoResult=note("");
        note("Для автоматического включения точки настройте на iPhone автоматизацию «CarPlay подключён → Включить режим модема». Выберите сеть один раз и включите автоподключение. Если приёмник ещё не обновлён, переподключите CarPlay после обновления.");
        note("Настраивайте на стоянке. Возможен обрыв CarPlay. На iPhone заранее включите «Разрешать другим». ГУ попробует войти в сохранённую сеть без открытия настроек iPhone. Разбудить точку через Instant Hotspot она не может.");
        phoneProbe=Glass.button(screen,"Запросить Wi-Fi у iPhone · iAP2",false,()->{
            if(trial.enabled() && !LocalWifiService.isBusy())WifiChecks.request(this);
            refreshInternet();
        });
        add(list,phoneProbe,72,12);
        phoneResult=note("");
        trialConnect=Glass.button(screen,"Выбрать сеть для теста",true,this::trialProfiles);
        add(list,trialConnect,72,12);
        githubProbe=Glass.button(screen,"Проверить интернет · GitHub",false,()->{
            if(trial.enabled() && !LocalWifiService.isBusy())WifiChecks.github(this);
            refreshInternet();
        });
        add(list,githubProbe,72,12);
        githubResult=note("");
        trialStop=Glass.button(screen,"Завершить тест и выключить клиент Wi-Fi",false,()->{
            WifiAuto.stop(this);
            refreshInternet();
        });
        add(list,trialStop,72,12);
        section("Если iPhone не виден");
        note("Откройте на iPhone «Настройки → Режим модема», включите «Разрешать другим» и оставьте экран открытым до подключения.");
        note("Если сеть не появилась, попробуйте «Максимальную совместимость». При смене диапазона другие устройства могут потерять связь.");
        refreshInternet();
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(releases!=null && request==UpdatePanel.INSTALL)releases.result(result);
    }

    private void checkHal(){runTrial(trial::inspect);}

    private void refreshInternet(){
        boolean held=InternetSession.active(this),busy=saving || LocalWifiService.isBusy() || (releases!=null && releases.installing);
        boolean owned=trial.owned() && !held;
        putText(halResult,WifiTrial.message());
        halCheck.setEnabled(!busy && !installingInternet);
        boolean active=trial.enabled();
        int visibility=active?View.VISIBLE:View.GONE;
        trialAuto.setVisibility(visibility);
        trialNetwork.setVisibility(visibility);
        trialAutoResult.setVisibility(visibility);
        trialAuto.setEnabled(!installingInternet);
        trialNetwork.setEnabled(!busy && !installingInternet && !owned && !held);
        String selected=getSharedPreferences(PREFERENCES,0).getString(WifiTrial.TARGET_SSID,null);
        putText(trialNetwork,selected==null?"Сеть для автоподключения":"Сеть iPhone · "+selected);
        putText(trialAutoResult,WifiAuto.message());
        phoneProbe.setVisibility(visibility);
        phoneResult.setVisibility(visibility);
        githubProbe.setVisibility(visibility);
        githubResult.setVisibility(visibility);
        if(active){
            putText(phoneResult,WifiChecks.phone);
            putText(githubResult,WifiChecks.github);
            phoneProbe.setEnabled(!held && !busy && !installingInternet && !WifiChecks.waiting());
            githubProbe.setEnabled(!busy && !installingInternet && !WifiChecks.checking);
        }
        trialSwitch.setEnabled(!installingInternet && (!active || !WifiChecks.checking));
        trialConnect.setVisibility(trial.enabled() && !owned && !held?View.VISIBLE:View.GONE);
        trialConnect.setEnabled(!busy && !installingInternet);
        trialStop.setVisibility(owned || (active && getSharedPreferences(PREFERENCES,0).getBoolean(WifiAuto.FLAG,false))?View.VISIBLE:View.GONE);
        trialStop.setEnabled(!installingInternet);
        internetReturn.setVisibility(held?View.VISIBLE:View.GONE);
        internetReturn.setEnabled(!busy && !installingInternet);
        internetReturn.setAlpha(internetReturn.isEnabled()?1f:.5f);
        internetConnect.setEnabled(!busy && !installingInternet && !owned);
        internetConnect.setAlpha(internetConnect.isEnabled()?1f:.6f);
        putText(internetConnect,installingInternet?"Подготавливаем…":LocalWifiService.internetSwitching()?"Переключаем Wi-Fi…":held?"Переподключиться":"Подключиться к iPhone");
        putText(internetHint,held && InternetSession.ready(this)?"CarPlay приостановлен. Можно подключиться к сохранённой точке или выбрать другую сеть.":held?InternetSession.status(this):"ГУ временно отключит CarPlay и подключится к сохранённой сети. При первом подключении выберите точку и введите пароль.");

    }

    private void connectInternet() {
        if(trial.owned() && !InternetSession.active(this)){
            Toast.makeText(this,"Сначала завершите тест AP + STA",Toast.LENGTH_LONG).show();return;
        }
        if(LocalWifiService.isBusy() || saving || (releases!=null && releases.installing))return;
        withReceiver(()->{
            if(InternetSession.ready(this) && !MainActivity.hotspot())InternetSession.open(this);
            else InternetSession.request(this,true,true);
        });
    }

    // Display only the current name. The receiver owns edits and Bluetooth sync.
    private int nameRead;
    private void readCarName(){
        int request=++nameRead;
        new Thread(()->{
            String ssid=null;
            try{
                android.net.wifi.WifiManager wifi=getApplicationContext().getSystemService(android.net.wifi.WifiManager.class);
                android.net.wifi.WifiConfiguration config=(android.net.wifi.WifiConfiguration)
                        android.net.wifi.WifiManager.class.getMethod("getWifiApConfiguration").invoke(wifi);
                if(config!=null)ssid=config.SSID;
            }catch(ReflectiveOperationException | RuntimeException unavailable){
                // Some firmware allows only the system hotspot editor to read this.
            }
            String label=android.text.TextUtils.isEmpty(ssid)?"Изменить":ssid;
            runOnUiThread(()->{
                if(request==nameRead && !isDestroyed() && page==VEHICLE)carName.setText(label+"  ›");
            });
        },"car-name-label").start();
    }

    private void editCarNetwork() {
        if(saving || LocalWifiService.isBusy() || installingInternet || InternetSession.active(this)
                || (releases!=null && releases.installing)) {
            Toast.makeText(this,"Дождитесь завершения операции и вернитесь к сети CarPlay.",Toast.LENGTH_LONG).show();
            return;
        }
        withReceiver(()->{
            if((page==0 && pendingMode==2) || InternetSession.active(this) || saving || LocalWifiService.isBusy())return;
            open(new Intent().setClassName("dev.fio.livi","dev.fio.livi.CarHotspotEditor").putExtra("rename_car",page==VEHICLE),
                    "Не удалось открыть настройки точки ГУ. Проверьте обновление приёмника.");
        },error->{
            NyanDialog dialog=new NyanDialog(this,"Приёмник не обновлён",
                    error+". Если измените сеть в Android, после обновления заново откройте «Имя машины» для синхронизации и настройки Bluetooth.");
            dialog.action("Закрыть",false,dialog::dismiss);
            dialog.action("Открыть Android",true,()->{
                dialog.dismiss();
                open(new Intent("com.android.settings.WIFI_TETHER_SETTINGS").setPackage("com.android.settings"),
                        "Настройки точки ГУ недоступны на этой прошивке.");
            });
            dialog.show();
        });
    }

    private void editPhoneNetwork(){
        withReceiver(()->{
            if(pendingMode==2)open(new Intent().setClassName("dev.fio.livi","dev.fio.livi.PhoneJoin")
                    .putExtra("edit_profile",true));
        });
    }

    // Settings can open before MainActivity checks for a receiver update.
    private void withReceiver(Runnable ready){
        withReceiver(ready,error->Toast.makeText(this,error,Toast.LENGTH_LONG).show());
    }

    private void withReceiver(Runnable ready,java.util.function.Consumer<String> failed){
        if(installingInternet)return;
        int origin=page;
        installingInternet=true;
        if(origin==INTERNET)refreshInternet();
        ReceiverInstaller.ensure(this,error->{
            installingInternet=false;
            if(!settingsActive || isFinishing() || isDestroyed())return;
            if(page==INTERNET)refreshInternet();
            if(page!=origin)return;
            if(error!=null)failed.accept(error);
            else ready.run();
        });
    }

    static boolean saveMode(SharedPreferences prefs,int target) {
        boolean phone=prefs.getBoolean("iphone_hotspot_test",false);
        boolean local=prefs.getBoolean("local_wifi",true);
        if(prefs.edit().putBoolean("iphone_hotspot_test",target==2).putBoolean("local_wifi",target==1).commit())return true;
        // A failed commit also updates the in-memory map. Restore both so Retry actually writes.
        prefs.edit().putBoolean("iphone_hotspot_test",phone).putBoolean("local_wifi",local).apply();
        return false;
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
            boolean saved=target==selectedMode() || saveMode(prefs,target);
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
        if(modeControls.isEnabled()==held)setControlsEnabled(modeControls,!held);
        carOptions.setVisibility(!held && pendingMode!=2?View.VISIBLE:View.GONE);
        setControlsEnabled(carOptions,!held && !busy && !installingInternet);
        carOptions.setAlpha(carOptions.isEnabled()?1f:.55f);
        if(held) {
            putText(connectionTitle,"CarPlay приостановлен");
            connectionTitle.setTextColor(WHITE);
            putText(connectionDetail,"Интернет через точку iPhone · обычный режим сохранён");
            putText(applyButton,"Сначала вернитесь в CarPlay");
            applyButton.setEnabled(false);
            phoneOptions.setVisibility(View.GONE);
            putText(networkWarning,"Вернуться в CarPlay можно в разделе «Интернет с iPhone».");
            return;
        }
        int saved=selectedMode();
        NetworkUi state=NetworkUi.view(pendingMode,saved,LocalWifiService.checkedBand(this),
                LocalWifiService.phase(this),busy,ap,LocalWifiService.last(this));
        phoneOptions.setVisibility(pendingMode==2?View.VISIBLE:View.GONE);
        boolean waiting=!observed && !busy;
        boolean enabled=!waiting && state.enabled;
        applyButton.setVisibility(state.good && !waiting?View.GONE:View.VISIBLE);
        putText(applyButton,waiting?"Проверяем…":state.button);
        if(applyButton.isEnabled()!=enabled)applyButton.setEnabled(enabled);
        putText(connectionTitle,waiting?"Проверяем сеть…":state.title);
        int color=waiting || busy?WHITE:state.good?Glass.ACCENT:state.enabled && pendingMode!=saved?GOLD:WHITE;
        if(connectionTitle.getCurrentTextColor()!=color) connectionTitle.setTextColor(color);
        putText(connectionDetail,waiting?"Сохранено · "+NetworkUi.name(saved):state.detail);
        boolean warn=enabled && ap && (pendingMode!=saved || saved!=2);
        String hint=warn?"При переключении устройства временно потеряют связь.":
                pendingMode==2?"ГУ подключится к сети iPhone.":
                pendingMode==1?"Регион для 5 ГГц — RU. Изменение имени или пароля прервёт соединение.":
                "Изменение имени или пароля прервёт соединение с точкой ГУ.";
        putText(networkWarning,hint);
    }

    private SpectrumPanel spectrum;
    private LinearLayout tonePanel;
    private boolean proChoice;
    private LinearLayout eqTrack;
    private StockEqEditor stockEq;
    private BluetoothEqEditor bluetoothEq;
    private CabinPanel cabin;
    private LinearLayout sonyTrack,sourceTrack;
    private TextView sonyStatus;

    private void enableTrack(LinearLayout track,boolean enabled){
        if(track==null)return;
        track.setAlpha(enabled?1f:.58f);
        setControlsEnabled(track,enabled);
    }

    void allowEqSwitch(boolean enabled){
        enableTrack(eqTrack,enabled);
        enableTrack(sourceTrack,enabled);
        enableTrack(sonyTrack,enabled);
        if(cabin!=null)cabin.allow(enabled);
    }

    private void chooseEq(int index){
        boolean pro=index==1;
        if(proChoice==pro)return;
        proChoice=pro;
        if(pro)bluetoothEq.turnOn();
        else BluetoothEqService.disable(this);
        showEq();
    }

    private void showEq(){
        if(eqTrack==null)return;
        stockEq.body.setVisibility(proChoice?View.GONE:View.VISIBLE);
        bluetoothEq.body.setVisibility(proChoice?View.VISIBLE:View.GONE);
        if(proChoice){
            stockEq.pause();
            bluetoothEq.refresh();
        }else if(settingsActive)stockEq.resume();
        refreshSony();
        if(settingsActive && cabin!=null)eqVisibilityAfterLayout();
    }

    private LinearLayout panel(LinearLayout rows){
        LinearLayout panel=box(true);
        panel.setBackground(new Glass(screen,Glass.Style.PANEL));
        panel.setPadding(px(25),0,px(25),px(20));
        add(rows,panel,-1,8);
        return panel;
    }

    private LinearLayout column(LinearLayout columns){
        LinearLayout rows=box(true);
        rows.setGravity(Gravity.TOP);
        rows.setPadding(px(28),0,px(28),px(22));
        columns.addView(rows,new LinearLayout.LayoutParams(0,-2,1));
        return rows;
    }

    private void sound() {
        LinearLayout rows=list;
        equalizer();
        LinearLayout columns=box(false);
        columns.setBackground(new Glass(screen,Glass.Style.PANEL));
        columns.setGravity(Gravity.TOP);
        add(rows,columns,-1,12);
        list=column(columns);
        sourceControls();
        section("При запуске","nav_display");
        toggle("Запускать музыку iPhone","bt_on_open",false);
        toggle("Открывать CarPlay","boot",true);
        raceMusic();
        View line=new View(this);
        line.setBackgroundColor(Glass.DIVIDER);
        columns.addView(line,Math.max(1,px(1)),-1);
        list=column(columns);
        cabinSound();
        list=rows;
        pages[1].scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->soundVisibility());
        showEq();
    }

    private LinearLayout pageHeader(Tab tab,String name){
        LinearLayout top=box(false);
        top.setBackground(new Glass(screen,Glass.Style.HEADER));
        top.setPadding(px(21),0,px(13),0);
        ImageView art=screen.artwork(tab.art,px(93),px(66));
        art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        top.addView(art,px(93),px(66));
        TextView title=CarMenu.heading(screen,name);
        title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        title.setPadding(px(18),0,px(8),0);
        title.setMaxLines(1);
        title.setAutoSizeTextTypeUniformWithConfiguration(px(24),px(32),1,android.util.TypedValue.COMPLEX_UNIT_PX);
        top.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        return top;
    }

    private void equalizer(){
        LinearLayout top=pageHeader(TABS[1],"Эквалайзер");
        proChoice=BluetoothEqService.enabled(this);
        eqTrack=optionTrack(new String[]{"Штатный · 3 полосы","Purragan · 10 полос"},proChoice?1:0,this::chooseEq,false);
        for(int i=0;i<2;i++)((TextView)eqTrack.getChildAt(i)).setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(20));
        eqTrack.setPadding(px(5),px(5),px(5),px(5));
        boolean wide=getResources().getDisplayMetrics().widthPixels>px(1344);
        top.addView(eqTrack,px(wide?492:452),px(61));
        add(list,top,84,0);
        stockEq=new StockEqEditor(this,screen);
        bluetoothEq=new BluetoothEqEditor(this,screen);
        spectrum=new SpectrumPanel(this,bluetoothEq,prefs);
        bluetoothEq.curve.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->soundVisibility());
        add(list,stockEq.body,-1,8);
        add(list,bluetoothEq.body,-1,8);
    }

    private void cabinSound(){
        section("Режим Sony","nav_audio");
        ProEq.Mode[] modes=ProEq.Mode.values();
        String[] names=new String[modes.length+1];
        names[0]="Авто";
        int selectedMode=0;
        for(int i=0;i<modes.length;i++){
            names[i+1]=modes[i].label;
            if(modes[i].code==ProfileDsp.manual(this))selectedMode=i+1;
        }
        sonyTrack=optionTrack(names,selectedMode,i->{
            ProfileDsp.choose(this,i==0?0:modes[i-1].code);
            if(!proChoice)stockEq.refreshDsp();
            refreshSony();
        },false);
        for(int i=0;i<names.length;i++)
            ((TextView)sonyTrack.getChildAt(i)).setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(20));
        add(list,sonyTrack,64,10);
        sonyStatus=text("",19,Glass.SECONDARY);
        add(list,sonyStatus,-1,8);
        LinearLayout right=list;
        tonePanel=box(true);
        add(right,tonePanel,-1,0);
        list=tonePanel;
        toggle("Тонкомпенсация для 10 полос",BluetoothEqService.TONE,true);
        list=right;
        cabin=new CabinPanel(this,screen);
        add(list,cabin.body,-1,12);

    }

    void showSource(){
        SettingsPage sound=pages[1];
        Rect target=new Rect();
        sourceTrack.getDrawingRect(target);
        sound.rows.offsetDescendantRectToMyCoords(sourceTrack,target);
        sound.scroll.smoothScrollTo(0,target.top-px(60));
    }

    void openSoundPermissions(){
        open(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:"+getPackageName())),"Откройте настройки доступа Purragan");
    }

    private void sourceControls(){
        section("Звук с iPhone","nav_phone");
        String route=audioRoute(this);
        int selected=HYBRID.equals(route)?1:WIFI_AUDIO.equals(route)?2:0;
        String[] hints={"Музыка и голос по Bluetooth.",
                "Музыка по Bluetooth. Микрофон CarPlay, если его выберет iPhone.",
                "Для музыки по Wi-Fi доступны 3 полосы. Настройки Bluetooth сохранятся."};
        TextView hint=text(hints[selected],21,Glass.SECONDARY);
        sourceTrack=optionTrack(new String[]{"Bluetooth","Гибрид","CarPlay по Wi-Fi"},selected,i->{
            prefs.edit().putBoolean("wifi_audio",i==2).putBoolean("carplay_voice",i==1).apply();
            BluetoothEqService.sync(this,false,"Смена источника");
            bluetoothEq.refresh();
            soundVisibility();
            hint.setText(hints[i]+" Применится при возврате в CarPlay.");
            refreshSony();
        },false);
        add(list,sourceTrack,68,6);
        add(list,hint,-1,8);
    }

    private void eqVisibilityAfterLayout(){
        if(!proChoice)spectrum.refresh(false);
        cabin.body.post(this::soundVisibility);
    }

    private void soundVisibility(){
        if(!settingsActive || page!=1 || cabin==null)return;
        cabin.resumeIfVisible();
        spectrum.refresh(proChoice && hasWindowFocus());
    }

    private void refreshSony(){
        if(sonyStatus==null)return;
        tonePanel.setVisibility(proChoice?View.VISIBLE:View.GONE);
        boolean auto=ProfileDsp.manual(this)==0;
        ProEq profile=BluetoothEqService.effective(this);
        String effect=auto?(profile==null || profile.mode==null?"Режим задаёт ГУ":
                profile.mode.label+" по профилю «"+profile.name()+"»"):
                "Один режим для 3 и 10 полос";
        String note=ProfileDsp.label();
        putText(sonyStatus,note.isEmpty()?effect:effect+"   ·   "+note);
        sonyStatus.setTextColor(ProfileDsp.confirmed()?Glass.ACCENT:Glass.SECONDARY);
    }

    private void raceHeading(){
        LinearLayout banner=box(false);
        banner.addView(text("Super Race",27,WHITE),new LinearLayout.LayoutParams(0,-1,1));
        banner.addView(screen.artwork("purr_race",px(105),px(92)),px(105),px(92));
        add(list,banner,92,8);
    }

    private void vehicle() {
        raceHeading();
        toggle("Свой экран Super Race",SuperRaceService.KEY,true);
        toggle("Звуковой эффект Super Race","super_race_sound",true);
        raceStatus=note(SuperRaceService.label());

        section("Super Purr");
        toggle("Включать Launch Control при входе в Super Purr",getSharedPreferences("sprint",MODE_PRIVATE),LaunchSession.AUTO,false);
        note("Только на закрытой трассе. Если Purragan включит режим, при выходе он запросит выключение.");

    }

    private static final int MIC_PERMISSION=71;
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
    private int micOrigin=-1;

    private void enterMic() {
        boolean normal=micOrigin<0;
        btPanel.setVisibility(normal?View.VISIBLE:View.GONE);
        pages[MIC].other.setVisibility(normal?View.VISIBLE:View.GONE);
        mixerPanel.setVisibility(normal?View.GONE:View.VISIBLE);
        if(!settingsActive)return;
        if(!normal){readMic();return;}
        HfpGainService.sync(this);
        if(hfp==null)hfp=new HfpMic(this,state->{
            putText(gainNote,HfpGainService.label(this));
            putText(dspNote,HfpDsp.label());
            putText(hfpTitle,state);
        });
    }
    private void checkMic(){
        if(page==MIC)leaveMic();
        micOrigin=page;
        page=MIC;
        render();
        pages[MIC].scroll.scrollTo(0,0);
    }

    private void closeMicCheck(){
        leaveMic();
        page=micOrigin;
        micOrigin=-1;
        render();
    }

    private void microphone() {
        LinearLayout outer=list;
        btPanel=box(true);
        mixerPanel=box(true);
        add(outer,btPanel,-1,0);
        add(outer,mixerPanel,-1,0);
        list=btPanel;
        section("Bluetooth и помощник");
        toggle("Автоусиление микрофона",HfpGainService.KEY,true);
        note("Bluetooth · с +24 до +30 дБ при разговоре. Помощник · до +6 дБ для тихой речи.");
        micDspControls();
        list=pages[MIC].right;
        section("Общий профиль голоса");
        slider(new String[]{"Штатная","Эхоподавление","Направленная запись"},HfpDsp.choice(this),i->{
            prefs.edit().putInt(HfpDsp.KEY,i).apply();
            HfpGainService.sync(this);
        });
        dspNote=note(HfpDsp.label());
        row("Проверить микрофон","Открыть  ›",this::checkMic);
        section("Состояние Bluetooth");
        hfpTitle=note("Проверяем Bluetooth…");
        gainNote=note(HfpGainService.label(this));
        list=mixerPanel;
        row("Диагностика микрофона","Закрыть",this::closeMicCheck);
        mixerControls();
        list=outer;
        enterMic();
    }

    private TextView mcuStatus;
    private LinearLayout meters;
    private Switch attenuate,pause;
    private TextView voiceLevelHint;
    private void setMusicMode(boolean paused,boolean duck){
        int current=VoiceService.duckPercent(this);
        SharedPreferences.Editor edit=prefs.edit().putBoolean(VoiceService.PAUSE,paused);
        if(current>0)edit.putInt(VoiceService.DUCK_LAST,current);
        int last=current>0?current:prefs.getInt(VoiceService.DUCK_LAST,VoiceService.DEFAULT_DUCK);
        edit.putInt(VoiceService.DUCK,duck?last:0).apply();
        refreshVoiceLevels();
    }

    private void voiceVolume(){
        slider(new String[]{"Общий уровень","Отдельные уровни ГУ"},prefs.getBoolean(VoiceService.ABSOLUTE,false)?1:0,i->{
            prefs.edit().putBoolean(VoiceService.ABSOLUTE,i==1).apply();
            refreshVoiceLevels();
        });
        meters=box(false);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,0,1);
        size.topMargin=px(26);
        list.addView(meters,size);
    }

    private VoiceFader fader(String title,String key,int from,int to,int initial){
        VoiceFader fader=new VoiceFader(screen,title,from,to,initial,n->{
            if(n==prefs.getInt(key,initial))return;
            if(key.equals(VoiceService.DUCK) && n==0)setMusicMode(false,false);
            else prefs.edit().putInt(key,n).apply();
        });
        meters.addView(fader,new LinearLayout.LayoutParams(0,-1,1));
        return fader;
    }

    void voiceDucking(){
        attenuate=new Switch(this);
        pause=new Switch(this);
        switchRow("Приглушать музыку",false,attenuate).setOnClickListener(v->
                setMusicMode(false,!attenuate.isChecked()));
        switchRow("Ставить музыку на паузу",false,pause).setOnClickListener(v->
                setMusicMode(!pause.isChecked(),false));
        toggle("Озвучивать уточнения",VoiceService.SPEECH,true);
        toggle("Сигнал при выполнении",VoiceService.SOUND,true);
        voiceLevelHint=note("");
        refreshVoiceLevels();
    }

    private void musicSwitch(Switch control,String title,boolean on){
        control.setChecked(on);
        ((View)control.getParent()).setContentDescription(title+(on?", включено":", выключено"));
    }

    private void refreshVoiceLevels(){
        boolean fixed=prefs.getBoolean(VoiceService.ABSOLUTE,false);
        boolean paused=prefs.getBoolean(VoiceService.PAUSE,false);
        int amount=VoiceService.duckPercent(this);
        boolean active=!paused && amount>0;
        musicSwitch(attenuate,"Приглушать музыку",active);
        musicSwitch(pause,"Ставить музыку на паузу",paused);
        meters.removeAllViews();
        if(fixed){
            fader("Голос",VoiceService.SPEECH_LEVEL,VoiceService.VR_MIN,VoiceService.VR_MAX,VoiceService.step(this,VoiceService.SPEECH_LEVEL));
            fader("Сигнал",VoiceService.PING_LEVEL,VoiceService.VR_MIN,VoiceService.VR_MAX,VoiceService.step(this,VoiceService.PING_LEVEL));
        }else{
            fader("Голос и сигнал",VoiceService.VOLUME,0,100,VoiceService.volume(this));
            VoiceService.volumeNotice="";
        }
        VoiceFader duck=fader("Приглушение",VoiceService.DUCK,0,100,active?amount:0);
        duck.setEnabled(active);
        duck.setAlpha(active?1f:.38f);
        voiceLevelHint.setText(fixed?
                "На время ответа ГУ переключает громкость для голоса и сигнала, затем возвращает прежний уровень.":
                "Громкость голоса и сигнала зависит от уровня речи на ГУ.");
    }

    private GainSlider mcuSlider;

    private void micDspControls(){
        section("Общий уровень DSP");
        mcuStatus=note(MicGainMemory.label(this));
        mcuSlider=new GainSlider(screen,"Уровень",0,MicGain.MAX,n->{
            if(n!=MicGainMemory.wanted(this))MicGainMemory.choose(this,n);
            refreshMicDsp();
        });
        add(list,mcuSlider,84,8);
        refreshMicDsp();
    }

    private void refreshMicDsp(){
        if(mcuSlider==null)return;
        putText(mcuStatus,MicGainMemory.label(this));
        if(!mcuSlider.isDragging())mcuSlider.show(MicGainMemory.wanted(this),true);
    }

    private boolean reserveMeter;
    private void mixerControls() {

        note("Уровень до усиления. MIC используется при первой попытке, VR при повторе без распознанной речи.");
        slider(new String[]{"Основной · MIC","Резервный · VR"},reserveMeter?1:0,i->{
            stopMeter();
            reserveMeter=i==1;
            micLevel.setText("Нет замера");
        });
        micLevel=row("Уровень на ГУ","Нет замера",this::toggleMeter);
        micBar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        micBar.setMax(72);
        micBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Glass.ACCENT));
        add(list,micBar,18,4);
        micStart=Glass.button(screen,"Измерить  ·  15 с",false,this::toggleMeter);
        add(list,micStart,68,6);
        slider(MicControls.LABELS,micChannel,i->{micChannel=i;showMic();});
        micTitle=note("");
        micValues=box(true);
        add(list,micValues,-1,0);
        micState=note("Читаем параметры ГУ…");
        LinearLayout actions=box(false);
        micUndo=Glass.button(screen,"Вернуть",false,()->changeMic(originalMic[micChannel]));
        micApply=Glass.button(screen,"Обновить",true,()->{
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
        micApply.setAlpha(micBusy?.5f:1f);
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
        meter=new MicMeter(this,reserveMeter,(left,right,clip,end)->runOnUiThread(()->{
            if(id!=meterId)return;
            if(end!=null) {
                stopMeter();
                micLevel.setText(end);
            } else {
                int db=right==null?left:Math.max(left,right);
                micBar.setProgress(Math.max(0,72+db));
                String levels=right==null?"Моно "+left:"L "+left+"   R "+right;
                micLevel.setText((clip?"Пик · ":"")+levels+" дБFS");
            }
        }));
        new Thread(meter,"nyan-mic-level").start();
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] grants) {
        super.onRequestPermissionsResult(code,names,grants);
        if(code==VoiceSettings.PERMISSION){
            if(assistant!=null && page==VOICE)assistant.permissionResult();
            return;
        }
        if(code==SpectrumPanel.PERMISSION){
            if(spectrum!=null)spectrum.permissionResult();
            return;
        }
        if(code!=MIC_PERMISSION || page!=MIC)return;
        if(grants.length>0 && grants[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)
            screen.post(()->{if(settingsActive && page==MIC && micOrigin>=0 && meter==null)toggleMeter();});
        else micLevel.setText("Нет доступа к микрофону");
    }

    private void display() {
        section("Панель приложений","nav_display");
        DockPreview preview=new DockPreview(screen,dock);
        add(list,preview,205,12);
        slider(new String[]{"Авто","Слева","Снизу"},dock-1,i->{
            dock=i+1;
            prefs.edit().putInt("dock",dock).apply();
            preview.dock(dock);
        });
        section("Частота кадров");
        slider(new String[]{"30 кадр/с","60 кадр/с"},fps==30?0:1,i->{
            fps=i==0?30:60;
            prefs.edit().putInt("fps",fps).apply();
        });
        note("Изменения вступят в силу при следующем открытии CarPlay.");
    }

    private int diagnosticsScroll;
    private void resetDiagnostics() {
        if(pages[3]!=null) {
            diagnosticsScroll=pages[3].scroll.getScrollY();
            content.removeView(pages[3]);
            pages[3]=null;
        }
        if(page==3)render();
    }

    private void raceMusic(){
        section("Super Race","nav_car");
        String choice=BluetoothEqService.raceChoice(this);
        ProEq selected=ProEq.race(choice,BluetoothEqService.raceCustom(this));
        TextView value=row("Профиль эквалайзера",selected==null?"Без смены":selected.name(),()->{});
        ((View)value.getParent()).setOnClickListener(v->new RaceEditor(value).show());
    }

    private final class RaceEditor {
        final TextView label;
        final ProEq.Profile[] presets=ProEq.Profile.values();
        final int custom=presets.length+1;
        final String[] names=new String[custom+1],keys=new String[custom+1];
        final LinearLayout body=box(true),track;
        final ProEq original;
        ProEq draft;
        int choice;
        final EqCurve curve=new EqCurve(screen,true,this::change);

        RaceEditor(TextView label){
            this.label=label;
            names[0]="Без смены";keys[0]="";
            for(int i=0;i<presets.length;i++){
                names[i+1]=presets[i].label;
                keys[i+1]=presets[i].name();
            }
            names[custom]="Свой";keys[custom]="CUSTOM";
            String key=BluetoothEqService.raceChoice(PlaySettings.this);
            for(int i=1;i<=custom;i++)if(keys[i].equals(key))choice=i;
            ProEq saved=BluetoothEqService.raceCustom(PlaySettings.this);
            original=saved==null?ProEq.Profile.PURR.eq:saved;
            draft=original;
            track=optionTrack(names,choice,this::pick,false);
            ((LinearLayout.LayoutParams)track.getChildAt(1).getLayoutParams()).weight=1.85f;
            for(int i=0;i<=custom;i++)((TextView)track.getChildAt(i)).setAutoSizeTextTypeUniformWithConfiguration(
                    px(13),px(20),1,android.util.TypedValue.COMPLEX_UNIT_PX);
            add(body,track,65,10);
            body.addView(curve,new LinearLayout.LayoutParams(-1,0,1));
            pick(choice);
        }
        ProEq selected(){return choice==custom?draft:choice==0?ProEq.Profile.PURR.eq:presets[choice-1].eq;}
        void pick(int index){
            choice=index;
            for(int i=0;i<=custom;i++)Glass.select(screen,(TextView)track.getChildAt(i),i==index);
            curve.levels(selected().steps(),true);
        }
        void change(int band,int value){
            ProEq base=selected();
            int[] steps=base.steps();
            steps[band]=value;
            draft=new ProEq(base.mode,steps);
            pick(custom);
        }
        void show(){
            NyanDialog dialog=new NyanDialog(PlaySettings.this,"Super Race · 10 полос","",body);
            dialog.action("Сбросить правки",false,()->{draft=original;pick(custom);});
            dialog.action("Отмена",false,dialog::dismiss);
            dialog.action("Сохранить",true,()->{
                BluetoothEqService.chooseRace(PlaySettings.this,keys[choice],draft);
                label.setText(names[choice]);
                bluetoothEq.refresh();
                dialog.dismiss();
            });
            dialog.setOnShowListener(d->dialog.getWindow().setLayout(
                    Math.min(px(1460),screen.getWidth()-px(32)),screen.getHeight()-px(24)));
            dialog.show();
        }
    }

    private void audioCheck(){
        row("Диагностика звука","Проверить без изменений",()->AudioCheck.show(this));
    }

    private TextView clockStatus,zoneChoice;

    private void chooseZone(){
        background.post(()->{
            java.util.TreeMap<Integer,java.util.List<String>> groups=zoneGroups();
            screen.post(()->{
                if(settingsActive && page==3 && !isFinishing() && !isDestroyed())showZones(groups);
            });
        });
    }

    private static java.util.TreeMap<Integer,java.util.List<String>> zoneGroups(){
        java.util.TreeMap<Integer,java.util.List<String>> groups=new java.util.TreeMap<>();
        long now=System.currentTimeMillis();
        for(String id:java.util.TimeZone.getAvailableIDs()){
            int minutes=java.util.TimeZone.getTimeZone(id).getOffset(now)/60000;
            groups.computeIfAbsent(minutes,k->new java.util.ArrayList<>()).add(id);
        }
        return groups;
    }

    private void showZones(java.util.TreeMap<Integer,java.util.List<String>> groups){
        java.util.List<String> labels=new java.util.ArrayList<>();
        labels.add("Системный · не восстанавливать");
        for(int minutes:groups.keySet())labels.add(ClockPolicy.offset(minutes));
        java.util.List<java.util.List<String>> regions=new java.util.ArrayList<>(groups.values());
        new android.app.AlertDialog.Builder(this).setTitle("Часовой пояс ГУ")
                .setItems(labels.toArray(new String[0]),(dialog,index)->{
                    if(index==0){setZone("");return;}
                    java.util.List<String> ids=regions.get(index-1);
                    java.util.Collections.sort(ids);
                    new android.app.AlertDialog.Builder(this).setTitle("Регион · "+labels.get(index))
                            .setItems(ids.toArray(new String[0]),(d,i)->setZone(ids.get(i))).show();
                }).show();
    }

    private void setZone(String id){
        CarClock.select(this,id);
        zoneChoice.setText(id.isEmpty()?"Системный  ›":id+"  ›");
        clockStatus.setText(CarClock.report(this));
    }

    private void diagnostics() {
        section("Время CarPlay");
        String zone=CarClock.selected(this);
        zoneChoice=row("Часовой пояс ГУ",zone.isEmpty()?"Системный  ›":zone+"  ›",this::chooseZone);
        clockStatus=note(CarClock.report(this));
        note("При подключении сверяем часы с iPhone. Выбранный регион восстанавливаем при сбросе.");
        section("Звук","nav_audio");
        audioCheck();
        row("Кнопки громкости на руле","Службы Android  ›",()->open(
                new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        row("Микрофон","Проверить  ›",this::checkMic);
        wifiStatus=note("При запуске ГУ · "+LocalWifiService.bootStatus(this));
        row(phoneHotspotTest(this)?"Сеть iPhone и пароль":"Проверить сеть",
                phoneHotspotTest(this)?"Открыть  ›":"Обновить  ›",()->{
            if(phoneHotspotTest(this)) {
                withReceiver(()->open(new Intent().setClassName("dev.fio.livi","dev.fio.livi.PhoneJoin")
                        .putExtra("edit_profile",true)));
                return;
            }
            page=0;
            observed=false;
            checkNeeded=false;
            render();
            background.post(()->LocalWifiService.refreshState(getApplicationContext()));
        });
        row("Настройки Wi-Fi на ГУ","Android  ›",()->{
            if(phoneHotspotTest(this))open(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
                    .setPackage("com.android.settings"),"Настройки Wi-Fi недоступны на этой прошивке.");
            else editCarNetwork();
        });
        list=pages[3].right;
        section("Подключение к ГУ");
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
                open(receiverOptions(this,new Intent().setClassName("dev.fio.livi","dev.fio.livi.LiviActivity")
                    .putExtra("original_ui",true)).putExtra("iphone_hotspot_test",phoneHotspotTest(this)));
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
        VoiceService.sync(this);
        if(page==VOICE)assistant.resume();
        if(page==VEHICLE){seats.resume();readCarName();}
        if(page==1)showEq();
        if(page==5){voiceUpdates.refresh();releases.resume();}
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
                putText(clockStatus,CarClock.report(PlaySettings.this));
                putText(wifiStatus,"При запуске ГУ · "+LocalWifiService.bootStatus(PlaySettings.this));
            }
            if(page==VEHICLE){
                putText(raceStatus,SuperRaceService.label());
                putText(isgStatus,IsgMemory.label());
                seats.refresh();
            }
            if(page==MIC && micOrigin<0){
                refreshMicDsp();
                putText(dspNote,HfpDsp.label());
                putText(gainNote,HfpGainService.label(PlaySettings.this));
            }
            if(page==1){
                if(proChoice)bluetoothEq.refresh();
                else stockEq.refreshDsp();
                spectrum.refresh(proChoice && hasWindowFocus());
                refreshSony();
            }
            if(page==VOICE)assistant.refresh();
            if(page==5)voiceUpdates.refresh();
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
        if(spectrum!=null)spectrum.refresh(false);
        if(releases!=null)releases.close();
        if(stockEq!=null)stockEq.destroy();
        if(cabin!=null)cabin.destroy();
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
            .setMessage("Введите пароль ADB shell магнитолы. После успешной настройки Purragan сохранит его на этом ГУ для автозапуска точки.").setView(field)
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
        if(seats!=null)seats.pause();
        if(spectrum!=null)spectrum.refresh(false);
        if(stockEq!=null)stockEq.pause();
        if(cabin!=null)cabin.pause();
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
        if(page==MIC && micOrigin>=0){closeMicCheck();return;}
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
                    || source.getIntExtra("dock",panel(0))!=panel(saved.getInt("dock",0))
                    || source.getIntExtra("fps",frameRate(0))!=frameRate(saved.getInt("fps",0))) {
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
