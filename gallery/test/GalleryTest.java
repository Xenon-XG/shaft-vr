/* Shaft VR • SPDX-License-Identifier: GPL-2.0-only */
package io.xenon.shaftvr;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.CancellationException;
import javax.imageio.ImageIO;

/** Desktop harness for the exact depth estimator and image warper used by Android. */
public final class GalleryTest {
    private static int checks;
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }

    private static void rejects(Runnable call) {
        try { call.run(); throw new AssertionError("Invalid input accepted"); }
        catch (IllegalArgumentException expected) { checks++; }
    }

    private static void synthetic() {
        rejects(() -> DepthMap.normalize(new float[]{0, Float.NaN},2,1));
        rejects(() -> DepthMap.normalize(new float[]{1},2,1));
        rejects(() -> DepthEstimator.shape(0,1));
        DepthMap flat = DepthMap.normalize(new float[]{1,1,1,1},2,2);
        check(flat.flat(), "Uniform depth must not produce stereo");
        check(flat.sample(0,0) == .5f, "Flat convergence");
        DepthMap ramp = DepthMap.normalize(new float[]{0,1,0,1},2,2);
        check(ramp.sample(.5f,.44f) == .5f, "Bilinear centre");
        check(ramp.sample(-1,1) == 0 && ramp.sample(3,-1) == 1, "Sample clamping");
        check(Arrays.equals(new int[]{518,322}, DepthEstimator.shape(1600,1000)), "Patch/grid sizing");
        check(Arrays.equals(new int[]{14,518}, DepthEstimator.shape(1,10_000)), "Extreme aspect bound");

        int w=1000, h=13;
        int[] color = new int[w*h];
        float[] d = new float[color.length];
        for (int y=0;y<h;y++) for (int x=0;x<w;x++) {
            boolean near = x >= 300 && x < 600;
            d[y*w+x] = near ? 1f : 0f;
            color[y*w+x] = (near ? 0xffff0000 : 0xff0000ff) | y << 8;
        }
        DepthMap bimodal = DepthMap.normalize(d,w,h);
        int[] left = Parallax.view(color,w,h,bimodal,1f,.5f);
        int[] right = Parallax.view(color,w,h,bimodal,-1f,.5f);
        check(left[300] == 0xff0000ff && left[304] == 0xffff0000, "Front object moves right in left eye");
        check(right[296] == 0xffff0000 && right[595] == 0xffff0000, "Front object moves left in right eye");
        check(left[301] == 0xff0000ff && right[601] == 0xff0000ff, "Reveal background, not foreground");
        check(Arrays.equals(color,Parallax.view(color,w,h,bimodal,0,.5f)), "Zero strength is lossless");
        check(Arrays.equals(color,Parallax.view(color,w,h,flat,1,.5f)), "No invented parallax on flat input");
        check(Arrays.equals(left,Parallax.view(color,w,h,bimodal,4,.5f)), "Maximum disparity clamped");
        check(Arrays.equals(new int[]{0x00000000},Parallax.view(new int[]{0x00000000},1,1,ramp,1,0)), "Alpha preserved");
        boolean locked = true;
        for (int i=0;i<w*h;i++) locked &= (left[i] >>> 8 & 255)==i/w && (right[i] >>> 8 & 255)==i/w;
        check(locked, "No vertical shifts or empty pixels");
        int[] plane = Parallax.view(color,w,h,bimodal,1,1f);
        check(plane[300]==0xffff0000 && plane[599]==0xffff0000 && plane[600]==0xff0000ff, "Tap-to-converge");
        rejects(() -> Parallax.view(color,w,h,bimodal,Float.POSITIVE_INFINITY,0));
        rejects(() -> Parallax.view(color,20,2,bimodal,0,0));

        Random rng = new Random(1900);
        for (int width : new int[]{2,3,9,53,318,603,973}) {
            int height=37;
            float[] raw=new float[width*height];
            int[] rows=new int[raw.length];
            for(int i=0;i<raw.length;i++){
                raw[i]=rng.nextFloat();
                rows[i]=0xff102030 + (i/width);
            }
            DepthMap noise=DepthMap.normalize(raw,width,height);
            for (float side : new float[]{-1f,-.25f,.5f,1f}) {
                check(Arrays.equals(rows,Parallax.view(rows,width,height,noise,side,.63f)),
                    "Fuzz test: opacity and row identity, w="+width+" eye="+side);
            }
        }
        try {
            Thread.currentThread().interrupt();
            Parallax.view(color,w,h,bimodal,1f,.5f);
            throw new AssertionError("Cancelled render not stopped");
        } catch (CancellationException good) { checks++; }
        finally { Thread.interrupted(); }
    }

    private static BufferedImage raster(int[] rgb, int width, int height) {
        BufferedImage b = new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
        b.setRGB(0,0,width,height,rgb,0,width); return b;
    }

    private static void render(DepthEstimator estimator, File folder, int index) throws Exception {
        BufferedImage art = ImageIO.read(new File(folder,"postcard-"+index+".png"));
        int w=art.getWidth(), h=art.getHeight();
        int[] shape=DepthEstimator.shape(w,h);
        int sw=shape[0], sh=shape[1];
        BufferedImage thumb = new BufferedImage(sw,sh,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=thumb.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(art,0,0,sw,sh,null);
        g.dispose();
        long start=System.nanoTime();
        DepthMap map=estimator.infer(thumb.getRGB(0,0,sw,sh,null,0,sw),sw,sh);
        long inferMs=(System.nanoTime()-start)/1_000_000;
        check(map.width==sw && map.height==sh && !map.flat(),"Non-flat depth raster");
        int[] source=art.getRGB(0,0,w,h,null,0,w);
        int[] left=Parallax.view(source,w,h,map,2f/3f,.48f);
        int[] right=Parallax.view(source,w,h,map,-2f/3f,.48f);
        int changed=0;
        for(int i=0;i<left.length;i++) if(left[i]!=right[i]) changed++;
        check(changed>w*h/100,"AI pair must differ");
        int[] grays=new int[sw*sh];
        for(int y=0; y<sh;y++) for(int x=0;x<sw;x++) {
            int d=Math.round(map.sample(x/(sw-1f),y/(sh-1f))*255);
            grays[y*sw+x]=0xff000000 | d*0x010101;
        }
        BufferedImage grey=raster(grays,sw,sh);
        BufferedImage packed=new BufferedImage(2*w,h,BufferedImage.TYPE_INT_RGB);
        Graphics2D s=packed.createGraphics();
        s.drawImage(raster(left,w,h),0,0,null);
        s.drawImage(raster(right,w,h),w,0,null);
        s.dispose();
        ImageIO.write(grey,"png",new File(folder,"depth-"+index+".png"));
        ImageIO.write(packed,"png",new File(folder,"stereo-"+index+".png"));
        System.out.printf(java.util.Locale.ROOT,
            "postcard %d: %d x %d inference %d ms | sky %.3f, foreground %.3f | eyes differ %.2f%%%n",
            index,sw,sh,inferMs,map.sample(.4f,.05f),map.sample(.05f,.95f),100.0*changed/left.length);
        if (index==0) {
            check(map.sample(.05f,.95f) > map.sample(.40f,.05f)+.2f,"Inverted foreground/background");
        }
    }

    public static void main(String[] args) throws Exception {
        synthetic();
        try (DepthEstimator engine=new DepthEstimator(args[0])) {
            for (int n=0;n<3;n++) render(engine,new File(args[1]),n);
        }
        System.out.println("Passed "+checks+" checks");
    }
}
