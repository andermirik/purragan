package dev.univ.nyanplay;

final class MicControls {
    static final String[] LABELS={"Усиление 1","Усиление 2","Вход 1","Каналы 1 и 2"};
    static final String[] GAIN={"0","+6","+12","+18","+24","+30"};
    static final String[] INPUT={"ADC1","ADC2","ADC3","ADC4"};
    static final String[] PAIR={"Без подмены","Через ADC2"};
    static final String[][] OPTIONS={GAIN,GAIN,INPUT,PAIR};
    static final String HEADER="(\n# nyan-mic\n";
    private static final String[] KEYS={"Audio_PGA1_Setting","Audio_PGA2_Setting",
            "Audio_MicSource1_Setting","capture_use_adc2_for_ch1_ch2"};
    private static final String[] STATES={"0Db","6Db","12Db","18Db","24Db","30Db","ADC1","ADC2","ADC3","ADC4","Off","On"};
    private static final int[] OFFSET={0,0,6,10};

    // Each write targets one known enum. Compare before writing and read the complete snapshot afterwards.
    static String command(int ch,int expected,int value) {
        StringBuilder s=new StringBuilder(HEADER+"status=ok\n");
        if(ch!=-1) {
            if(ch<0 || ch>=KEYS.length || expected<0 || expected>=OPTIONS[ch].length ||
                    value<0 || value>=OPTIONS[ch].length || expected==value) throw new IllegalArgumentException();
            String key=KEYS[ch];
            String old=STATES[OFFSET[ch]+expected];
            s.append("case \"$(tinymix ").append(key).append(") \" in *' >").append(old)
             .append(" '*) tinymix ").append(key).append(" ").append(value)
             .append(" || status=error;; *) status=stale;; esac\n");
        }
        s.append("values=$(tinymix | awk '");
        for(int i=0;i<KEYS.length;i++) {
            s.append("$2==\"ENUM\" && $3==1 && $4==\"").append(KEYS[i]).append("\" {a[").append(i).append("]=$5} ");
        }
        return s.append("END {print a[0],a[1],a[2],a[3]}')\nprintf '\\nNYAN_MIC %s %s\\n' \"$status\" \"$values\"\n)\nexit\n").toString();
    }

    // UNI-V Tech. Device numbers and the two enum layouts were checked on the car.
    // Return a bit per channel changed here. Never undo an existing +30 dB.
    static String gainCommand(boolean opening,int owned,boolean disabling) {
        if(owned<0 || owned>3)throw new IllegalArgumentException();
        StringBuilder s=new StringBuilder(HEADER);
        s.append("active() { grep -q '^state: *RUNNING' /proc/asound/card0/pcm27c/sub0/status && grep -q '^state: *RUNNING' /proc/asound/card0/pcm28p/sub0/status; }\n")
         .append("pga() { tinymix \"$1\" | sed -n 's/.*>\\([0-9]*Db\\).*/\\1/p'; }\n")
         .append("mask=").append(owned).append("\nstatus=ok\n");
        if(opening) {
            s.append("if ! active; then status=idle; else\n")
             .append("if ! tinymix Speech_Mic_Mute | grep -q ' Off$'; then status=mute; fi\n")
             .append("case \"$(pga ").append(KEYS[0]).append(") $(pga ").append(KEYS[1])
             .append(")\" in '24Db 24Db'|'30Db 24Db'|'24Db 30Db'|'30Db 30Db') :;; *) status=other;; esac\n");
            for(int i=0;i<2;i++) {
                String k=KEYS[i];
                s.append("if [ \"$status\" = ok ]; then if active; then case $(pga ").append(k)
                 .append(") in 30Db) :;; 24Db) tinymix ").append(k)
                 .append(" 5 && [ \"$(pga ").append(k).append(")\" = 30Db ] && mask=$((mask | ")
                 .append(1<<i).append(")) || status=fail;; *) status=other;; esac; else status=fail; fi; fi\n");
            }
            s.append("if [ \"$status\" = ok ]; then sleep 0.18; active && [ \"$(pga ").append(KEYS[0])
             .append(") $(pga ").append(KEYS[1]).append(")\" = '30Db 30Db' ] || status=fail; fi\nfi\n");
        }
        if(opening)s.append("if [ \"$status\" != ok ]; then\n");
        else if(!disabling)s.append("if active; then status=busy; else\n");
        for(int i=0;i<2;i++) {
            int bit=1<<i;
            String k=KEYS[i];
            s.append("if [ $((mask & ").append(bit).append(")) != 0 ]; then case $(pga ").append(k)
             .append(") in 30Db) tinymix ").append(k).append(" 4 && [ \"$(pga ").append(k)
             .append(")\" = 24Db ] && mask=$((mask - ").append(bit)
             .append(")) || status=fail;; '') status=fail;; *) mask=$((mask - ").append(bit).append("));; esac; fi\n");
        }
        if(opening || !disabling)s.append("fi\n");
        return s.append("printf '\\nNYAN_MIC gain %s %s\\n' \"$status\" \"$mask\"\n)\nexit\n").toString();
    }

    static int[] parse(String result) {
        String[] parts=result.split(" ",-1);
        if(parts.length!=6 || !"NYAN_MIC".equals(parts[0]) || !parts[1].matches("ok|error|stale")) return null;
        int[] values=new int[4];
        for(int i=0;i<values.length;i++) {
            int j=0;
            while(j<OPTIONS[i].length && !STATES[OFFSET[i]+j].equals(parts[2+i])) j++;
            if(j==OPTIONS[i].length)return null;
            values[i]=j;
        }
        return values;
    }
}
