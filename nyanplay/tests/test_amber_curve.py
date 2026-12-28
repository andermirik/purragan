"""Check both paths emitted by the production renderer against the actual FFT model."""
from pathlib import Path
import subprocess
import tempfile

src = Path("EqCurve.java").read_text()
envelope = src[src.index("    private void envelope("):src.index("    private void drawSpectrum(")]

test = """
package dev.univ.nyanplay;
class SpectrumTap {
 static class Frame {
  float[] power=new float[ProEq.COUNT];
  int lift=8;
  ProEq applied=ProEq.Profile.PURR.eq.compensated(lift);
  boolean joined,override,protectedBands=true;
 }
}
class AmberCurve {
 final SpectrumPlot plot=new SpectrumPlot();
 final int count=ProEq.COUNT;
 final float[] waveX=new float[count+2],waveY=new float[count+2];
 final float middle=127;
 int px(int n){return n;}
""" + envelope + """
 class Path {
  final float[] end=new float[count+2];
  int i;
  void rewind(){i=0;}
  void moveTo(float x,float y){assert x==64 && y==250;end[0]=y;}
  void cubicTo(float x1,float y1,float x2,float y2,float x,float y){
   float start=end[i++];
   assert x==waveX[i] && x1> waveX[i-1] && x1<x2 && x2<x;
   assert y>=12 && y<=250;
   // Sample each segment, including flat, silent and alternating extremes.
   float previous=start;
   for(int k=1;k<=32;k++){
    float t=k/32f,u=1-t;
    float current=u*u*u*start+3*t*u*u*y1+3*t*t*u*y2+t*t*t*y;
    assert current>=Math.min(start,y)-.001 && current<=Math.max(start,y)+.001;
    assert y>=start?current>=previous-.001:current<=previous+.001;
    previous=current;
   }
   end[i]=y;
  }
 }
 void check(){
  Path path=new Path();
  SpectrumTap.Frame frame=new SpectrumTap.Frame();
  int[] curve=ProEq.Profile.PURR.eq.steps();
  java.util.Random random=new java.util.Random(1248);
  for(int n=0;n<1000;n++){
   float width=n%2==0?902:1329;
   waveX[0]=64;waveX[count+1]=width;
   frame.joined=n%4>=2;
   for(int i=0;i<count;i++){
    waveX[i+1]=64+(width-94)*(i+.5f)/count;
    frame.power[i]=n==0 || (frame.joined && i==0)?0:
      n%3==0?(i%2==0?0:100000):random.nextFloat()*15000;
   }
   plot.accept(frame);
   assert n!=0 || !plot.signal;
   int drag=n%11-1;
   if(drag>=0)curve[drag]=random.nextInt(49)-24;
   plot.prepare(curve,drag);
   for(int pass=0;pass<2;pass++){
    envelope(path,pass==1);
    assert path.i==count+1 && path.end[count+1]==250;
    for(int i=0;i<count;i++){
     int band=frame.joined && i==0?1:i;
     float sample=pass==1?plot.preview(band):plot.marker(band);
     assert Math.abs(path.end[i+1]-(250-238*sample))<.001;
    }
   }
  }
 }
 public static void main(String[] args){new AmberCurve().check();}
}
"""
with tempfile.TemporaryDirectory() as work:
    source = Path(work, "AmberCurve.java")
    source.write_text(test)
    subprocess.run(["javac", "-d", work, "ProEq.java", "SpectrumPlot.java", source], check=True)
    subprocess.run(["java", "-ea", "-cp", work, "dev.univ.nyanplay.AmberCurve"], check=True)
print("OK amber spectrum: 2000 monotone paths, FFT samples, joined bass, drag and silence")
