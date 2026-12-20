package org.paperleaf.notes;
import java.io.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.util.Arrays;

public class Test {
    public static void main(String[] args)throws Exception{
        BufferedImage img=new BufferedImage(320,300,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=img.createGraphics();
        g.setPaint(new GradientPaint(0,0,Color.WHITE,300,0,Color.LIGHT_GRAY));
        int[] x={60,255,280,33},y={25,42,264,275};
        g.fillPolygon(x,y,4);g.setColor(Color.BLUE);g.drawString("Test page",90,120);
        int[] rgb=img.getRGB(0,0,320,300,null,0,320);
        float[] q=Paper.detect(rgb.clone(),320,300);
        for(int i=0;i<4;i++){
            assert Math.abs(q[2*i]*319-x[i])<4:Arrays.toString(q);
            assert Math.abs(q[2*i+1]*299-y[i])<4;
        }
        // Two connected pages with a shaded binding. Test both facing directions.
        for(boolean mirror:new boolean[]{false,true}){
            int[] notebook=new int[240*320];
            for(int row=0;row<320;row++)for(int col=0;col<240;col++){
                int xPos=mirror?239-col:col;
                int fold=184+row/40;
                int shade=25;
                if(row>=32&&row<=298&&xPos>=25){
                    shade=xPos>=fold?212:210-Math.max(0,24-(fold-xPos))*3;
                    if(row%18==0)shade-=28;
                }
                notebook[row*240+col]=shade*65793;
            }
            float[] corners=Paper.detect(notebook,240,320);
            int t=mirror?0:2,bottom=mirror?6:4;
            assert Math.abs(corners[t]*239-(mirror?55:184))<5:Arrays.toString(corners);
            assert Math.abs(corners[bottom]*239-(mirror?48:191))<5:Arrays.toString(corners);
        }
        assert Arrays.equals(Paper.full(),Paper.detect(new int[400],20,20));
        assert !Paper.valid(new float[]{0,0,1,1,1,0,0,1});
        int sample=150*320+230,old=Paper.light(rgb[sample]);
        Paper.clean(rgb,320,300,false);
        assert Paper.light(rgb[sample])>old+25;
        assert Arrays.stream(rgb).anyMatch(v->(v&255)>(v>>16&255)+100);
        File a=new File(args[0],"a.jpg"),b=new File(args[0],"b.jpg");
        ImageIO.write(img,"jpg",a);
        Paper.clean(rgb,320,300,true);
        for(int c:rgb)assert (c&255)==(c>>16&255)&&(c&255)==(c>>8&255);
        img.setRGB(0,0,320,300,rgb,0,320);
        ImageIO.write(img,"jpg",b);
        try(OutputStream out=new FileOutputStream(new File(args[0],"test.pdf"))){
            new Pdf(out).write(new File[]{a,b},new int[][]{{320,300},{320,300}});
        }
        Library lib=new Library(new File(args[0],"library"));
        assert Library.name("Class notes.PDF").equals("Class notes.pdf");
        for(String invalid:new String[]{"../notes","a/b","x\\y",""," .pdf","a\nb"}){
            try{Library.name(invalid);throw new AssertionError();}catch(IllegalArgumentException expected){}
        }
        File[] pages={a,b};
        try{
            lib.finish("broken",pages,out->{out.write(1);throw new IOException();});
            throw new AssertionError();
        }catch(IOException expected){}
        assert lib.list().length==0&&a.exists()&&b.exists();
        Library.Writer write=out->new Pdf(out).write(pages,new int[][]{{320,300},{320,300}});
        File first=lib.save("Math",write);
        File second=lib.finish("Math.pdf",pages,write);
        assert !first.equals(second)&&first.exists()&&second.exists();
        assert !a.exists()&&!b.exists();
        assert new Library(lib.root).list().length==2;
        assert first.length()==new File(args[0],"test.pdf").length();
        System.out.println("Crop, filters, PDF, names, duplicate titles, persistence and failed-save recovery passed");
    }
}
