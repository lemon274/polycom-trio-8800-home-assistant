package local.trio;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Second opinion for the hey model, which cannot tell "hey man" from "Hey Nabu".
 * A small network looks at the last second of sound and answers: did that end in "Nabu"?
 * Only runs at the moment the hey model is already sure, so it costs nothing the rest of the time.
 */
final class Check {
    static final int ROWS=100;
    private static final int BANDS=40,WIDTH=24,KERNEL=5;
    private final byte[] rows=new byte[ROWS*BANDS];
    private int at;
    private final float[][] weights=new float[4][], biases=new float[4][];

    /** Big-endian floats: weights then biases, for three convolutions and the final sum. */
    Check(InputStream stream) throws IOException {
        java.util.Arrays.fill(rows,(byte)-128); // silence
        DataInputStream in=new DataInputStream(new java.io.BufferedInputStream(stream,65536));
        try {
            int[] sizes={WIDTH*BANDS*KERNEL,WIDTH*WIDTH*KERNEL,WIDTH*WIDTH*KERNEL,WIDTH*9}, outs={WIDTH,WIDTH,WIDTH,1};
            for(int i=0;i<4;i++) { weights[i]=read(in,sizes[i]); biases[i]=read(in,outs[i]); }
        } finally { in.close(); }
    }
    private static float[] read(DataInputStream in,int n) throws IOException {
        float[] out=new float[n];
        for(int i=0;i<n;i++) out[i]=in.readFloat();
        return out;
    }
    void add(byte[] row) { System.arraycopy(row,0,rows,at*BANDS,BANDS); at=(at+1)%ROWS; }

    /** 0 to 1: how much the last second sounds like it ended in "Nabu". */
    float score() {
        float[] x=new float[ROWS*BANDS];
        for(int t=0;t<ROWS;t++) for(int b=0,from=(at+t)%ROWS*BANDS;b<BANDS;b++) x[t*BANDS+b]=rows[from+b]/64f;
        int width=BANDS;
        for(int i=0;i<3;i++) { x=layer(x,width,weights[i],biases[i]); width=WIDTH; }
        // The final weights are ordered channel first.
        int steps=x.length/WIDTH; float sum=biases[3][0];
        for(int c=0;c<WIDTH;c++) for(int t=0;t<steps;t++) sum+=weights[3][c*steps+t]*x[t*WIDTH+c];
        return (float)(1/(1+Math.exp(-sum)));
    }
    /** Convolution over time, stride 2, then ReLU. x is [time][channel]; w is [out][time][in]. */
    private static float[] layer(float[] x,int in,float[] w,float[] bias) {
        int steps=(x.length/in-KERNEL)/2+1, span=KERNEL*in;
        float[] y=new float[steps*WIDTH];
        for(int t=0;t<steps;t++) for(int o=0,from=2*t*in;o<WIDTH;o++) {
            float sum=bias[o];
            for(int k=0,p=o*span;k<span;k++) sum+=w[p+k]*x[from+k];
            if(sum>0) y[t*WIDTH+o]=sum;
        }
        return y;
    }
}
