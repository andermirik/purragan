package dev.univ.nyanplay;

import android.graphics.*;
import android.view.View;
import dev.univ.nyanui.NyanHome;

final class DockPreview extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private int side;
    DockPreview(NyanHome screen,int side){
        super(screen.getContext());
        this.side=side;
        setBackground(new Glass(screen,Glass.Style.PLOT));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    void dock(int side){this.side=side;invalidate();}
    private void tile(Canvas c,float x,float y,float w,float h,int color){
        paint.setColor(color);
        c.drawRoundRect(x,y,x+w,y+h,9,9,paint);
    }
    @Override protected void onDraw(Canvas c){
        c.save();
        c.scale(getWidth()/560f,getHeight()/210f);
        boolean bottom=side==3;
        float x=bottom?12:65,h=bottom?142:186;
        tile(c,x,12,343-x,h,0xff33494b);
        tile(c,354,12,194,h*.43f,0xff38393e);
        tile(c,354,22+h*.43f,194,h*.57f-10,0xff483a40);
        tile(c,370,28,143,9,0xffaaaaaf);
        tile(c,370,46,87,7,0xff88888f);
        tile(c,370,36+h*.43f,43,43,0xffbc8166);
        tile(c,425,42+h*.43f,98,8,0xffdddddf);
        tile(c,425,60+h*.43f,54,6,0xff99999f);
        paint.setStrokeWidth(9);
        paint.setColor(0xff567174);
        c.drawLine(x+55,12,x+140,h+12,paint);
        c.drawLine(x,90,343,34,paint);
        paint.setColor(0xff71b4f3);
        c.drawLine(166,h+12,166,h*.55f,paint);
        c.drawLine(166,h*.55f,343,h*.55f+22,paint);
        paint.setColor(Color.WHITE);
        c.drawCircle(166,h*.55f,10,paint);
        int[] colors={0xff74b0e8,0xff60c087,0xffe77079};
        for(int i=0;i<3;i++)tile(c,bottom?217+46*i:17,bottom?163:37+50*i,34,34,colors[i]);
        c.restore();
    }
}
