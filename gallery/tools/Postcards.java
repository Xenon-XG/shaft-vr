/* Original procedural paintings for the offline gallery. No external images or fonts.
 * Shaft VR • SPDX-License-Identifier: GPL-2.0-only
 * Run at build time with the JDK, not on the headset. */
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Random;

public final class Postcards {
    private static final int W = 1600, H = 1000, HORIZON = 640;
    private final BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
    private final Graphics2D g = image.createGraphics();
    private final Random random;
    private final int mode;
    private final int sky, haze, glow, mist, middle, stone, ink, light;
    private static final int[][] PAL = {
        {0x1e617c,0xffc09b,0xfff5cb,0xd39488,0x666185,0x27405a,0x0a2236,0xff9759},
        {0x183b54,0xa4d9c3,0xfff8dc,0x77bcb6,0x3d8f8d,0x1e5764,0x092638,0xff9d60},
        {0x171b49,0xc698bb,0xffeaba,0x9679af,0x5b579b,0x343364,0x111936,0xffbd79}
    };
    private Postcards(int mode) {
        this.mode = mode;
        random = new Random(903 + mode);
        int[] p = PAL[mode];
        sky = p[0]; haze = p[1]; glow = p[2]; mist = p[3];
        middle = p[4]; stone = p[5]; ink = p[6]; light = p[7];
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    private void fill(int c) { g.setColor(new Color(c)); }
    private void tint(int c, int a) { g.setColor(new Color(c | (a << 24), true)); }
    private void ramp(int a, int b, int y, int h) {
        g.setPaint(new GradientPaint(0, y, new Color(a), 0, y + h, new Color(b)));
        g.fillRect(0, y, W, h);
    }
    private void poly(int... p) {
        Path2D path = new Path2D.Float();
        path.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
        path.closePath();
        g.fill(path);
    }
    private void line(float width, int... p) {
        g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int i = 2; i < p.length; i += 2) g.drawLine(p[i - 2], p[i - 1], p[i], p[i + 1]);
    }
    private void disk(int x, int y, int r) { g.fillOval(x - r, y - r, r * 2, r * 2); }
    private void pine(int x, int y, int h) {
        g.fillRect(x - h / 50, y - h, Math.max(1,h / 25), h);
        for (int i = 1; i <= 6; i++) {
            int w = Math.max(2, h * (i + 2) / 47), b = y - h + h * i / 7;
            poly(x, b - h / 4, x + w, b, x + w / 3, b - h / 27, x, b + h / 21, x - w, b);
        }
    }
    private void ridge(int tier, int color, int baseline, double strength) {
        fill(color);
        int[] ys = new int[W + 1];
        double drift = 0;
        for (int x = 0; x <= W; x++) {
            drift = drift * .98 + (random.nextDouble() - .5) * 3;
            double phase = tier * 2.6 + mode + x / 280.;
            double height = .5 + .23 * Math.sin(phase) + .12 * Math.cos(phase * 2.7)
                    + .07 * Math.sin(phase * 5.1) + .02 * Math.sin(phase * 11.2);
            ys[x] = baseline - (int)(height * strength + drift);
            g.fillRect(x, ys[x], 1, HORIZON - ys[x]);
            if (tier >= 2 && random.nextDouble() < .22) {
                pine(x, ys[x] + 8, 8 + random.nextInt(2 + tier * 5));
            }
        }
    }
    private void lighthouse() {
        fill(stone);
        poly(0,638,100,615,140,575,389,515,580,542,610,569,717,584,782,627,920,638);
        for (int i = 0; i < 35; i++) pine(random.nextInt(270),570 + random.nextInt(55),45+random.nextInt(110));
        fill(glow); poly(363,524,390,280,453,280,481,533);
        fill(mist); poly(363,524,390,280,419,280,411,531);
        fill(stone); poly(373,427,381,368,465,368,471,427);
        g.fillRect(373,275,98,14);
        fill(ink);
        for (int i = 0; i < 3; i++) g.fillRoundRect(432,313+i*76,11,27,8,8);
        for (int x = 372; x <= 472; x += 20) g.fillRect(x,253,3,27);
        g.fillRect(371,252,102,3); g.fillRect(386,209,70,64);
        fill(light); g.fillRect(393,215,57,43);
        fill(glow); disk(427,235,19);
        fill(ink); g.fillRect(408,211,4,53); g.fillRect(436,211,4,53);
        poly(371,210,421,168,471,210);
        line(4,421,159,421,180); disk(421,155,5);
        fill(glow);g.fillRect(480,485,93,53);
        fill(ink);poly(463,489,491,452,544,452,587,489);g.fillRect(533,500,15,39);
        for (int x = 491; x < 533; x += 20) g.fillRect(x,502,12,19);
    }
    private void gate() {
        fill(ink);
        for(int x : new int[]{994,1270}) {
            poly(x-26,769,x-12,280,x+20,280,x+30,769);
            g.fillRect(x-40,737,84,36);
            fill(light); poly(x+12,321,x+20,321,x+29,737,x+18,737);fill(ink);
        }
        g.fillRect(933,381,397,21);g.fillRect(1118,300,30,99);
        poly(833,233,946,260,1128,266,1329,259,1431,228,1410,270,1332,284,1318,309,
            946,309,934,284,849,271);
        fill(light);poly(859,271,1010,281,1246,281,1408,269,1322,285,954,288);
        fill(ink);
        for(int x=1020; x<=1245; x+=8){
            int y = 418+(int)(46*Math.sin((x-1020)/225.*Math.PI));
            disk(x,y,5);
            if ((x - 1020) % 32 == 0) { fill(glow); poly(x-6,y,x+5,y,x+3,y+31,x-6,y+24);fill(ink); }
        }
        tint(ink,145);
        for(int i=0;i<90;i++){
            int x=random.nextBoolean()?994:1270;
            g.fillRect(x - 38 + random.nextInt(35),773+random.nextInt(213),42+random.nextInt(27),2);
        }
    }
    private void cable() {
        fill(ink);
        for(int dy: new int[]{0,18}) line(5,-20,50+dy,1640,310+dy);
        for(int center: new int[]{380,1170}) {
            int y=53+(center+20)*260/1660;
            line(10,center-14,y,center+11,y+71);
            line(9,center-45,y-5,center+42,y+7);
            g.fillRoundRect(center-95,y+64,190,150,38,38);
            fill(light);
            for(int i=0; i<4; i++) g.fillRoundRect(center-84+i*43,y+82,37,74,9,9);
            fill(glow); g.fillRoundRect(center-73,y+179,145,4,4,4);
            fill(ink); disk(center-41,y+128,12); g.fillOval(center-57,y+138,32,37);
        }
        for(int i=0;i<40;i++) {
            int x=random.nextInt(W), y=658+random.nextInt(52);int w=2+random.nextInt(8);
            tint(light,190); disk(x,632,w);
            tint(light,70);g.fillRect(x-w,y,w*2,2);
        }
    }
    private void paint() {
        int sunX = new int[]{1065,555,760}[mode], sunY = new int[]{290,288,356}[mode];
        ramp(sky,haze,0,HORIZON);
        for (int i=0;i<270;i++){
            tint(glow,25+random.nextInt(150));
            disk(random.nextInt(W),random.nextInt(380),random.nextInt(3));
        }
        for (int i=6;i>0;i--){tint(glow,15);disk(sunX,sunY,142+22*i);}
        fill(glow);disk(sunX,sunY,142);
        for(int i=0;i<26;i++){
            int x=random.nextInt(1790)-125,y=119+random.nextInt(380),w=random.nextInt(260)+65;
            tint(glow,25+random.nextInt(55));
            poly(x,y,x+w/3,y-2,x+w*2/3,y-9,x+w,y-11,x+w*2/3,y-1,x+w/4,y+4);
        }
        ridge(1,mist,620,301);
        ridge(2,middle,637,178);
        ridge(3,stone,674,90);
        ramp(haze,stone,HORIZON,H-HORIZON);
        for(int i=0;i<1900;i++){
            int y=random.nextInt(H-HORIZON),x=random.nextInt(W);
            tint(random.nextBoolean()?middle:glow,20+random.nextInt(80));
            g.fillRect(x,HORIZON+y,4+random.nextInt(63),1+random.nextInt(3));
        }
        for(int i=0;i<176;i++){
            int y=random.nextInt(362);
            int x=sunX+(int)(random.nextGaussian()*(27+y*.35));
            tint(glow,70+random.nextInt(100));
            g.fillRect(x,HORIZON+y,10+random.nextInt(70),2+random.nextInt(4));
        }
        if(mode==0) lighthouse();else if(mode==1) gate();else cable();
        int boatX=mode==1?480:905;
        fill(ink);
        poly(boatX-103,760,boatX+107,752,boatX+66,784,boatX-68,787);
        line(4,boatX,763,boatX,572);
        fill(glow);poly(boatX-8,582,boatX-9,740,boatX-91,748);
        fill(light);poly(boatX+8,603,boatX+8,737,boatX+88,744);
        tint(ink,140);
        for(int i=0;i<23;i++)g.fillRect(boatX-95+random.nextInt(140),789+random.nextInt(32),34+random.nextInt(60),2);
        for(int i=0;i<9;i++){
            fill(ink); int x=721+random.nextInt(215),y=229+random.nextInt(156),u=7+random.nextInt(14);
            poly(x-u,y-u/3,x-u/2,y-u/3,x,y,x+u/2,y-u/3,x+u,y-u/3,x,y+4);
        }
        fill(ink);
        for(int end=0; end<2; end++){
            int n=(mode+end)%2==0 ? 390:240;
            for(int i=0;i<n;i+=4){
                int x=end==0? i : W-i;
                int y=H-205+(int)(i*.63)+random.nextInt(46);
                disk(x,y+85,98);
                if (i%16==0 && i<n*.7)pine(x,y,40+random.nextInt(140)+(n-i)/2);
            }
        }
        for(int i=0;i<95;i++){
            int edge=random.nextBoolean()?1:-1;
            int x=(edge==1?0:W)+edge*random.nextInt(254),y=791+random.nextInt(218);
            tint(light,105+random.nextInt(140));disk(x,y,1+random.nextInt(4));
        }
        g.dispose();
    }
    public static void main(String[] args) throws Exception {
        File folder = new File(args[0]);
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IllegalStateException("No output directory");
        for (int i=0;i<3;i++) {
            Postcards card = new Postcards(i);
            card.paint();
            ImageIO.write(card.image,"png",new File(folder, "postcard-"+i+".png"));
        }
    }
}
