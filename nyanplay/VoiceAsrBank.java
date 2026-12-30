package dev.univ.nyanplay;

import java.util.Arrays;

/** GigaAM's 16 kHz log-power filter bank. Scratch storage belongs to one worker. */
final class VoiceAsrBank {
    static final int BINS=64;
    private static final int SIZE=400, HOP=160;
    // The exported model uses a 25 ms periodic Hann, not a zero-padded 512 point FFT.
    private static final int[] RADICES={5,5,4,4};
    private final int[] order=new int[SIZE],lower=new int[SIZE/2];
    private final float[] hann=new float[SIZE],cos=new float[SIZE],sin=new float[SIZE];
    private final float[] fraction=new float[SIZE/2],mel=new float[BINS+2];
    private final float[] real=new float[SIZE],imag=new float[SIZE];
    private final float[] nextReal=new float[SIZE],nextImag=new float[SIZE];

    VoiceAsrBank(){
        for(int i=0;i<SIZE;i++){
            double phase=-2*Math.PI*i/SIZE;
            cos[i]=(float)Math.cos(phase);
            sin[i]=(float)Math.sin(phase);
            hann[i]=(float)((.5-.5*Math.cos(phase))/32768);
            int digit=i;
            for(int r:RADICES){
                order[i]=order[i]*r+digit%r;
                digit/=r;
            }
        }
        // A frequency contributes to at most two neighbouring triangular filters.
        // The two outer endpoints are padding and are discarded below.
        for(int i=0;i<SIZE/2;i++){
            double bin=(BINS+1)*Math.log1p(i*16000.0/SIZE/700)/Math.log1p(8000.0/700);
            lower[i]=(int)bin;
            fraction[i]=(float)(bin-lower[i]);
        }
    }

    void reset(){
        Arrays.fill(real,0);
        Arrays.fill(imag,0);
        Arrays.fill(nextReal,0);
        Arrays.fill(nextImag,0);
        Arrays.fill(mel,0);
    }

    private void transform(){
        float[] x=real,y=imag,u=nextReal,v=nextImag;
        int step=1;
        for(int radix:RADICES){
            int width=step*radix, stride=SIZE/width;
            for(int k=0;k<width;k++){
                int phase=k*stride;
                for(int start=0;start<SIZE;start+=width){
                    int p=start+k%step;
                    float a=x[p], b=y[p];
                    for(int j=1;j<radix;j++){
                        p+=step;
                        int w=j*phase%SIZE;
                        a+=x[p]*cos[w]-y[p]*sin[w];
                        b+=x[p]*sin[w]+y[p]*cos[w];
                    }
                    u[start+k]=a;
                    v[start+k]=b;
                }
            }
            // Four stages put the final spectrum back into real and imag.
            float[] swap=x;x=u;u=swap;
            swap=y;y=v;v=swap;
            step=width;
        }
    }

    float[] features(short[] pcm){
        int frames=(pcm.length+HOP/2)/HOP;
        float[] output=new float[BINS*frames];
        for(int t=0;t<frames;t++){
            // snip_edges=false reflects the input around both endpoints.
            int start=t*HOP+(HOP-SIZE)/2;
            for(int i=0;i<SIZE;i++){
                int j=order[i],p=start+j;
                while(p<0 || p>=pcm.length)p=p<0?-1-p:2*pcm.length-1-p;
                real[i]=pcm[p]*hann[j];
            }
            Arrays.fill(imag,0);
            transform();
            Arrays.fill(mel,0);
            for(int i=0;i<SIZE/2;i++){
                float power=real[i]*real[i]+imag[i]*imag[i];
                int bin=lower[i];
                mel[bin]+=power*(1-fraction[i]);
                mel[bin+1]+=power*fraction[i];
            }
            for(int b=0;b<BINS;b++)
                output[b*frames+t]=(float)Math.log(Math.max(Math.ulp(1f),mel[b+1]));
        }
        return output;
    }
}
